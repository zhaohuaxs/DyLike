package me.lingci.dy.player.ui.short_video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortVideoOrientationPolicyTest {

    @Test
    fun `keep portrait locks portrait`() {
        assertEquals(
            ShortVideoOrientation.PORTRAIT,
            ShortVideoOrientationPolicy.orientationFor(keepPortrait = true)
        )
    }

    @Test
    fun `toggle off follows system rotation`() {
        assertEquals(
            ShortVideoOrientation.UNSPECIFIED,
            ShortVideoOrientationPolicy.orientationFor(keepPortrait = false)
        )
    }

    @Test
    fun `policy applies before video view is constructed`() {
        assertTrue(
            ShortVideoOrientationPolicy.shouldApply(
                isVideoViewInitialized = false,
                isFullScreen = false,
            )
        )
    }

    @Test
    fun `policy applies in normal player state`() {
        assertTrue(
            ShortVideoOrientationPolicy.shouldApply(
                isVideoViewInitialized = true,
                isFullScreen = false,
            )
        )
    }

    @Test
    fun `policy does not override manual fullscreen landscape`() {
        assertFalse(
            ShortVideoOrientationPolicy.shouldApply(
                isVideoViewInitialized = true,
                isFullScreen = true,
            )
        )
    }
}
