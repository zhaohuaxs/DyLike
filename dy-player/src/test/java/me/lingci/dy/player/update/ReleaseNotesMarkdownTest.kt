package me.lingci.dy.player.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseNotesMarkdownTest {

    private fun flattenText(spans: List<MarkdownSpan>): String = buildString {
        for (span in spans) {
            when (span) {
                is MarkdownSpan.Text -> append(span.text)
                is MarkdownSpan.Bold -> append(flattenText(span.children))
                is MarkdownSpan.Italic -> append(flattenText(span.children))
                is MarkdownSpan.Strikethrough -> append(flattenText(span.children))
                is MarkdownSpan.Code -> append(span.code)
                is MarkdownSpan.Link -> append(span.label)
            }
        }
    }

    @Test
    fun `parses real v0_3_1 release notes without leaking markdown syntax`() {
        val raw = """
            ## DyLike v0.3.1

            Compose-only 正式版：旧 View UI 已全部移除，应用只保留 Compose 首页与播放链路。

            ### 主要更新

            - **UI 栈收敛**：删除经典 View/XML 首页、媒体库、资源库、历史、播放列表
            - **播放**：支持外挂音轨（Exo 合并并自动选中新轨道）；MPV 渲染视图可选 Surface / Texture
            - **质量**：抽出播放 / UI 策略类并补充单元测试（`testProdDebugUnitTest` 159 项通过）

            ### 版本信息

            - versionName: 0.3.1 / versionCode: 31
            - 最低系统: Android 7.0 (API 24)

            ### 文件校验

            `SHA-256: 2FE07288A190EC8A3D1DE79EA7A21E3875C429F64E40250A421F6A3C322333A5`
        """.trimIndent()

        val blocks = ReleaseNotesMarkdown.parse(raw)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        val h2 = blocks[0] as MarkdownBlock.Heading
        assertEquals(2, h2.level)
        assertEquals("DyLike v0.3.1", flattenText(h2.spans))

        assertTrue(blocks[1] is MarkdownBlock.Paragraph)
        assertTrue(flattenText((blocks[1] as MarkdownBlock.Paragraph).spans).startsWith("Compose-only"))

        val h3 = blocks[2] as MarkdownBlock.Heading
        assertEquals(3, h3.level)
        assertEquals("主要更新", flattenText(h3.spans))

        val uiBullet = blocks[3] as MarkdownBlock.BulletItem
        assertEquals(0, uiBullet.indentLevel)
        assertTrue(uiBullet.spans.first() is MarkdownSpan.Bold)
        assertEquals("UI 栈收敛", flattenText((uiBullet.spans.first() as MarkdownSpan.Bold).children))

        val qualityBullet = blocks[5] as MarkdownBlock.BulletItem
        val codeSpan = qualityBullet.spans.filterIsInstance<MarkdownSpan.Code>().single()
        assertEquals("testProdDebugUnitTest", codeSpan.code)

        val shaParagraph = blocks.last() as MarkdownBlock.Paragraph
        assertEquals(
            listOf(MarkdownSpan.Code("SHA-256: 2FE07288A190EC8A3D1DE79EA7A21E3875C429F64E40250A421F6A3C322333A5")),
            shaParagraph.spans
        )

        val allRenderedText = blocks.joinToString("\n") { block ->
            when (block) {
                is MarkdownBlock.Heading -> flattenText(block.spans)
                is MarkdownBlock.Paragraph -> flattenText(block.spans)
                is MarkdownBlock.BulletItem -> flattenText(block.spans)
                is MarkdownBlock.OrderedItem -> flattenText(block.spans)
                is MarkdownBlock.BlockQuote -> flattenText(block.spans)
                is MarkdownBlock.CodeBlock -> block.code
                MarkdownBlock.Divider -> ""
            }
        }
        assertFalse(allRenderedText.contains("##"))
        assertFalse(allRenderedText.contains("**"))
        assertFalse(allRenderedText.contains("`"))
    }

    @Test
    fun `preserves snake_case identifiers without italicizing underscores`() {
        val spans = ReleaseNotesMarkdown.parseInline("检查 dy_like_version.json 和 app_meta 表以及 _斜体_")
        assertTrue(spans.none { it is MarkdownSpan.Italic && flattenText(it.children).contains("like") })
        val full = flattenText(spans)
        assertTrue(full.contains("dy_like_version.json"))
        assertTrue(full.contains("app_meta"))
        val italics = spans.filterIsInstance<MarkdownSpan.Italic>()
        assertEquals(1, italics.size)
        assertEquals("斜体", flattenText(italics.single().children))
    }

    @Test
    fun `parses links, ordered lists, code blocks, quotes, dividers, strikethrough, and crlf`() {
        val md = "1. 第一项 [DyLike](https://github.com/zhaohuaxs/DyLike)\r\n" +
            "  - 嵌套子项 ~~已移除~~\r\n" +
            "> 引用说明\r\n" +
            "> 第二行引用\r\n" +
            "---\r\n" +
            "```bash\r\n" +
            "echo hi\r\n" +
            "```\r\n"

        val blocks = ReleaseNotesMarkdown.parse(md)
        assertEquals(5, blocks.size)

        val ordered = blocks[0] as MarkdownBlock.OrderedItem
        assertEquals("1", ordered.number)
        assertEquals(0, ordered.indentLevel)
        assertEquals(
            MarkdownSpan.Link("DyLike", "https://github.com/zhaohuaxs/DyLike"),
            ordered.spans.filterIsInstance<MarkdownSpan.Link>().single()
        )

        val nested = blocks[1] as MarkdownBlock.BulletItem
        assertEquals(1, nested.indentLevel)
        assertEquals(
            "已移除",
            flattenText(nested.spans.filterIsInstance<MarkdownSpan.Strikethrough>().single().children)
        )

        val quote = blocks[2] as MarkdownBlock.BlockQuote
        assertEquals("引用说明\n第二行引用", flattenText(quote.spans))

        assertEquals(MarkdownBlock.Divider, blocks[3])
        assertEquals(MarkdownBlock.CodeBlock("echo hi"), blocks[4])
    }

    @Test
    fun `handles unclosed markers and bold containing inline code safely`() {
        assertEquals(
            listOf(MarkdownSpan.Text("**unclosed")),
            ReleaseNotesMarkdown.parseInline("**unclosed")
        )
        assertEquals(
            listOf(MarkdownSpan.Text("`unclosed")),
            ReleaseNotesMarkdown.parseInline("`unclosed")
        )
        val boldWithCode = ReleaseNotesMarkdown.parseInline("**运行 `cmd**end` 完成**")
        assertEquals(1, boldWithCode.size)
        val bold = boldWithCode.single() as MarkdownSpan.Bold
        assertEquals(
            listOf(
                MarkdownSpan.Text("运行 "),
                MarkdownSpan.Code("cmd**end"),
                MarkdownSpan.Text(" 完成")
            ),
            bold.children
        )
    }

    @Test
    fun `rejects non-http link schemes and parses backslash escapes`() {
        val spans = ReleaseNotesMarkdown.parseInline("""[bad](javascript:alert(1)) \*not italic\*""")
        assertTrue(spans.filterIsInstance<MarkdownSpan.Link>().isEmpty())
        assertTrue(spans.filterIsInstance<MarkdownSpan.Italic>().isEmpty())
        assertTrue(flattenText(spans).contains("*not italic*"))
    }
}
