package me.lingci.dy.player.update

import java.util.Locale

sealed interface ReleaseEvaluation {
    data object UpToDate : ReleaseEvaluation
    data class UpdateAvailable(val info: ReleaseUpdateInfo) : ReleaseEvaluation
}

object ReleaseUpdatePolicy {
    const val REPO_OWNER = "zhaohuaxs"
    const val REPO_NAME = "DyLike"
    const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/$REPO_OWNER/$REPO_NAME/releases"

    private val KNOWN_ABI_TOKENS = listOf(
        "arm64-v8a",
        "armeabi-v7a",
        "armeabi",
        "x86_64",
        "x86",
        "mips64",
        "mips"
    )

    private val SHA256_REGEX = Regex("""(?i)SHA-?256\s*[:：]\s*`?([0-9a-f]{64})`?""")
    private val UNSAFE_FILE_CHARS_REGEX = Regex("""[^A-Za-z0-9._-]""")

    fun normalizeVersion(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("v", ignoreCase = true)) {
            trimmed.substring(1).trim()
        } else {
            trimmed
        }
    }

    fun parseVersionParts(raw: String): List<Int>? {
        val normalized = normalizeVersion(raw)
        if (normalized.isEmpty()) return null
        val core = normalized.substringBefore('-').substringBefore('+').trim()
        if (core.isEmpty()) return null
        val segments = core.split('.')
        val parsed = ArrayList<Int>(segments.size)
        for (segment in segments) {
            val trimmed = segment.trim()
            if (trimmed.isEmpty() || !trimmed.all { it.isDigit() }) return null
            val value = trimmed.toIntOrNull() ?: return null
            if (value < 0) return null
            parsed.add(value)
        }
        return parsed
    }

    fun isRemoteNewer(currentVersion: String, remoteTag: String): Boolean {
        val currentParts = parseVersionParts(currentVersion) ?: return false
        val remoteParts = parseVersionParts(remoteTag) ?: return false
        val maxLen = maxOf(currentParts.size, remoteParts.size)
        for (i in 0 until maxLen) {
            val cur = currentParts.getOrElse(i) { 0 }
            val rem = remoteParts.getOrElse(i) { 0 }
            if (rem != cur) {
                return rem > cur
            }
        }
        return false
    }

    fun selectApkAsset(
        assets: List<GithubReleaseAssetDto>,
        supportedAbis: List<String>
    ): GithubReleaseAssetDto? {
        val apks = assets.filter {
            it.name.trim().lowercase(Locale.US).endsWith(".apk") &&
                it.browserDownloadUrl.isNotBlank()
        }
        if (apks.isEmpty()) return null

        fun List<GithubReleaseAssetDto>.preferRelease(): GithubReleaseAssetDto? {
            if (isEmpty()) return null
            return firstOrNull { asset ->
                val lower = asset.name.lowercase(Locale.US)
                !lower.contains("-debug") && !lower.contains("-beta")
            } ?: first()
        }

        // Tier 1: match device ABIs in priority order
        for (abi in supportedAbis) {
            val target = abi.trim().lowercase(Locale.US)
            if (target.isEmpty()) continue
            val matched = apks.filter { it.name.lowercase(Locale.US).contains(target) }
            if (matched.isNotEmpty()) {
                return matched.preferRelease()
            }
        }

        // Tier 2: universal APK
        val universal = apks.filter { it.name.lowercase(Locale.US).contains("universal") }
        if (universal.isNotEmpty()) {
            return universal.preferRelease()
        }

        // Tier 3: generic APK without any known ABI token
        val generic = apks.filter { asset ->
            val lower = asset.name.lowercase(Locale.US)
            KNOWN_ABI_TOKENS.none { lower.contains(it) }
        }
        if (generic.isNotEmpty()) {
            return generic.preferRelease()
        }

        // Tier 4: fallback to first APK (preferring release over debug/beta)
        return apks.preferRelease()
    }

    fun extractSha256(releaseBody: String): String? {
        if (releaseBody.isBlank()) return null
        return SHA256_REGEX.find(releaseBody)
            ?.groupValues
            ?.getOrNull(1)
            ?.lowercase(Locale.US)
    }

    fun sanitizeApkFileName(assetName: String, tagName: String): String {
        val raw = assetName.substringAfterLast('/').substringAfterLast('\\').trim()
        val fallbackBase = normalizeVersion(tagName).ifBlank { "update" }
        val base = raw.ifBlank { "DyLike-$fallbackBase.apk" }
        var cleaned = base.replace(UNSAFE_FILE_CHARS_REGEX, "_")
            .replace("..", "_")
            .trim('_')
        if (cleaned.isEmpty()) {
            cleaned = "DyLike-update.apk"
        }
        if (!cleaned.lowercase(Locale.US).endsWith(".apk")) {
            cleaned = "$cleaned.apk"
        }
        return cleaned
    }

    fun evaluateRelease(
        release: GithubReleaseDto,
        currentVersion: String,
        supportedAbis: List<String>
    ): ReleaseEvaluation {
        if (release.draft || release.prerelease) {
            return ReleaseEvaluation.UpToDate
        }
        if (!isRemoteNewer(currentVersion, release.tagName)) {
            return ReleaseEvaluation.UpToDate
        }
        val normalizedVersion = normalizeVersion(release.tagName)
        val htmlUrl = release.htmlUrl.ifBlank { RELEASES_PAGE_URL }
        return ReleaseEvaluation.UpdateAvailable(
            ReleaseUpdateInfo(
                tagName = release.tagName.trim(),
                versionName = normalizedVersion,
                releaseNotes = release.body.trim(),
                htmlUrl = htmlUrl,
                publishedAt = release.publishedAt,
                apkAsset = selectApkAsset(release.assets, supportedAbis),
                expectedSha256 = extractSha256(release.body)
            )
        )
    }
}
