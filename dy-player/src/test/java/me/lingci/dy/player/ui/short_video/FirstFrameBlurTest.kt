package me.lingci.dy.player.ui.short_video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstFrameBlurTest {

    @Test
    fun `capture size keeps aspect within max dimension`() {
        assertEquals(72 to 128, FirstFrameBlur.captureSize(1080, 1920))
        assertEquals(128 to 72, FirstFrameBlur.captureSize(1920, 1080))
        assertEquals(1 to 1, FirstFrameBlur.captureSize(0, 0))
    }

    @Test
    fun `uniform color stays unchanged and opaque at edges`() {
        val width = 12
        val height = 8
        val pixels = IntArray(width * height) { 0x80336699.toInt() }
        val result = FirstFrameBlur.blurArgb(pixels, width, height, radius = 3)
        assertEquals(width * height, result.size)
        result.forEach { pixel ->
            assertEquals(0xFF336699.toInt(), pixel)
        }
    }

    @Test
    fun `blur spreads a center impulse`() {
        val width = 9
        val height = 9
        val pixels = IntArray(width * height)
        pixels[4 * width + 4] = -1
        val result = FirstFrameBlur.blurArgb(pixels, width, height, radius = 1, passes = 1)
        val center = result[4 * width + 4]
        val neighbor = result[4 * width + 5]
        val corner = result[0]
        assertNotEquals(pixels[4 * width + 4], center)
        assertTrue((center and 0xFF) in 1..254)
        assertTrue((neighbor and 0xFF) > 0)
        assertEquals(-0x1000000, corner)
        result.forEach { assertEquals(0xFF, (it ushr 24) and 0xFF) }
    }

    @Test
    fun `frost lifts dark colors toward translucent white`() {
        val pixels = IntArray(4) { 0xFF202428.toInt() }
        val frosted = FirstFrameBlur.frostArgb(pixels)
        frosted.forEach { pixel ->
            assertEquals(0xFF, (pixel ushr 24) and 0xFF)
            assertTrue(((pixel shr 16) and 0xFF) > 0x20)
            assertTrue(((pixel shr 8) and 0xFF) > 0x24)
            assertTrue((pixel and 0xFF) > 0x28)
        }
    }

    @Test
    fun `frost reduces saturation`() {
        val frosted = FirstFrameBlur.frostArgb(intArrayOf(0xFFFF0000.toInt()))[0]
        val r = (frosted shr 16) and 0xFF
        val g = (frosted shr 8) and 0xFF
        val b = frosted and 0xFF
        assertTrue(g > 0)
        assertEquals(g, b)
        assertTrue(r - g < 255)
    }
}
