package me.lingci.dy.player.ui.short_video

import kotlin.math.min

/**
 * 竖屏短视频字幕的字号与行盒换算。
 *
 * 取视频最终渲染矩形的宽度作为基准，按 520dp 封顶后：
 * 字号默认取有效宽度的 5%，自动压缩下限为 4%，行盒宽度取有效宽度的 88%，
 * 字幕底边距渲染画面底边 25%（避开竖屏短视频底部交互区）。
 * 1080px 竖屏铺满时有效宽 1080px、字号约 54px（约 20dp）；平板横屏居中显示时
 * 有效宽按竖屏画面本身的渲染宽计算，不会跟随平板整屏宽度放大。
 */
internal object ShortVideoSubtitleSizing {
    const val TEXT_WIDTH_FRACTION = 0.05f
    const val MIN_TEXT_WIDTH_FRACTION = 0.04f
    const val LINE_BOX_WIDTH_FRACTION = 0.88f
    const val BOTTOM_INSET_FRACTION = 0.25f
    const val MAX_EFFECTIVE_WIDTH_DP = 520f
    const val MAX_LINES = 2
    const val MIN_SHRINK_FACTOR = MIN_TEXT_WIDTH_FRACTION / TEXT_WIDTH_FRACTION
    // Paint.strokeWidth 以字形轮廓为中心向两侧展开，0.09×字号约等于每侧 4.5% 的可见描边。
    const val EDGE_STROKE_WIDTH_FRACTION = 0.09f

    // 非竖屏视频（横屏画面停靠底部、横屏全屏）沿用原有缩放，不在本次竖屏规则范围内改动。
    const val LEGACY_NORMAL_SCALE = 1.0f
    const val LEGACY_FULLSCREEN_SCALE = 1.2f
    const val LEGACY_MAX_LINES = 1
    const val LEGACY_MIN_SHRINK_FACTOR = 0.3f

    fun effectiveWidthPx(renderedVideoWidthPx: Float, density: Float): Float {
        if (renderedVideoWidthPx <= 0f || density <= 0f) return 0f
        return min(renderedVideoWidthPx, MAX_EFFECTIVE_WIDTH_DP * density)
    }

    fun textSizePx(renderedVideoWidthPx: Float, density: Float): Float =
        effectiveWidthPx(renderedVideoWidthPx, density) * TEXT_WIDTH_FRACTION

    fun captionBoxWidthPx(renderedVideoWidthPx: Float, density: Float): Float =
        effectiveWidthPx(renderedVideoWidthPx, density) * LINE_BOX_WIDTH_FRACTION

    fun edgeStrokeWidthPx(renderedVideoWidthPx: Float, density: Float): Float =
        textSizePx(renderedVideoWidthPx, density) * EDGE_STROKE_WIDTH_FRACTION

    /** 字幕底边距视频底边的留白，按视频渲染高度计。 */
    fun captionBottomInsetPx(renderedVideoHeightPx: Float): Float =
        renderedVideoHeightPx.coerceAtLeast(0f) * BOTTOM_INSET_FRACTION
}
