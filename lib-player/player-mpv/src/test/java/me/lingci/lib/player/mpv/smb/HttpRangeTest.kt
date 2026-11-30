package me.lingci.lib.player.mpv.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpRangeTest {

    @Test
    fun `parses full open closed and suffix ranges`() {
        assertEquals(ParsedHttpRange.Full(1000), HttpRangeParser.parse(null, 1000))
        assertEquals(ParsedHttpRange.Partial(100, 999), HttpRangeParser.parse("bytes=100-", 1000))
        assertEquals(ParsedHttpRange.Partial(100, 199), HttpRangeParser.parse("bytes=100-199", 1000))
        assertEquals(ParsedHttpRange.Partial(500, 999), HttpRangeParser.parse("bytes=-500", 1000))
        assertEquals(ParsedHttpRange.Partial(0, 999), HttpRangeParser.parse("bytes=-5000", 1000))
    }

    @Test
    fun `rejects malformed multi and unsatisfiable ranges`() {
        val invalid = listOf(
            "bytes=-0",
            "bytes=1000-",
            "bytes=20-10",
            "bytes=a-b",
            "bytes=0-1,3-4",
            "items=0-1"
        )
        invalid.forEach { value ->
            assertEquals(value, ParsedHttpRange.Unsatisfiable, HttpRangeParser.parse(value, 1000))
        }
        assertEquals(ParsedHttpRange.Unsatisfiable, HttpRangeParser.parse("bytes=0-", 0))
    }

    @Test
    fun `supports offsets beyond int range`() {
        val size = 5L * 1024L * 1024L * 1024L
        val parsed = HttpRangeParser.parse("bytes=3221225472-", size)
        assertTrue(parsed is ParsedHttpRange.Partial)
        parsed as ParsedHttpRange.Partial
        assertEquals(3L * 1024L * 1024L * 1024L, parsed.start)
        assertEquals(size - 1, parsed.end)
        assertFalse(parsed.length <= Int.MAX_VALUE)
    }
}
