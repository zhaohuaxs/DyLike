package me.lingci.dy.player.update

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import me.lingci.lib.base.okhttp.OkUtil
import me.lingci.lib.base.util.JsonUtil
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class UpdateErrorKind {
    Network,
    RateLimited,
    HttpError,
    ParseError
}

sealed interface ReleaseCheckResult {
    data object UpToDate : ReleaseCheckResult
    data class UpdateAvailable(val info: ReleaseUpdateInfo) : ReleaseCheckResult
    data class Error(val kind: UpdateErrorKind, val detail: String? = null) : ReleaseCheckResult
}

sealed interface ApkDownloadResult {
    data class Success(val apkFile: File) : ApkDownloadResult
    data object ChecksumMismatch : ApkDownloadResult
    data object NoAsset : ApkDownloadResult
    data class Error(val detail: String? = null) : ApkDownloadResult
}

object GithubReleaseUpdater {

    private const val UPDATES_DIR_NAME = "updates"
    private const val DOWNLOAD_BUFFER_SIZE = 64 * 1024
    private const val PROGRESS_THROTTLE_MS = 100L
    private val HEX_CHARS = "0123456789abcdef".toCharArray()

    private val checkClient by lazy {
        OkUtil.client.newBuilder()
            .connectTimeout(15L, TimeUnit.SECONDS)
            .readTimeout(20L, TimeUnit.SECONDS)
            .build()
    }

    private val downloadClient by lazy {
        OkUtil.client.newBuilder()
            .connectTimeout(15L, TimeUnit.SECONDS)
            .readTimeout(60L, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun checkLatestRelease(
        context: Context,
        currentVersion: String,
        supportedAbis: List<String> = Build.SUPPORTED_ABIS.toList()
    ): ReleaseCheckResult = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(ReleaseUpdatePolicy.LATEST_RELEASE_API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "DyLike/$currentVersion")
            .get()
            .build()

        val call = checkClient.newCall(request)
        try {
            val payload = call.awaitBody()
            val dto = JsonUtil.json.decodeFromString<GithubReleaseDto>(payload)
            when (val evaluation = ReleaseUpdatePolicy.evaluateRelease(dto, currentVersion, supportedAbis)) {
                ReleaseEvaluation.UpToDate -> {
                    cleanupUpdatesCache(context)
                    ReleaseCheckResult.UpToDate
                }
                is ReleaseEvaluation.UpdateAvailable -> {
                    ReleaseCheckResult.UpdateAvailable(evaluation.info)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpStatusException) {
            if (e.code == 429 || (e.code == 403 && e.rateLimitRemaining == "0")) {
                ReleaseCheckResult.Error(UpdateErrorKind.RateLimited, "HTTP ${e.code}")
            } else {
                ReleaseCheckResult.Error(UpdateErrorKind.HttpError, "HTTP ${e.code}")
            }
        } catch (e: SerializationException) {
            ReleaseCheckResult.Error(UpdateErrorKind.ParseError, e.message)
        } catch (e: IOException) {
            ReleaseCheckResult.Error(UpdateErrorKind.Network, e.message)
        } catch (e: Exception) {
            ReleaseCheckResult.Error(UpdateErrorKind.ParseError, e.message)
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: ReleaseUpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        onVerifying: () -> Unit
    ): ApkDownloadResult = withContext(Dispatchers.IO) {
        val asset = info.apkAsset ?: return@withContext ApkDownloadResult.NoAsset
        if (asset.browserDownloadUrl.isBlank()) return@withContext ApkDownloadResult.NoAsset

        val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME).apply { mkdirs() }
        val targetName = ReleaseUpdatePolicy.sanitizeApkFileName(asset.name, info.tagName)
        val targetFile = File(updatesDir, targetName)
        val partFile = File(updatesDir, "$targetName.part")

        // Reuse already downloaded APK if size (and SHA-256 when provided) match
        if (targetFile.isFile && (asset.size <= 0L || targetFile.length() == asset.size)) {
            val cachedValid = if (info.expectedSha256 != null) {
                onVerifying()
                computeSha256(targetFile).equals(info.expectedSha256, ignoreCase = true)
            } else {
                targetFile.length() > 0L
            }
            if (cachedValid) {
                val size = targetFile.length()
                onProgress(size, size)
                return@withContext ApkDownloadResult.Success(targetFile)
            }
            targetFile.delete()
        }

        // Remove stale files from previous downloads before starting a new one
        updatesDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name != targetName && file.name != partFile.name) {
                file.delete()
            }
        }
        if (partFile.exists()) {
            partFile.delete()
        }

        val request = Request.Builder()
            .url(asset.browserDownloadUrl)
            .header("User-Agent", "DyLike")
            .get()
            .build()

        val call = downloadClient.newCall(request)
        val cancelHandle = coroutineContext[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                call.cancel()
            }
        }

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ApkDownloadResult.Error("HTTP ${response.code}")
                }
                val body = response.body ?: return@withContext ApkDownloadResult.Error("Empty response body")
                val contentLength = body.contentLength()
                val totalBytes = when {
                    contentLength > 0L -> contentLength
                    asset.size > 0L -> asset.size
                    else -> -1L
                }

