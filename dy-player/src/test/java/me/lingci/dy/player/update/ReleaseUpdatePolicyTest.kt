package me.lingci.dy.player.update

import me.lingci.lib.base.util.JsonUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseUpdatePolicyTest {

    // ---------- version normalization & comparison ----------

    @Test
    fun `normalizeVersion strips leading v and whitespace`() {
        assertEquals("0.3.2", ReleaseUpdatePolicy.normalizeVersion("  v0.3.2  "))
        assertEquals("1.2.3", ReleaseUpdatePolicy.normalizeVersion("V1.2.3"))
        assertEquals("0.3.1-d", ReleaseUpdatePolicy.normalizeVersion("0.3.1-d"))
        assertEquals("", ReleaseUpdatePolicy.normalizeVersion("   "))
    }

    @Test
    fun `isRemoteNewer handles standard semver and multi-digit segments`() {
        assertTrue(ReleaseUpdatePolicy.isRemoteNewer("0.3.1", "v0.3.2"))
        assertTrue(ReleaseUpdatePolicy.isRemoteNewer("0.3.1", "v0.10.0"))
        assertTrue(ReleaseUpdatePolicy.isRemoteNewer("0.3.1", "v1.0.0"))
        assertFalse(ReleaseUpdatePolicy.isRemoteNewer("0.3.1", "v0.3.1"))
        assertFalse(ReleaseUpdatePolicy.isRemoteNewer("0.3.2", "v0.3.1"))
        assertFalse(ReleaseUpdatePolicy.isRemoteNewer("0.10.0", "v0.3.9"))
    }

    @Test
    fun `isRemoteNewer strips beta suffix and compares numeric core`() {
        assertFalse(ReleaseUpdatePolicy.isRemoteNewer("0.3.1-d", "v0.3.1"))
        assertTrue(ReleaseUpdatePolicy.isRemoteNewer("0.3.1-d", "v0.3.2"))
        assertTrue(ReleaseUpdatePolicy.isRemoteNewer("0.3.1+build123", "v0.3.2"))
    }

    @Test
    fun `isRemoteNewer pads different segment lengths and rejects malformed tags`() {
        assertFalse(ReleaseUpdatePolicy.isRemoteNewer("0.3.0", "v0.3"))
        assertTrue(ReleaseUpdatePolicy.isRemoteNewer("0.3", "v0.3.1"))
        assertFalse(ReleaseUpdatePolicy.isRemoteNewer("0.3.1", "nightly-2026"))
        assertFalse(ReleaseUpdatePolicy.isRemoteNewer("0.3.1", "v"))
        assertFalse(ReleaseUpdatePolicy.isRemoteNewer("invalid", "v1.0.0"))
        assertFalse(ReleaseUpdatePolicy.isRemoteNewer("0.3.1", "v0.3.x"))
    }

    // ---------- draft / prerelease evaluation ----------

    @Test
    fun `evaluateRelease ignores draft and prerelease`() {
        val draftRelease = GithubReleaseDto(
            tagName = "v9.9.9",
            draft = true,
            prerelease = false,
            htmlUrl = "https://github.com/zhaohuaxs/DyLike/releases/tag/v9.9.9"
        )
        val preRelease = GithubReleaseDto(
            tagName = "v9.9.9",
            draft = false,
            prerelease = true,
            htmlUrl = "https://github.com/zhaohuaxs/DyLike/releases/tag/v9.9.9"
        )
        assertEquals(
            ReleaseEvaluation.UpToDate,
            ReleaseUpdatePolicy.evaluateRelease(draftRelease, "0.3.1", listOf("arm64-v8a"))
        )
        assertEquals(
            ReleaseEvaluation.UpToDate,
            ReleaseUpdatePolicy.evaluateRelease(preRelease, "0.3.1", listOf("arm64-v8a"))
        )
    }

    @Test
    fun `evaluateRelease returns UpdateAvailable for newer stable release`() {
        val sha = "2FE07288A190EC8A3D1DE79EA7A21E3875C429F64E40250A421F6A3C322333A5"
        val release = GithubReleaseDto(
            tagName = "v0.3.2",
            body = "### 文件校验\n\n`SHA-256: $sha`",
            draft = false,
            prerelease = false,
            htmlUrl = "https://github.com/zhaohuaxs/DyLike/releases/tag/v0.3.2",
            publishedAt = "2026-12-28T00:00:00Z",
            assets = listOf(
                GithubReleaseAssetDto(
                    name = "DyLike-arm64-v8a-v0.3.2-release.apk",
                    size = 48652334L,
                    browserDownloadUrl = "https://github.com/zhaohuaxs/DyLike/releases/download/v0.3.2/DyLike-arm64-v8a-v0.3.2-release.apk"
                )
            )
        )
        val eval = ReleaseUpdatePolicy.evaluateRelease(release, "0.3.1", listOf("arm64-v8a"))
        assertTrue(eval is ReleaseEvaluation.UpdateAvailable)
        val info = (eval as ReleaseEvaluation.UpdateAvailable).info
        assertEquals("v0.3.2", info.tagName)
        assertEquals("0.3.2", info.versionName)
        assertEquals(sha.lowercase(), info.expectedSha256)
        assertNotNull(info.apkAsset)
        assertEquals("DyLike-arm64-v8a-v0.3.2-release.apk", info.apkAsset?.name)
    }

    // ---------- APK asset selection ----------

    private fun asset(name: String, url: String = "https://example.com/$name") =
        GithubReleaseAssetDto(name = name, size = 100L, browserDownloadUrl = url)

    @Test
    fun `selectApkAsset prefers matching device ABI and release variant`() {
        val assets = listOf(
            asset("notes.txt"),
            asset("DyLike-arm64-v8a-v0.3.2-debug.apk"),
            asset("DyLike-arm64-v8a-v0.3.2-release.apk"),
            asset("DyLike-universal-v0.3.2-release.apk")
        )
        val selected = ReleaseUpdatePolicy.selectApkAsset(assets, listOf("arm64-v8a", "armeabi-v7a"))
        assertEquals("DyLike-arm64-v8a-v0.3.2-release.apk", selected?.name)
    }

    @Test
    fun `selectApkAsset falls back to universal then generic then first apk`() {
        val withUniversal = listOf(
            asset("DyLike-x86_64-v0.3.2-release.apk"),
            asset("DyLike-universal-v0.3.2-beta.apk"),
            asset("DyLike-universal-v0.3.2-release.apk")
        )
        assertEquals(
            "DyLike-universal-v0.3.2-release.apk",
            ReleaseUpdatePolicy.selectApkAsset(withUniversal, listOf("arm64-v8a"))?.name
        )

        val withGeneric = listOf(
            asset("DyLike-x86_64-v0.3.2-release.apk"),
            asset("DyLike-v0.3.2-release.apk")
        )
        assertEquals(
            "DyLike-v0.3.2-release.apk",
            ReleaseUpdatePolicy.selectApkAsset(withGeneric, listOf("arm64-v8a"))?.name
        )

        val onlyOtherAbi = listOf(
            asset("DyLike-x86_64-v0.3.2-debug.apk"),
            asset("DyLike-x86_64-v0.3.2-release.apk")
        )
        assertEquals(
            "DyLike-x86_64-v0.3.2-release.apk",
            ReleaseUpdatePolicy.selectApkAsset(onlyOtherAbi, listOf("arm64-v8a"))?.name
        )
    }

    @Test
    fun `selectApkAsset ignores non-apk and blank urls`() {
        val assets = listOf(
            asset("DyLike-arm64-v8a-v0.3.2-release.apk", url = ""),
            asset("source.zip"),
            asset("checksums.sha256")
        )
        assertNull(ReleaseUpdatePolicy.selectApkAsset(assets, listOf("arm64-v8a")))
        assertNull(ReleaseUpdatePolicy.selectApkAsset(emptyList(), listOf("arm64-v8a")))
    }

    // ---------- SHA-256 extraction ----------

    @Test
    fun `extractSha256 parses real DyLike release body format and variants`() {
        val expected = "2fe07288a190ec8a3d1de79ea7a21e3875c429f64e40250a421f6a3c322333a5"
        val realBody = """
            ### 文件校验

            `SHA-256: 2FE07288A190EC8A3D1DE79EA7A21E3875C429F64E40250A421F6A3C322333A5`
        """.trimIndent()
        assertEquals(expected, ReleaseUpdatePolicy.extractSha256(realBody))

        val chineseColon = "SHA256：$expected"
        assertEquals(expected, ReleaseUpdatePolicy.extractSha256(chineseColon))

        assertNull(ReleaseUpdatePolicy.extractSha256("No checksum here"))
        assertNull(ReleaseUpdatePolicy.extractSha256("SHA-256: 1234abcd"))
    }

    // ---------- file name sanitization ----------

    @Test
    fun `sanitizeApkFileName removes traversal and unsafe characters`() {
        assertEquals(
            "DyLike-arm64-v8a-v0.3.2-release.apk",
            ReleaseUpdatePolicy.sanitizeApkFileName("DyLike-arm64-v8a-v0.3.2-release.apk", "v0.3.2")
        )
        assertEquals(
            "evil_name_.apk",
            ReleaseUpdatePolicy.sanitizeApkFileName("../../dir/evil:name?.apk", "v0.3.2")
        )
        assertEquals(
            "DyLike-0.3.2.apk",
            ReleaseUpdatePolicy.sanitizeApkFileName("", "v0.3.2")
        )
        assertEquals(
            "update_pkg.apk",
            ReleaseUpdatePolicy.sanitizeApkFileName("update..pkg", "v0.3.2")
        )
    }

    // ---------- JSON deserialization ----------

    @Test
    fun `GithubReleaseDto decodes real GitHub API payload ignoring unknown keys`() {
        val rawJson = """
            {
              "url": "https://api.github.com/repos/zhaohuaxs/DyLike/releases/1",
              "html_url": "https://github.com/zhaohuaxs/DyLike/releases/tag/v0.3.1",
              "id": 123456,
              "tag_name": "v0.3.1",
              "name": "v0.3.1",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-26T13:52:48Z",
              "body": "`SHA-256: 2FE07288A190EC8A3D1DE79EA7A21E3875C429F64E40250A421F6A3C322333A5`",
              "assets": [
                {
                  "id": 789,
                  "name": "DyLike-arm64-v8a-v0.3.1-release.apk",
                  "content_type": "application/vnd.android.package-archive",
                  "size": 48652334,
                  "download_count": 42,
                  "browser_download_url": "https://github.com/zhaohuaxs/DyLike/releases/download/v0.3.1/DyLike-arm64-v8a-v0.3.1-release.apk"
                }
              ]
            }
        """.trimIndent()

        val dto = JsonUtil.json.decodeFromString<GithubReleaseDto>(rawJson)
        assertEquals("v0.3.1", dto.tagName)
        assertFalse(dto.draft)
        assertFalse(dto.prerelease)
        assertEquals(1, dto.assets.size)
        assertEquals(48652334L, dto.assets[0].size)
        assertEquals("DyLike-arm64-v8a-v0.3.1-release.apk", dto.assets[0].name)
    }
}
