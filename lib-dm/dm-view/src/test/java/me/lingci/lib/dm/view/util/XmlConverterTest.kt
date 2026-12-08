package me.lingci.lib.dm.view.util

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class XmlConverterTest {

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
    fun `lenient mode is the default for all read entry points`() {
        val xml = malformedXml()
        val file = File.createTempFile("dm-xml-mode", ".xml")
        try {
            file.writeText(xml)

            assertEquals(2, XmlConverter.fromXmlStr(xml).list.size)
            assertEquals(2, XmlConverter.fromXmlFile(file).list.size)
            assertEquals(2, XmlConverter.fromXmlInput(ByteArrayInputStream(xml.toByteArray())).list.size)
            assertEquals(Triple(10L, 20L, 2), XmlConverter.getMinMaxSendTime(file.path))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `strict mode keeps partial parsing and explicit lenient mode overrides it`() {
        XmlConverter.parseMode = XmlParseMode.STRICT
        val xml = malformedXml()

        assertTrue(XmlConverter.fromXmlStr(xml).list.size < 2)
        assertEquals(2, XmlConverter.fromXmlStr(xml, XmlParseMode.LENIENT).list.size)
    }

    @Test
    fun `lenient mode preserves cdata entities aliases and nested tags`() {
        val xml = """
            <I>
              <SERVER>chat.example.com</SERVER>
              <ID>123</ID>
              <D P="1,1,25,16777215,10,0,user,1" S="16777215,0">
                hello <b>world</b><![CDATA[ & <tag>]]> &amp; &#62;
              </D>
            </I>
        """.trimIndent()

        val data = XmlConverter.fromXmlStr(xml)

        assertEquals("chat.example.com", data.chatServer)
        assertEquals("123", data.chatId)
        assertEquals(1, data.list.size)
        assertEquals("hello world & <tag> & >", data.list.single().content)
        assertEquals("16777215,0", data.list.single().extend)
    }

    @Test
    fun `require complete rejects structural damage after text repair`() {
        val xml = """<i><d p="1,1,25,16777215,10,0,user,1">A&B</i>"""

        try {
            XmlConverter.fromXmlStr(xml, XmlParseMode.LENIENT, requireComplete = true)
            throw AssertionError("Expected incomplete XML to fail")
        } catch (_: Exception) {
            // Expected: text-level repair cannot close a missing </d>.
        }
    }

    private fun malformedXml(): String {
        return """<i><d p="1,1,25,16777215,10,0,user,1">A&B</d><d p="2,1,25,16777215,20,0,user,2">C < D</d></i>"""
    }
}
