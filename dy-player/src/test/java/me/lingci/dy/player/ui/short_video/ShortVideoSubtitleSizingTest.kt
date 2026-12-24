package me.lingci.dy.player.ui.short_video

import org.junit.Assert.assertEquals
import org.junit.Test

class ShortVideoSubtitleSizingTest {

    @Test
    fun `phone portrait video uses five percent of rendered width`() {
        val density = 2.75f
        val renderedWidthPx = 1080f

        assertEquals(1080f, ShortVideoSubtitleSizing.effectiveWidthPx(renderedWidthPx, density), 0.01f)
        assertEquals(54f, ShortVideoSubtitleSizing.textSizePx(renderedWidthPx, density), 0.01f)
        assertEquals(950.4f, ShortVideoSubtitleSizing.captionBoxWidthPx(renderedWidthPx, density), 0.01f)
        assertEquals(4.86f, ShortVideoSubtitleSizing.edgeStrokeWidthPx(renderedWidthPx, density), 0.01f)
    }

    @Test
    fun `tablet landscape vertical video is based on rendered picture width`() {
        val density = 1.75f
        // 11 寸 16:10 平板横屏：9:16 视频高度撑满，渲染宽约 514dp。
        val renderedWidthPx = 514f * density

        assertEquals(renderedWidthPx, ShortVideoSubtitleSizing.effectiveWidthPx(renderedWidthPx, density), 0.01f)
        assertEquals(renderedWidthPx * 0.05f, ShortVideoSubtitleSizing.textSizePx(renderedWidthPx, density), 0.01f)
        assertEquals(renderedWidthPx * 0.88f, ShortVideoSubtitleSizing.captionBoxWidthPx(renderedWidthPx, density), 0.01f)
    }

    @Test
    fun `wide rendered frame is capped at 520dp`() {
        val density = 2f
        // 1400px = 700dp，超过 520dp 上限。
        val renderedWidthPx = 1400f

        assertEquals(1040f, ShortVideoSubtitleSizing.effectiveWidthPx(renderedWidthPx, density), 0.01f)
        assertEquals(52f, ShortVideoSubtitleSizing.textSizePx(renderedWidthPx, density), 0.01f)
        assertEquals(915.2f, ShortVideoSubtitleSizing.captionBoxWidthPx(renderedWidthPx, density), 0.01f)
    }

    @Test
    fun `auto shrink floor keeps text at four percent of frame width`() {
        assertEquals(4f / 5f, ShortVideoSubtitleSizing.MIN_SHRINK_FACTOR, 0.0001f)
    }

    @Test
    fun `caption bottom inset is twenty five percent of rendered height`() {
        assertEquals(480f, ShortVideoSubtitleSizing.captionBottomInsetPx(1920f), 0.01f)
        assertEquals(0f, ShortVideoSubtitleSizing.captionBottomInsetPx(-1f), 0f)
    }

    @Test
    fun `invalid frame width returns zero metrics`() {
        assertEquals(0f, ShortVideoSubtitleSizing.effectiveWidthPx(0f, 2f), 0f)
        assertEquals(0f, ShortVideoSubtitleSizing.textSizePx(1080f, 0f), 0f)
    }
}
