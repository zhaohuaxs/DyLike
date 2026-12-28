package me.lingci.dy.player.update

sealed interface MarkdownSpan {
    data class Text(val text: String) : MarkdownSpan
    data class Bold(val children: List<MarkdownSpan>) : MarkdownSpan
    data class Italic(val children: List<MarkdownSpan>) : MarkdownSpan
    data class Strikethrough(val children: List<MarkdownSpan>) : MarkdownSpan
    data class Code(val code: String) : MarkdownSpan
    data class Link(val label: String, val url: String) : MarkdownSpan
}

sealed interface MarkdownBlock {
    data class Heading(val level: Int, val spans: List<MarkdownSpan>) : MarkdownBlock
    data class Paragraph(val spans: List<MarkdownSpan>) : MarkdownBlock
    data class BulletItem(val indentLevel: Int, val spans: List<MarkdownSpan>) : MarkdownBlock
    data class OrderedItem(val indentLevel: Int, val number: String, val spans: List<MarkdownSpan>) : MarkdownBlock
    data class BlockQuote(val spans: List<MarkdownSpan>) : MarkdownBlock
    data class CodeBlock(val code: String) : MarkdownBlock
    data object Divider : MarkdownBlock
}

/**
 * 零依赖轻量级 Markdown 解析器，专为 GitHub Release 更新说明设计。
 *
 * 保持纯 Kotlin（无 Android / Compose 依赖），可直接做 JVM 单元测试。
 */
object ReleaseNotesMarkdown {

    private val FENCE_REGEX = Regex("""^\s{0,3}```.*$""")
    private val DIVIDER_REGEX = Regex("""^\s{0,3}([-*_])(?:\s*\1){2,}\s*$""")
    private val HEADING_REGEX = Regex("""^\s{0,3}(#{1,6})\s+(.*)$""")
    private val TRAILING_HASHES_REGEX = Regex("""\s+#+\s*$""")
    private val BULLET_REGEX = Regex("""^(\s*)[-*+]\s+(.*)$""")
    private val ORDERED_REGEX = Regex("""^(\s*)(\d+)\.\s+(.*)$""")
    private val BLOCKQUOTE_REGEX = Regex("""^\s{0,3}>\s?(.*)$""")

    private const val ESCAPABLE_CHARS = """\`*_~[]()#+-.!"""

    fun parse(markdown: String): List<MarkdownBlock> {
        if (markdown.isBlank()) return emptyList()
        val lines = markdown
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')

        val blocks = mutableListOf<MarkdownBlock>()
        val paragraphLines = mutableListOf<String>()
        val quoteLines = mutableListOf<String>()

        fun flushParagraph() {
            if (paragraphLines.isNotEmpty()) {
                val joined = paragraphLines.joinToString("\n").trim()
                if (joined.isNotEmpty()) {
                    blocks.add(MarkdownBlock.Paragraph(parseInline(joined)))
                }
                paragraphLines.clear()
            }
        }

        fun flushQuote() {
            if (quoteLines.isNotEmpty()) {
                val joined = quoteLines.joinToString("\n").trim()
                blocks.add(MarkdownBlock.BlockQuote(parseInline(joined)))
                quoteLines.clear()
            }
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]

            // Fenced code block (``` ... ```)
            if (FENCE_REGEX.matches(line)) {
                flushParagraph()
                flushQuote()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !FENCE_REGEX.matches(lines[i])) {
                    codeLines.add(lines[i])
                    i++
                }
                if (i < lines.size) i++ // consume closing fence
                blocks.add(MarkdownBlock.CodeBlock(codeLines.joinToString("\n")))
                continue
            }

            // Blank line ends paragraph / quote
            if (line.isBlank()) {
                flushParagraph()
                flushQuote()
                i++
                continue
            }

            // Blockquote
            val quoteMatch = BLOCKQUOTE_REGEX.matchEntire(line)
            if (quoteMatch != null) {
                flushParagraph()
                quoteLines.add(quoteMatch.groupValues[1])
                i++
                continue
            } else {
                flushQuote()
            }

            // Horizontal divider
            if (DIVIDER_REGEX.matches(line)) {
                flushParagraph()
                blocks.add(MarkdownBlock.Divider)
                i++
                continue
            }

            // ATX heading
            val headingMatch = HEADING_REGEX.matchEntire(line)
            if (headingMatch != null) {
                flushParagraph()
                val level = headingMatch.groupValues[1].length
                val content = headingMatch.groupValues[2]
                    .replace(TRAILING_HASHES_REGEX, "")
                    .trim()
                blocks.add(MarkdownBlock.Heading(level, parseInline(content)))
                i++
                continue
            }

