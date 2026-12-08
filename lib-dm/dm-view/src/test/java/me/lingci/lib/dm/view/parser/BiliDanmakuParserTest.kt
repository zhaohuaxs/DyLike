package me.lingci.lib.dm.view.parser

import master.flame.danmaku.danmaku.model.DanmakuTimer
import master.flame.danmaku.danmaku.model.android.DanmakuContext
import master.flame.danmaku.danmaku.parser.android.AndroidFileSource
import me.lingci.lib.dm.view.util.XmlConverter
import me.lingci.lib.dm.view.util.XmlParseMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream

class BiliDanmakuParserTest {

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
    fun `recovers malformed xml without losing comments`() {
        val xml = """
            <i>
              <d p="1,1,25,16777215,1,0,user,1">A&B < C</d>
              <d p="2,1,25,16777215,1,0,user,2">second</d>
            </i>
        """.trimIndent()

        val result = parse(xml)

        assertEquals(2, result?.size())
        assertEquals(listOf("A&B < C", "second"), result?.items?.map { it.text.toString() })
    }

    @Test
    fun `parses valid cdata comments`() {
        val xml = """
            <i>
              <d p="1,1,25,16777215,1,0,user,1"><![CDATA[A&B < C]]></d>
              <d p="2,1,25,16777215,1,0,user,2">second</d>
            </i>
        """.trimIndent()

        val result = parse(xml)

        assertEquals(2, result?.size())
        assertEquals(listOf("A&B < C", "second"), result?.items?.map { it.text.toString() })
    }

    @Test
    fun `strict mode disables malformed xml recovery`() {
        XmlConverter.parseMode = XmlParseMode.STRICT
        val xml = """<i><d p="1,1,25,16777215,1,0,user,1">A&B</d><d p="2,1,25,16777215,1,0,user,2">second</d></i>"""

        val result = parse(xml)

        assertTrue((result?.size() ?: 0) < 2)
    }

    private fun parse(xml: String): master.flame.danmaku.danmaku.model.android.Danmakus? {
        val parser = BiliDanmakuParser()
        parser.setConfig(DanmakuContext.create())
        parser.setTimer(DanmakuTimer())
        parser.load(AndroidFileSource(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8))))
        return parser.parse()
    }
}
