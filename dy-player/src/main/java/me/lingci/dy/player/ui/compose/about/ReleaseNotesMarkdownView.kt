package me.lingci.dy.player.ui.compose.about

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.lingci.dy.player.ui.compose.theme.BrandHue
import me.lingci.dy.player.ui.compose.theme.DyLikeColors
import me.lingci.dy.player.ui.compose.theme.DyLikeTheme
import me.lingci.dy.player.ui.compose.theme.LocalDyLikeColors
import me.lingci.dy.player.ui.compose.theme.ThemeMode
import me.lingci.dy.player.update.MarkdownBlock
import me.lingci.dy.player.update.MarkdownSpan
import me.lingci.dy.player.update.ReleaseNotesMarkdown

/**
 * GitHub Release 更新说明 Markdown 渲染视图。
 *
 * 视觉风格对齐 GitHub Release 页面：
 * - H1/H2 粗体标题 + 细分割线
 * - H3–H6 粗体小节标题
 * - 悬挂缩进无序/有序列表
 * - 正文粗体主色高亮、等宽药丸背景行内代码、可点击链接
 */
@Composable
fun ReleaseNotesMarkdownView(
    markdown: String,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val c = LocalDyLikeColors.current
    val blocks = remember(markdown) { ReleaseNotesMarkdown.parse(markdown) }
    val codeBg = remember(c.dark) {
        if (c.dark) Color.White.copy(alpha = 0.12f) else Color(0xFF1F2329).copy(alpha = 0.08f)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        blocks.forEachIndexed { index, block ->
            val isFirst = index == 0
            when (block) {
                is MarkdownBlock.Heading -> HeadingBlock(
                    block = block,
                    isFirst = isFirst,
                    colors = c,
                    codeBg = codeBg,
                    onOpenUrl = onOpenUrl
                )

                is MarkdownBlock.Paragraph -> Text(
                    text = buildMarkdownAnnotatedString(block.spans, c, codeBg, onOpenUrl),
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    color = c.textSecondary,
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                is MarkdownBlock.BulletItem -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = (4 + block.indentLevel * 14).dp, bottom = 5.dp)
                ) {
                    Text(
                        text = "•",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            lineHeight = 21.sp
                        ),
                        color = c.textPrimary,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Text(
                        text = buildMarkdownAnnotatedString(block.spans, c, codeBg, onOpenUrl),
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                        color = c.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                }

                is MarkdownBlock.OrderedItem -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = (4 + block.indentLevel * 14).dp, bottom = 5.dp)
                ) {
                    Text(
                        text = "${block.number}.",
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                        color = c.textPrimary,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Text(
                        text = buildMarkdownAnnotatedString(block.spans, c, codeBg, onOpenUrl),
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                        color = c.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                }

                is MarkdownBlock.BlockQuote -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min)
                        .padding(bottom = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(c.hairline)
                    )
                    Text(
                        text = buildMarkdownAnnotatedString(block.spans, c, codeBg, onOpenUrl),
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                        color = c.textTertiary,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 10.dp, top = 1.dp, bottom = 1.dp)
                    )
                }

                is MarkdownBlock.CodeBlock -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(codeBg)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = block.code,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = c.textPrimary
                    )
                }

                MarkdownBlock.Divider -> HorizontalDivider(
                    color = c.hairline,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun HeadingBlock(
    block: MarkdownBlock.Heading,
    isFirst: Boolean,
    colors: DyLikeColors,
    codeBg: Color,
    onOpenUrl: (String) -> Unit
) {
    val isMajor = block.level <= 2
    val fontSize = when (block.level) {
        1 -> 19.sp
        2 -> 17.sp
        else -> 15.sp
    }
    val lineHeight = when (block.level) {
        1 -> 26.sp
        2 -> 24.sp
        else -> 21.sp
    }
    if (!isFirst) {
        Spacer(Modifier.height(14.dp))
    }
    Text(
        text = buildMarkdownAnnotatedString(block.spans, colors, codeBg, onOpenUrl),
        fontWeight = FontWeight.Bold,
        fontSize = fontSize,
        lineHeight = lineHeight,
        color = colors.textPrimary
    )
    if (isMajor) {
        HorizontalDivider(
            color = colors.hairline,
            modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
        )
    } else {
        Spacer(Modifier.height(6.dp))
    }
}

private fun buildMarkdownAnnotatedString(
    spans: List<MarkdownSpan>,
    colors: DyLikeColors,
    codeBg: Color,
    onOpenUrl: (String) -> Unit
): AnnotatedString = buildAnnotatedString {
    appendMarkdownSpans(spans, colors, codeBg, onOpenUrl)
}

private fun AnnotatedString.Builder.appendMarkdownSpans(
    spans: List<MarkdownSpan>,
    colors: DyLikeColors,
    codeBg: Color,
    onOpenUrl: (String) -> Unit
) {
    for (span in spans) {
        when (span) {
            is MarkdownSpan.Text -> append(span.text)

            is MarkdownSpan.Bold -> withStyle(
                SpanStyle(fontWeight = FontWeight.Bold, color = colors.textPrimary)
            ) {
                appendMarkdownSpans(span.children, colors, codeBg, onOpenUrl)
            }

            is MarkdownSpan.Italic -> withStyle(
                SpanStyle(fontStyle = FontStyle.Italic)
            ) {
                appendMarkdownSpans(span.children, colors, codeBg, onOpenUrl)
            }

            is MarkdownSpan.Strikethrough -> withStyle(
                SpanStyle(textDecoration = TextDecoration.LineThrough)
            ) {
                appendMarkdownSpans(span.children, colors, codeBg, onOpenUrl)
            }

            is MarkdownSpan.Code -> withStyle(
                SpanStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    color = colors.textPrimary,
                    background = codeBg
                )
            ) {
                append('\u2009')
                append(span.code)
                append('\u2009')
            }

            is MarkdownSpan.Link -> withLink(
                LinkAnnotation.Url(
                    url = span.url,
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = colors.accent,
                            textDecoration = TextDecoration.Underline
                        )
                    ),
                    linkInteractionListener = { onOpenUrl(span.url) }
                )
            ) {
                append(span.label)
            }
        }
    }
}

