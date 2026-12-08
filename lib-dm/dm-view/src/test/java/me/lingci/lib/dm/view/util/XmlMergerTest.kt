package me.lingci.lib.dm.view.util

import me.lingci.lib.dm.view.entity.DmTrack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

class XmlMergerTest {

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
    fun `merges malformed xml and escapes content once`() {
        val input = File.createTempFile("dm-merge-input", ".xml")
        try {
            input.writeText(
                """<i><d p="1,1,25,16777215,10,0,user,1">A&B < C</d><d p="2,1,25,16777215,20,0,user,2"><![CDATA[D>E]]></d></i>"""
            )
            val output = ByteArrayOutputStream()

            XmlMerger.mergeXmlParts(listOf(DmTrack(input)), output)

            val xml = output.toString(Charsets.UTF_8.name())
            val data = XmlConverter.fromXmlStr(xml)
            assertTrue(xml.contains("A&amp;B &lt; C"))
            assertFalse(xml.contains("&amp;amp;"))
            assertEquals(listOf("A&B < C", "D>E"), data.list.map { it.content })
        } finally {
            input.delete()
        }
    }
}
