package me.lingci.lib.dm.view.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.nio.charset.Charset

class DanmakuXmlSanitizerTest {

    @Test
    fun `repairs bare ampersands and less than signs`() {
        val xml = """<i><d p="1,1,25,16777215,1,0,user,1">A&B < C</d></i>"""

        val repaired = DanmakuXmlSanitizer.repair(xml)
        val parser = XmlPullParserFactory.newInstance().newPullParser().apply {
            setInput(StringReader(repaired))
        }
        var count = 0
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            if (parser.next() == XmlPullParser.START_TAG && parser.name == "d") {
                count++
            }
        }

        assertTrue(repaired.contains("A&amp;B &lt; C"))
        assertEquals(1, count)
    }

    @Test
    fun `preserves cdata comments and valid entities`() {
        val xml = """<i><!-- <d>ignored</d> --><d p="1"><![CDATA[A&B <C>]]> &amp;</d></i>"""

        val repaired = DanmakuXmlSanitizer.repair(xml)

        assertEquals(xml, repaired)
    }

    @Test
    fun `removes invalid control characters`() {
        val xml = "<i>\u0000<d p=\"1\">a\u0001b</d></i>"

        val cleaned = DanmakuXmlSanitizer.clean(xml)

        assertFalse(cleaned.contains('\u0000'))
        assertFalse(cleaned.contains('\u0001'))
        assertEquals("<i><d p=\"1\">ab</d></i>", cleaned)
    }

    @Test
    fun `decodes utf8 bom and utf16 xml bytes`() {
        val xml = """<i><d p="1">弹幕</d></i>"""

        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            xml.toByteArray(Charsets.UTF_8)
        assertEquals(xml, DanmakuXmlSanitizer.decode(utf8Bom))

        val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + xml.toByteArray(Charsets.UTF_16LE)
        assertEquals(xml, DanmakuXmlSanitizer.decode(utf16Le))

        val utf16Be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + xml.toByteArray(Charsets.UTF_16BE)
        assertEquals(xml, DanmakuXmlSanitizer.decode(utf16Be))
    }

    @Test
    fun `decodes declared gbk xml bytes`() {
        val xml = """<?xml version="1.0" encoding="GBK"?><i><d p="1">弹幕</d></i>"""

        assertEquals(xml, DanmakuXmlSanitizer.decode(xml.toByteArray(Charset.forName("GBK"))))
    }
}