private const val SAMPLE_RELEASE_NOTES = """
## DyLike v0.3.1

Compose-only 正式版：旧 View UI 已全部移除，应用只保留 Compose 首页与播放链路。

### 主要更新

- **UI 栈收敛**：删除经典 View/XML 首页、媒体库、资源库、历史、播放列表等旧页面与布局
- **播放**：支持外挂音轨（Exo 合并并自动选中新轨道）；MPV 渲染视图可选 Surface / Texture
- **质量**：抽出播放 / UI 策略类并补充单元测试（`testProdDebugUnitTest` 159 项通过）

### 版本信息

- versionName: 0.3.1 / versionCode: 31
- 最低系统: Android 7.0 (API 24)
- 架构: arm64-v8a

### 文件校验

`SHA-256: 2FE07288A190EC8A3D1DE79EA7A21E3875C429F64E40250A421F6A3C322333A5`
"""

@Preview(showBackground = true, backgroundColor = 0xFFFFFFFF, widthDp = 340)
@Composable
private fun ReleaseNotesMarkdownLightPreview() {
    DyLikeTheme(ThemeMode.Light, BrandHue.Purple, false) {
        ReleaseNotesMarkdownView(
            markdown = SAMPLE_RELEASE_NOTES.trimIndent(),
            onOpenUrl = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF171A21, widthDp = 340)
@Composable
private fun ReleaseNotesMarkdownDarkPreview() {
    DyLikeTheme(ThemeMode.Dark, BrandHue.Purple, false) {
        ReleaseNotesMarkdownView(
            markdown = SAMPLE_RELEASE_NOTES.trimIndent(),
            onOpenUrl = {},
            modifier = Modifier.padding(16.dp)
        )
    }
}
