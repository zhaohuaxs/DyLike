package me.lingci.lib.base.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigInteger
import java.security.MessageDigest
import java.util.Random

/**
 * CodeUtil.md5 历史 ID 兼容性测试。
 *
 * 旧实现：BigInteger(1, digest).toString(16)
 * 新实现：查表 hex 后去掉前导 0，必须与旧实现逐字符一致，否则 video_data.id、
 * playlist_item.video_id、favorite.video_id、play_history.video_id 会发生变化。
 */
class CodeUtilMd5Test {

    private fun legacyMd5(input: String): String {
        val digest = MessageDigest.getInstance("MD5")
        digest.update(input.toByteArray(Charsets.UTF_8))
        return BigInteger(1, digest.digest()).toString(16)
    }

    @Test
    fun md5MatchesLegacyImplementation() {
        val samples = listOf(
            "",
            "a",
            "abc",
            "中文测试",
            "/storage/emulated/0/Movies/Some Folder/Some Video - 1080p.mp4",
            "https://example.com/path/to/resource?token=abcdefg",
            "x".repeat(4096)
        )
        samples.forEach { input ->
            assertEquals("md5 mismatch for: $input", legacyMd5(input), CodeUtil.md5(input))
        }
    }

    @Test
    fun digestToHexMatchesBigIntegerForRandomBytes() {
        val random = Random(20261202L)
        repeat(10_000) {
            val bytes = ByteArray(16).also { random.nextBytes(it) }
            assertEquals(
                BigInteger(1, bytes).toString(16),
                CodeUtil.digestToHex(bytes)
            )
        }
    }

    @Test
    fun digestToHexAllZeroReturnsZero() {
        assertEquals("0", CodeUtil.digestToHex(ByteArray(16)))
    }

    @Test
    fun digestToHexKeepsLeadingZeroSemantics() {
        // 首字节 0x00、次字节 0x0A：BigInteger 会输出 "a..."，不能补前导 0
        val bytes = ByteArray(16).apply {
            this[0] = 0x00
            this[1] = 0x0A
            this[15] = 0x01
        }
        assertEquals(BigInteger(1, bytes).toString(16), CodeUtil.digestToHex(bytes))
    }
}
