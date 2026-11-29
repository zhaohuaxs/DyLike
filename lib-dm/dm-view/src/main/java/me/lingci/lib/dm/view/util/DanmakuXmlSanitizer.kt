package me.lingci.lib.dm.view.util

import me.lingci.lib.base.util.replaceDm

enum class XmlParseMode {
    STRICT,
    LENIENT,
}

object DanmakuXmlSanitizer {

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
