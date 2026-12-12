package me.lingci.dy.player.util

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.lingci.dy.player.entity.SourceData
import me.lingci.dy.player.room.dao.SourceDataDao
import me.lingci.lib.base.storage.IStorage
import me.lingci.lib.base.util.md5
import me.lingci.lib.dm.view.entity.DmTrack
import java.io.File

/**
 * WebDAV 等远端弹幕的本地缓存。
 *
 * 绑定关系只保存 remoteStorageId + remotePath；本地文件是按需生成的缓存，
 * 播放前调用 [prepareAll] 重建 path，缓存失效时重新下载。
 */
object RemoteDmCache {

    private const val CACHE_DIR = "dm"
    private val ARCHIVE_EXTENSIONS = setOf("zip", "7z", "rar")

    /** 确定性缓存路径：同一存储源 + 同一远端路径永远映射到同一个文件 */
    fun cacheFile(
        context: Context,
        storageId: String,
        remotePath: String,
        extensionHint: String = ""
    ): File {
        val remoteExt = remotePath.substringAfterLast('.', "").lowercase()
        val hint = extensionHint.trim().lowercase()
        val ext = when {
            remoteExt in ARCHIVE_EXTENSIONS -> remoteExt
            remoteExt == "xml" -> "xml"
            hint in ARCHIVE_EXTENSIONS -> hint
            else -> "xml"
        }
        val name = "${storageId.trim().lowercase()}|${remotePath.trim()}".md5()
        return File(cacheRoot(context), "$name.$ext")
    }

    private fun cacheRoot(context: Context): File {
        val base = context.externalCacheDir ?: context.cacheDir
        return File(base, CACHE_DIR)
    }

    /** 缓存内容校验：XML 看头部，压缩包看文件魔数 */
    fun isValid(file: File, track: DmTrack? = null): Boolean {
        if (!file.isFile || file.length() <= 0L) {
            return false
        }
        val archive = track?.isArchiveTrack() == true || file.extension.lowercase() in ARCHIVE_EXTENSIONS
        return if (archive) isArchiveFile(file) else isXmlFile(file)
    }

    private fun isXmlFile(file: File): Boolean {
        val header = runCatching {
            file.inputStream().use { input ->
                val buffer = ByteArray(4096)
                val length = input.read(buffer)
                if (length <= 0) "" else String(buffer, 0, length, Charsets.UTF_8)
            }
        }.getOrDefault("")
        return header.contains("<?xml") || header.contains("<i>") || header.contains("<i ") ||
            header.contains("<c>")
    }

    private fun isArchiveFile(file: File): Boolean {
        val header = runCatching {
            file.inputStream().use { input ->
                val buffer = ByteArray(8)
                val length = input.read(buffer)
                if (length <= 0) ByteArray(0) else buffer.copyOf(length)
            }
        }.getOrDefault(ByteArray(0))
        if (header.size >= 2 && header[0] == 'P'.code.toByte() && header[1] == 'K'.code.toByte()) {
            return true
        }
        if (header.size >= 4 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'a'.code.toByte() &&
            header[2] == 'r'.code.toByte() &&
            header[3] == '!'.code.toByte()
        ) {
            return true
        }
        val sevenZip = byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)
        return header.size >= sevenZip.size && sevenZip.indices.all { header[it] == sevenZip[it] }
    }

    /**
     * 为所有远端轨道准备本地缓存，并把可用的缓存路径写回 [DmTrack.path]。
     * @return 可用轨道数（缓存已存在或下载成功）
     */
    suspend fun prepareAll(
        context: Context,
        tracks: Collection<DmTrack>,
        dao: SourceDataDao
    ): Int = withContext(Dispatchers.IO) {
        val remoteTracks = tracks.filter { it.isRemoteTrack() }
        if (remoteTracks.isEmpty()) {
            return@withContext 0
        }

        val storages = mutableMapOf<String, IStorage>()
        try {
            remoteTracks.map { it.remoteStorageId }.distinct().forEach { storageId ->
                runCatching { resolveStorage(dao, storageId) }
                    .getOrNull()
                    ?.let { storages[storageId] = it }
            }

            var ready = 0
            for (track in remoteTracks) {
                val target = cacheFile(context, track.remoteStorageId, track.remotePath)
                track.path = target.absolutePath
                if (isValid(target, track)) {
                    ready++
                    continue
                }
                // 旧缓存无效时先删掉，避免下载失败后仍被当作可用文件
                if (target.exists()) {
                    target.delete()
                }

                val storage = storages[track.remoteStorageId] ?: continue
                val part = File(target.parentFile, "${target.name}.part")
                if (part.exists()) {
                    part.delete()
                }
                val downloaded = try {
                    storage.download(track.remotePath, part.absolutePath)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                if (!downloaded || !isValid(part, track)) {
                    part.delete()
                    continue
                }
                if (target.exists()) {
                    target.delete()
                }
                if (part.renameTo(target)) {
                    ready++
                } else {
                    part.delete()
                }
            }
            ready
        } finally {
            storages.values.forEach { storage ->
                runCatching { storage.release() }
            }
        }
    }

    private suspend fun resolveStorage(dao: SourceDataDao, storageId: String): IStorage? {
        val source = dao.getById(storageId) ?: return null
        return source.toStorageOrNull()
    }

    private fun SourceData.toStorageOrNull(): IStorage? {
        val normalized = if (type == null) copy(type = storageType()) else this
        return normalized.toStorage()
    }
}
