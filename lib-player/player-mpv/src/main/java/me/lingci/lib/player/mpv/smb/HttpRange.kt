package me.lingci.lib.player.mpv.smb

sealed interface ParsedHttpRange {
    data class Full(val size: Long) : ParsedHttpRange
    data class Partial(val start: Long, val end: Long) : ParsedHttpRange {
        val length: Long get() = end - start + 1
    }
    data object Unsatisfiable : ParsedHttpRange
}

object HttpRangeParser {

    fun parse(header: String?, size: Long): ParsedHttpRange {
        if (size < 0) return ParsedHttpRange.Unsatisfiable
        val value = header?.trim().orEmpty()
        if (value.isEmpty()) return ParsedHttpRange.Full(size)
        if (value.contains(',') || !value.startsWith("bytes=", ignoreCase = true)) {
            return ParsedHttpRange.Unsatisfiable
        }

        val spec = value.substring("bytes=".length).trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return ParsedHttpRange.Unsatisfiable
        val first = spec.substring(0, dash).trim()
        val last = spec.substring(dash + 1).trim()

        if (first.isEmpty()) {
            val suffix = last.toLongOrNull() ?: return ParsedHttpRange.Unsatisfiable
            if (suffix <= 0 || size <= 0) return ParsedHttpRange.Unsatisfiable
            val length = minOf(suffix, size)
            return ParsedHttpRange.Partial(size - length, size - 1)
        }

        val start = first.toLongOrNull() ?: return ParsedHttpRange.Unsatisfiable
        if (start < 0 || start >= size) return ParsedHttpRange.Unsatisfiable
        if (last.isEmpty()) return ParsedHttpRange.Partial(start, size - 1)

        val requestedEnd = last.toLongOrNull() ?: return ParsedHttpRange.Unsatisfiable
        if (requestedEnd < start) return ParsedHttpRange.Unsatisfiable
        return ParsedHttpRange.Partial(start, minOf(requestedEnd, size - 1))
    }
}
