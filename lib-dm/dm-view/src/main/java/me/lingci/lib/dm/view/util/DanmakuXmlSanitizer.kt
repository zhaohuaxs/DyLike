package me.lingci.lib.dm.view.util

import me.lingci.lib.base.util.replaceDm
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

enum class XmlParseMode {
    STRICT,
    LENIENT,
}

object DanmakuXmlSanitizer {

    private val declaredEncoding = Regex(
        """encoding\s*=\s*["']([A-Za-z0-9._-]+)["']""",
        RegexOption.IGNORE_CASE
    )

    /**
     * 按 BOM / UTF-16 字节特征解码 XML，无特征时读取 XML 声明中的 encoding，
     * 最后回退 UTF-8；返回值会去掉 BOM。
     *
     * 各弹幕入口统一走这里，避免固定 UTF-8 解码让带 BOM、UTF-16 或 GBK 声明的文件
     * 在 XmlPullParser / DocumentBuilder 中解析失败或出现乱码。
     */
    fun decode(bytes: ByteArray): String {
        val detected = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() &&
                bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() -> StandardCharsets.UTF_8
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xFE.toByte() -> StandardCharsets.UTF_16LE
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() &&
                bytes[1] == 0xFF.toByte() -> StandardCharsets.UTF_16BE
            bytes.size >= 4 && bytes[0] == 0.toByte() && bytes[1] == '<'.code.toByte() &&
                bytes[2] == 0.toByte() -> StandardCharsets.UTF_16BE
            bytes.size >= 4 && bytes[0] == '<'.code.toByte() && bytes[1] == 0.toByte() &&
                bytes[2] == '?'.code.toByte() -> StandardCharsets.UTF_16LE
            else -> null
        }
        val charset = detected ?: declaredCharset(bytes) ?: StandardCharsets.UTF_8
        return String(bytes, charset).removePrefix("\uFEFF")
    }

    private fun declaredCharset(bytes: ByteArray): Charset? {
        if (bytes.isEmpty()) return null
        val header = String(bytes, 0, minOf(bytes.size, 256), StandardCharsets.ISO_8859_1)
        val name = declaredEncoding.find(header)?.groupValues?.getOrNull(1) ?: return null
        return runCatching { Charset.forName(name) }.getOrNull()
    }

    private val protectedSections = Regex(
        """<!--.*?-->|<!\[CDATA\[.*?\]\]>|<\?.*?\?>|<!DOCTYPE(?:[^>"']|"[^"]*"|'[^']*')*>""",
        RegexOption.DOT_MATCHES_ALL
    )
    private val invalidAmpersands = Regex(
        """&(?!amp;|lt;|gt;|apos;|quot;|#[0-9]+;|#x[0-9A-Fa-f]+;)"""
    )
    private val invalidLessThan = Regex(
        """<(?!/?[A-Za-z_][A-Za-z0-9_.:-]*(?:\s|/?>))"""
    )

    fun clean(xml: String): String {
        return xml.replaceDm()
    }

    fun prepare(xml: String, mode: XmlParseMode): String {
        return if (mode == XmlParseMode.STRICT) xml else repair(xml)
    }

    fun repair(xml: String): String {
        val cleaned = clean(xml)
        return buildString {
            var start = 0
            for (match in protectedSections.findAll(cleaned)) {
                append(repairUnprotected(cleaned.substring(start, match.range.first)))
                append(match.value)
                start = match.range.last + 1
            }
            append(repairUnprotected(cleaned.substring(start)))
        }
    }

    private fun repairUnprotected(xml: String): String {
        return xml.replace(invalidAmpersands, "&amp;")
            .replace(invalidLessThan, "&lt;")
    }
}
