package me.lingci.dy.player.ui.compose.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThumbRatioPolicyTest {

    @Test
    fun `cache key changes when thumbnail is regenerated in place`() {
        val first = ThumbRatioPolicy.cacheKey("/thumb/a.jpg", 100L, 1000L)
        val regenerated = ThumbRatioPolicy.cacheKey("/thumb/a.jpg", 200L, 1000L)
        val resized = ThumbRatioPolicy.cacheKey("/thumb/a.jpg", 100L, 2000L)

        assertNotEquals(first, regenerated)
        assertNotEquals(first, resized)
        assertEquals(first, ThumbRatioPolicy.cacheKey("/thumb/a.jpg", 100L, 1000L))
    }

    @Test
    fun `ratio is calculated from image bounds`() {
        assertEquals(16f / 9f, ThumbRatioPolicy.ratioFor(1920, 1080)!!, 0.0001f)
        assertEquals(3f / 4f, ThumbRatioPolicy.ratioFor(300, 400)!!, 0.0001f)
    }

    @Test
    fun `unknown bounds are not cached`() {
        assertNull(ThumbRatioPolicy.ratioFor(0, 0))
        assertNull(ThumbRatioPolicy.ratioFor(-1, 100))
        assertNull(ThumbRatioPolicy.ratioFor(100, 0))
    }

    @Test
    fun `extreme ratios are clamped`() {
        assertEquals(ThumbRatioPolicy.MIN_RATIO, ThumbRatioPolicy.ratioFor(1, 100)!!, 0.0001f)
        assertEquals(ThumbRatioPolicy.MAX_RATIO, ThumbRatioPolicy.ratioFor(1000, 1)!!, 0.0001f)
    }
}
