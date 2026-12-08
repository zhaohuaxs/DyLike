package me.lingci.lib.dm.view.converter

import kotlinx.coroutines.runBlocking
import me.lingci.lib.dm.view.util.XmlConverter
import me.lingci.lib.dm.view.util.XmlParseMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File

class StreamXmlParserTest {

    private lateinit var previousMode: XmlParseMode

    @Before
    fun setUp() {
        previousMode = XmlConverter.parseMode
        XmlConverter.parseMode = XmlParseMode.LENIENT
    }

    @After
    fun tearDown() {
        XmlConverter.parseMode = previousMode
    }

    @Test
    fun `ass stream parser recovers malformed xml`() = runBlocking {
        val input = File.createTempFile("dm-ass-input", ".xml")
        try {
            input.writeText(
                """<I><D P="2,1,25,16777215,20,0,user,2">A&B < C</D><d p="1,1,25,16777215,10,0,user,1"><![CDATA[D>E]]></d></I>"""
            )

            val items = StreamXmlParser(input).processSortedXml()

            assertEquals(listOf(1f, 2f), items.map { it.appearTime })
            assertEquals(listOf("D>E", "A&B < C"), items.map { it.text })
        } finally {
            input.delete()
        }
    }

    @Test
    fun `ass stream parser decodes utf8 bom file`() = runBlocking {
        val input = File.createTempFile("dm-ass-bom", ".xml")
        try {
            val body = """<i><d p="1,1,25,16777215,10,0,user,1">带BOM的弹幕</d></i>"""
            input.writeBytes(
                byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
                    body.toByteArray(Charsets.UTF_8)
            )

            val items = StreamXmlParser(input).processSortedXml()

            assertEquals(listOf("带BOM的弹幕"), items.map { it.text })
        } finally {
            input.delete()
        }
    }
}
