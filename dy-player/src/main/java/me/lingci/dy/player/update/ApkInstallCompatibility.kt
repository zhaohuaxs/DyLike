package me.lingci.dy.player.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.security.MessageDigest

sealed interface ApkInstallCompatibility {
    data object Compatible : ApkInstallCompatibility
    data class PackageNameMismatch(
        val installedPackage: String,
        val apkPackage: String
    ) : ApkInstallCompatibility
    data class SignatureMismatch(
        val installedPackage: String
    ) : ApkInstallCompatibility
    data class VersionDowngrade(
        val installedVersionCode: Long,
        val apkVersionCode: Long
    ) : ApkInstallCompatibility
    data class InspectionFailed(
        val reason: String
    ) : ApkInstallCompatibility
}

/**
 * 纯 Kotlin 兼容性判定：可在 JVM 单元测试中直接验证覆盖安装安全性。
 */
fun evaluateCompatibility(
    installedPackage: String,
    installedVersionCode: Long,
    installedCertDigests: Set<String>,
    apkPackage: String,
    apkVersionCode: Long,
    apkCertDigests: Set<String>
): ApkInstallCompatibility {
    if (installedPackage.isBlank() || apkPackage.isBlank()) {
        return ApkInstallCompatibility.InspectionFailed("缺少包名信息")
    }
    if (installedPackage != apkPackage) {
        return ApkInstallCompatibility.PackageNameMismatch(
            installedPackage = installedPackage,
            apkPackage = apkPackage
        )
    }
    if (installedCertDigests.isNotEmpty() && apkCertDigests.isNotEmpty()) {
        val normalizedInstalled = installedCertDigests.map { it.lowercase() }.toSet()
        val normalizedApk = apkCertDigests.map { it.lowercase() }.toSet()
        if (normalizedInstalled.intersect(normalizedApk).isEmpty()) {
            return ApkInstallCompatibility.SignatureMismatch(installedPackage)
        }
    }
    if (installedVersionCode > 0L && apkVersionCode > 0L && apkVersionCode < installedVersionCode) {
        return ApkInstallCompatibility.VersionDowngrade(
            installedVersionCode = installedVersionCode,
            apkVersionCode = apkVersionCode
        )
    }
    return ApkInstallCompatibility.Compatible
}

object ApkCompatibilityInspector {

    fun inspect(context: Context, apkFile: File): ApkInstallCompatibility {
        if (!apkFile.isFile) {
            return ApkInstallCompatibility.InspectionFailed("安装包文件不存在")
        }
        return try {
            val pm = context.packageManager
            val installedInfo = getInstalledPackageInfo(pm, context.packageName)
            val apkInfo = getArchivePackageInfo(pm, apkFile.absolutePath)
                ?: return ApkInstallCompatibility.InspectionFailed("无法解析安装包信息")

            evaluateCompatibility(
                installedPackage = installedInfo.packageName.orEmpty(),
                installedVersionCode = readVersionCode(installedInfo),
                installedCertDigests = readCertDigests(installedInfo),
                apkPackage = apkInfo.packageName.orEmpty(),
                apkVersionCode = readVersionCode(apkInfo),
                apkCertDigests = readCertDigests(apkInfo)
            )
        } catch (e: Exception) {
            ApkInstallCompatibility.InspectionFailed(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun signingFlags(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
    }

    private fun getInstalledPackageInfo(pm: PackageManager, packageName: String): PackageInfo {
        val flags = signingFlags()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, flags)
        }
    }

    private fun getArchivePackageInfo(pm: PackageManager, archivePath: String): PackageInfo? {
        val flags = signingFlags()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(archivePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(archivePath, flags)
        }
    }

    private fun readVersionCode(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    private fun readCertDigests(info: PackageInfo): Set<String> {
        val signatures: Array<out Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            when {
                signingInfo == null -> null
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                else -> signingInfo.signingCertificateHistory ?: signingInfo.apkContentsSigners
            }
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        if (signatures.isNullOrEmpty()) return emptySet()
        return signatures.mapNotNull { sig ->
            runCatching { sha256Hex(sig.toByteArray()) }.getOrNull()
        }.toSet()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = CharArray(digest.size * 2)
        val chars = "0123456789abcdef"
        for (i in digest.indices) {
            val v = digest[i].toInt() and 0xFF
            hex[i * 2] = chars[v ushr 4]
            hex[i * 2 + 1] = chars[v and 0x0F]
        }
        return String(hex)
    }
}
