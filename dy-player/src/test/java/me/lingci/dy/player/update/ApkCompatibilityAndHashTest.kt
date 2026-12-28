package me.lingci.dy.player.update

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkCompatibilityAndHashTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `evaluateCompatibility accepts matching package, signature, and newer or equal versionCode`() {
        assertEquals(
            ApkInstallCompatibility.Compatible,
            evaluateCompatibility(
                installedPackage = "me.lingci.dy.player",
                installedVersionCode = 31L,
                installedCertDigests = setOf("ABCD"),
                apkPackage = "me.lingci.dy.player",
                apkVersionCode = 32L,
                apkCertDigests = setOf("abcd")
            )
        )
        assertEquals(
            ApkInstallCompatibility.Compatible,
            evaluateCompatibility(
                installedPackage = "me.lingci.dy.player",
                installedVersionCode = 31L,
                installedCertDigests = setOf("abcd"),
                apkPackage = "me.lingci.dy.player",
                apkVersionCode = 31L,
                apkCertDigests = setOf("abcd")
            )
        )
    }

    @Test
    fun `evaluateCompatibility detects package name mismatch`() {
        val result = evaluateCompatibility(
            installedPackage = "me.lingci.dy.player.debug",
            installedVersionCode = 31L,
            installedCertDigests = setOf("abcd"),
            apkPackage = "me.lingci.dy.player",
            apkVersionCode = 32L,
            apkCertDigests = setOf("abcd")
        )
        assertEquals(
            ApkInstallCompatibility.PackageNameMismatch(
                installedPackage = "me.lingci.dy.player.debug",
                apkPackage = "me.lingci.dy.player"
            ),
            result
        )
    }

    @Test
    fun `evaluateCompatibility detects signature mismatch`() {
        val result = evaluateCompatibility(
            installedPackage = "me.lingci.dy.player",
            installedVersionCode = 31L,
            installedCertDigests = setOf("1111"),
            apkPackage = "me.lingci.dy.player",
            apkVersionCode = 32L,
            apkCertDigests = setOf("2222")
        )
        assertEquals(
            ApkInstallCompatibility.SignatureMismatch("me.lingci.dy.player"),
            result
        )
    }

    @Test
    fun `evaluateCompatibility detects version downgrade`() {
        val result = evaluateCompatibility(
            installedPackage = "me.lingci.dy.player",
            installedVersionCode = 32L,
            installedCertDigests = setOf("abcd"),
            apkPackage = "me.lingci.dy.player",
            apkVersionCode = 31L,
            apkCertDigests = setOf("abcd")
        )
        assertEquals(
            ApkInstallCompatibility.VersionDowngrade(
                installedVersionCode = 32L,
                apkVersionCode = 31L
            ),
            result
        )
    }

    @Test
    fun `evaluateCompatibility tolerates empty cert sets`() {
        assertEquals(
            ApkInstallCompatibility.Compatible,
            evaluateCompatibility(
                installedPackage = "me.lingci.dy.player",
                installedVersionCode = 31L,
                installedCertDigests = emptySet(),
                apkPackage = "me.lingci.dy.player",
                apkVersionCode = 32L,
                apkCertDigests = setOf("abcd")
            )
        )
    }

    @Test
    fun `computeSha256 matches known digest for file contents`() {
        val file = tempFolder.newFile("sample.bin")
        file.writeBytes("hello world".toByteArray(Charsets.UTF_8))
        assertEquals(
            "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9",
            GithubReleaseUpdater.computeSha256(file)
        )
    }
}