            // Unordered list item
            val bulletMatch = BULLET_REGEX.matchEntire(line)
            if (bulletMatch != null) {
                flushParagraph()
                val indent = computeIndentLevel(bulletMatch.groupValues[1])
                val content = bulletMatch.groupValues[2].trim()
                blocks.add(MarkdownBlock.BulletItem(indent, parseInline(content)))
                i++
                continue
            }

            // Ordered list item
            val orderedMatch = ORDERED_REGEX.matchEntire(line)
            if (orderedMatch != null) {
                flushParagraph()
                val indent = computeIndentLevel(orderedMatch.groupValues[1])
                val number = orderedMatch.groupValues[2]
                val content = orderedMatch.groupValues[3].trim()
                blocks.add(MarkdownBlock.OrderedItem(indent, number, parseInline(content)))
                i++
                continue
            }

            // Plain paragraph line
            paragraphLines.add(line.trimEnd())
            i++
        }

        flushParagraph()
        flushQuote()
        return blocks
    }

    fun parseInline(text: String): List<MarkdownSpan> {
        if (text.isEmpty()) return emptyList()
        val spans = mutableListOf<MarkdownSpan>()
        val buffer = StringBuilder()

        fun flushText() {
            if (buffer.isNotEmpty()) {
                spans.add(MarkdownSpan.Text(buffer.toString()))
                buffer.setLength(0)
            }
        }

        var i = 0
        val len = text.length
        while (i < len) {
            val ch = text[i]

            // Backslash escape
            if (ch == '\\' && i + 1 < len && text[i + 1] in ESCAPABLE_CHARS) {
                buffer.append(text[i + 1])
                i += 2
                continue
            }

            // Inline code (`...` or multi-backtick)
            if (ch == '`') {
                var tickEnd = i
                while (tickEnd < len && text[tickEnd] == '`') tickEnd++
                val tickCount = tickEnd - i
                val ticks = text.substring(i, tickEnd)
                val closeIndex = findExactBacktickRun(text, tickCount, tickEnd)
                if (closeIndex != -1) {
                    flushText()
                    var rawCode = text.substring(tickEnd, closeIndex)
                    if (rawCode.length >= 2 && rawCode.startsWith(' ') && rawCode.endsWith(' ') && rawCode.any { it != ' ' }) {
                        rawCode = rawCode.substring(1, rawCode.length - 1)
                    }
                    spans.add(MarkdownSpan.Code(rawCode))
                    i = closeIndex + tickCount
                } else {
                    buffer.append(ticks)
                    i = tickEnd
                }
                continue
            }

            // Link [label](url)
            if (ch == '[') {
                val parsedLink = tryParseLink(text, i)
                if (parsedLink != null) {
                    flushText()
                    spans.add(parsedLink.first)
                    i = parsedLink.second
                    continue
                }
            }

            // Bold: **...** or __...__
            if (ch == '*' && i + 1 < len && text[i + 1] == '*') {
                val close = findClosingDelimiter(text, "**", i + 2, requireWordBoundary = false)
                if (close > i + 2) {
                    flushText()
                    spans.add(MarkdownSpan.Bold(parseInline(text.substring(i + 2, close))))
                    i = close + 2
                    continue
                }
            }
            if (ch == '_' && i + 1 < len && text[i + 1] == '_' && isWordBoundaryBefore(text, i)) {
                val close = findClosingDelimiter(text, "__", i + 2, requireWordBoundary = true)
                if (close > i + 2) {
                    flushText()
                    spans.add(MarkdownSpan.Bold(parseInline(text.substring(i + 2, close))))
                    i = close + 2
                    continue
                }
            }

            // Strikethrough: ~~...~~
            if (ch == '~' && i + 1 < len && text[i + 1] == '~') {
                val close = findClosingDelimiter(text, "~~", i + 2, requireWordBoundary = false)
                if (close > i + 2) {
                    flushText()
                    spans.add(MarkdownSpan.Strikethrough(parseInline(text.substring(i + 2, close))))
                    i = close + 2
                    continue
                }
            }

            // Italic: *...*
            if (ch == '*' && (i + 1 < len && text[i + 1] != '*' && !text[i + 1].isWhitespace())) {
                val close = findClosingSingleMarker(text, '*', i + 1, requireWordBoundary = false)
                if (close > i + 1) {
                    flushText()
                    spans.add(MarkdownSpan.Italic(parseInline(text.substring(i + 1, close))))
                    i = close + 1
                    continue
                }
            }

            // Italic: _..._ (respect word boundaries so snake_case is preserved)
            if (ch == '_' && isWordBoundaryBefore(text, i) && i + 1 < len && text[i + 1] != '_' && !text[i + 1].isWhitespace()) {
                val close = findClosingSingleMarker(text, '_', i + 1, requireWordBoundary = true)
                if (close > i + 1) {
                    flushText()
                    spans.add(MarkdownSpan.Italic(parseInline(text.substring(i + 1, close))))
                    i = close + 1
                    continue
                }
            }

            buffer.append(ch)
            i++
        }

        flushText()
        return spans
    }

    private fun computeIndentLevel(leadingWhitespace: String): Int {
        val spaces = leadingWhitespace.replace("\t", "  ").length
        return (spaces / 2).coerceAtMost(3)
    }

    private fun isWordBoundaryBefore(text: String, index: Int): Boolean {
        return index == 0 || !text[index - 1].isLetterOrDigit()
    }

    private fun isWordBoundaryAfter(text: String, endExclusive: Int): Boolean {
        return endExclusive >= text.length || !text[endExclusive].isLetterOrDigit()
    }

    private fun findExactBacktickRun(text: String, tickCount: Int, start: Int): Int {
        var i = start
        val len = text.length
        while (i < len) {
            if (text[i] == '`') {
                var end = i
                while (end < len && text[end] == '`') end++
                if (end - i == tickCount) return i
                i = end
            } else {
                i++
            }
        }
        return -1
    }

    private fun tryParseLink(text: String, start: Int): Pair<MarkdownSpan.Link, Int>? {
        val len = text.length
        var i = start + 1
        while (i < len) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < len) {
                i += 2
                continue
            }
            if (ch == '\n') return null
            if (ch == ']') break
            i++
        }
        if (i >= len || text[i] != ']') return null
        val label = text.substring(start + 1, i)
        if (label.isEmpty()) return null
        if (i + 1 >= len || text[i + 1] != '(') return null

        val urlStart = i + 2
        var j = urlStart
        while (j < len) {
            val ch = text[j]
            if (ch == '\n') return null
            if (ch == ')') break
            j++
        }
        if (j >= len || text[j] != ')') return null
        val url = text.substring(urlStart, j).trim()
        val isHttp = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
        if (!isHttp) return null
        return MarkdownSpan.Link(label, url) to (j + 1)
    }

    private fun findClosingDelimiter(
        text: String,
        delimiter: String,
        start: Int,
        requireWordBoundary: Boolean
    ): Int {
        var i = start
        val len = text.length
        val dLen = delimiter.length
        while (i <= len - dLen) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < len) {
                i += 2
                continue
            }
            if (ch == '`') {
                var tickEnd = i
                while (tickEnd < len && text[tickEnd] == '`') tickEnd++
                val close = findExactBacktickRun(text, tickEnd - i, tickEnd)
                if (close != -1) {
                    i = close + (tickEnd - i)
                    continue
                }
                i = tickEnd
                continue
            }
            if (text.startsWith(delimiter, i)) {
                val endExclusive = i + dLen
                if (!requireWordBoundary || isWordBoundaryAfter(text, endExclusive)) {
                    return i
                }
            }
            i++
        }
        return -1
    }

    private fun findClosingSingleMarker(
        text: String,
        marker: Char,
        start: Int,
        requireWordBoundary: Boolean
    ): Int {
        var i = start
        val len = text.length
        while (i < len) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < len) {
                i += 2
                continue
            }
            if (ch == '`') {
                var tickEnd = i
                while (tickEnd < len && text[tickEnd] == '`') tickEnd++
                val close = findExactBacktickRun(text, tickEnd - i, tickEnd)
                if (close != -1) {
                    i = close + (tickEnd - i)
                    continue
                }
                i = tickEnd
                continue
            }
            if (ch == marker) {
                // Skip double markers like ** or __
                if (i + 1 < len && text[i + 1] == marker) {
                    i += 2
                    continue
                }
                val prev = text[i - 1]
                val boundaryOk = !requireWordBoundary || isWordBoundaryAfter(text, i + 1)
                if (!prev.isWhitespace() && boundaryOk) {
                    return i
                }
            }
            i++
        }
        return -1
    }
}