                var downloaded = 0L
                var lastEmitAt = 0L
                onProgress(0L, totalBytes)

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            if (read > 0) {
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastEmitAt >= PROGRESS_THROTTLE_MS) {
                                    lastEmitAt = now
                                    onProgress(downloaded, totalBytes)
                                }
                            }
                        }
                        output.flush()
                    }
                }

                onProgress(downloaded, totalBytes)

                if (downloaded <= 0L) {
                    partFile.delete()
                    return@withContext ApkDownloadResult.Error("Empty APK file")
                }
                if (contentLength > 0L && downloaded != contentLength) {
                    partFile.delete()
                    return@withContext ApkDownloadResult.Error("Incomplete download ($downloaded/$contentLength)")
                }
            }

            if (info.expectedSha256 != null) {
                onVerifying()
                coroutineContext.ensureActive()
                val actualSha256 = computeSha256(partFile)
                if (!actualSha256.equals(info.expectedSha256, ignoreCase = true)) {
                    partFile.delete()
                    return@withContext ApkDownloadResult.ChecksumMismatch
                }
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            ApkDownloadResult.Success(targetFile)
        } catch (e: CancellationException) {
            partFile.delete()
            throw e
        } catch (e: Exception) {
            partFile.delete()
            ApkDownloadResult.Error(e.message ?: e.javaClass.simpleName)
        } finally {
            cancelHandle?.dispose()
        }
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                if (read > 0) {
                    digest.update(buffer, 0, read)
                }
            }
        }
        val bytes = digest.digest()
        val hex = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xFF
            hex[i * 2] = HEX_CHARS[value ushr 4]
            hex[i * 2 + 1] = HEX_CHARS[value and 0x0F]
        }
        return String(hex)
    }

    fun cleanupUpdatesCache(context: Context) {
        runCatching {
            val dir = File(context.cacheDir, UPDATES_DIR_NAME)
            if (dir.isDirectory) {
                dir.listFiles()?.forEach { file ->
                    if (file.isFile) file.delete()
                }
            }
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()
    }

    fun buildUnknownSourcesSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${context.packageName}".toUri()
            )
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                "package:${context.packageName}".toUri()
            )
        }
    }

    fun buildInstallApkIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", apkFile)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private class HttpStatusException(
        val code: Int,
        val rateLimitRemaining: String?
    ) : IOException("HTTP $code")

    private suspend fun Call.awaitBody(): String = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (it.isSuccessful) {
                        continuation.resume(it.body?.string().orEmpty())
                    } else {
                        continuation.resumeWithException(
                            HttpStatusException(
                                code = it.code,
                                rateLimitRemaining = it.header("X-RateLimit-Remaining")
                            )
                        )
                    }
                }
            }

            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(e)
                }
            }
        })
    }
}
