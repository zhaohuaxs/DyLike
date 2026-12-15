package me.lingci.lib.dm.view.converter

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AssMarginConversionTest {

    private fun convert(config: AssConfig, xml: String): String = runBlocking {
        val input = File.createTempFile("dm-ass-margin", ".xml")
        val output = File.createTempFile("dm-ass-margin", ".ass")
        try {
            input.writeText(xml)
            OptimizedDanmakuConverter(config).convertXmlToAss(input.absolutePath, output.absolutePath)
            output.readText()
        } finally {
            input.delete()
            output.delete()
        }
    }

    @Test
    fun `rolling danmaku is flush with screen edges by default`() {
        val ass = convert(AssConfig(), """<i><d p="1.5,1,25,16777215,10,0,u,1">abcdefghij</d></i>""")

        assertTrue(ass.contains("\\move(1920,1,-200,1)"))
    }

    @Test
    fun `horizontal margin insets rolling danmaku travel ends`() {
        val ass = convert(
            AssConfig(marginH = 50),
            """<i><d p="1.5,1,25,16777215,10,0,u,1">abcdefghij</d></i>"""
        )

        assertTrue(ass.contains("\\move(1970,1,-250,1)"))
    }

    @Test
    fun `row spacing adds gap between adjacent rolling rows`() {
        val ass = convert(
            AssConfig(rowSpacing = 12),
            """<i>
                <d p="1.5,1,25,16777215,10,0,u,1">abcdefghij</d>
                <d p="1.5,1,25,16777215,10,0,u,2">abcdefghij</d>
            </i>"""
        )

        assertTrue(ass.contains("\\move(1920,1,-200,1)"))
        assertTrue(ass.contains("\\move(1920,53,-200,53)"))
    }

    @Test
    fun `row spacing adds gap between top fixed rows`() {
        val ass = convert(
            AssConfig(rowSpacing = 12),
            """<i>
                <d p="1,5,25,16777215,10,0,u,1">top</d>
                <d p="1,5,25,16777215,10,0,u,2">top</d>
            </i>"""
        )

        assertTrue(ass.contains("\\pos(960,1)"))
        assertTrue(ass.contains("\\pos(960,53)"))
    }

    @Test
    fun `row spacing adds gap between bottom fixed rows`() {
        val ass = convert(
            AssConfig(rowSpacing = 12),
            """<i>
                <d p="1,4,25,16777215,10,0,u,1">bottom</d>
                <d p="1,4,25,16777215,10,0,u,2">bottom</d>
            </i>"""
        )

        assertTrue(ass.contains("\\pos(960,1080)"))
        assertTrue(ass.contains("\\pos(960,1028)"))
    }

    @Test
    fun `bottom danmaku survive reduced display area`() {
        val ass = convert(
            AssConfig(displayArea = 0.5f),
            """<i><d p="1,4,25,16777215,10,0,u,1">bottom</d></i>"""
        )

        assertTrue(ass.contains("\\pos(960,1080)"))
    }

    @Test
    fun `outline is written to style line`() {
        val header = AssGenerator(AssConfig(outline = 2.5f)).generateHeader()

        assertTrue(header.contains(",1,2.5,0.0,"))
    }
}
