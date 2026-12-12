package me.lingci.dy.player.util

import me.lingci.dy.player.core.ShortTitleStrategy
import org.junit.Assert.assertEquals
import org.junit.Test

class ShortTitleFormatterTest {

    private fun format(
        rawName: String,
        strategy: ShortTitleStrategy = ShortTitleStrategy.FIRST_LINE,
        delimiter: String = "-",
        regex: String = "",
        maxLines: Int = 0,
        prefix: String = "",
        prefix2: String = ""
    ) = ShortTitleFormatter.format(rawName, strategy, delimiter, regex, maxLines, prefix, prefix2)

    // ---------- 原有策略行为（加前缀前必须保持） ----------

    @Test
    fun `raw only strips extension`() {
        assertEquals("a-b-c", format("a-b-c.mp4", strategy = ShortTitleStrategy.RAW))
    }

    @Test
    fun `split all breaks every segment`() {
        assertEquals(
            "UP\nVLOG\n标题",
            format("UP-VLOG-标题.mp4", strategy = ShortTitleStrategy.SPLIT_ALL)
        )
    }

    @Test
    fun `first line keeps first segment apart`() {
        assertEquals("UP\nVLOG\n标题", format("UP-VLOG-标题.mp4"))
    }

    @Test
    fun `first line without delimiter stays one line`() {
        assertEquals("标题", format("标题.mp4"))
    }

    @Test
    fun `max lines merges tail`() {
        assertEquals(
            "a\nbcd",
            format("a-b-c-d.mp4", strategy = ShortTitleStrategy.SPLIT_ALL, maxLines = 2)
        )
    }

    @Test
    fun `regex without capture group uses whole match instead of crashing`() {
        assertEquals(
            "第1集\n标题\n第二句",
            format(
                "第1集-标题-第二句.mp4",
                strategy = ShortTitleStrategy.REGEX_FIRST,
                regex = "第\\d+集"
            )
        )
    }

    @Test
    fun `regex first with capture group takes the group`() {
        assertEquals(
            "1\n标题\n第二句",
            format(
                "第1集-标题-第二句.mp4",
                strategy = ShortTitleStrategy.REGEX_FIRST,
                regex = "第(\\d+)集"
            )
        )
    }

    // ---------- 首行 / 第二行开头文本 ----------

    @Test
    fun `blank prefixes are disabled`() {
        assertEquals("UP\nVLOG", format("UP-VLOG.mp4", strategy = ShortTitleStrategy.SPLIT_ALL))
        assertEquals(
            "UP\nVLOG",
            format(
                "UP-VLOG.mp4",
                strategy = ShortTitleStrategy.SPLIT_ALL,
                prefix = "   ",
                prefix2 = "\t"
            )
        )
    }

    @Test
    fun `prefix is concatenated literally without adding a delimiter`() {
        assertEquals(
            "@UP UP\nVLOG",
            format("UP-VLOG.mp4", strategy = ShortTitleStrategy.SPLIT_ALL, prefix = "@UP ")
        )
    }

    @Test
    fun `first line prefix goes to first line`() {
        assertEquals("UP-VLOG-UP\nVLOG", format("UP-VLOG.mp4", prefix = "UP-VLOG-"))
    }

    @Test
    fun `second line prefix goes to second line`() {
        assertEquals(
            "UP\nUP-VLOG-VLOG",
            format("UP-VLOG.mp4", prefix2 = "UP-VLOG-")
        )
    }

    @Test
    fun `both prefixes apply to their own lines`() {
        assertEquals(
            "①UP\n②VLOG\n标题",
            format("UP-VLOG-标题.mp4", prefix = "①", prefix2 = "②")
        )
    }

    @Test
    fun `second line prefix is dropped when title has only one line`() {
        assertEquals("标题", format("标题.mp4", prefix2 = "UP-VLOG-"))
        // 只有一行时第二行文本不会顶到首行，首行文本照常生效
        assertEquals("A-标题", format("标题.mp4", prefix = "A-", prefix2 = "UP-VLOG-"))
    }

    @Test
    fun `raw strategy ignores prefixes`() {
        assertEquals(
            "标题",
            format("标题.mp4", strategy = ShortTitleStrategy.RAW, prefix = "@UP ", prefix2 = "②")
        )
    }

    @Test
    fun `regex first still applies prefix`() {
        assertEquals(
            "正片-第1集\n标题\n第二句",
            format(
                "第1集-标题-第二句.mp4",
                strategy = ShortTitleStrategy.REGEX_FIRST,
                regex = "第\\d+集",
                prefix = "正片-"
            )
        )
    }

    @Test
    fun `prefix does not consume max lines quota`() {
        // 最大行数 2 折叠出的两行保持不变，前缀只是贴在行首，不额外占一行
        assertEquals(
            "UPa\nPbcd",
            format(
                "a-b-c-d.mp4",
                strategy = ShortTitleStrategy.SPLIT_ALL,
                maxLines = 2,
                prefix = "UP",
                prefix2 = "P"
            )
        )
    }

    @Test
    fun `prefix is skipped when the target line already starts with it`() {
        assertEquals(
            "UP\nVLOG",
            format("UP-VLOG.mp4", strategy = ShortTitleStrategy.SPLIT_ALL, prefix = "UP", prefix2 = "VLOG")
        )
    }

    @Test
    fun `newlines inside prefix are stripped`() {
        assertEquals(
            "ABUP\nCD-VLOG",
            format(
                "UP-VLOG.mp4",
                strategy = ShortTitleStrategy.SPLIT_ALL,
                prefix = "A\nB",
                prefix2 = "C\r\nD-"
            )
        )
    }
}
