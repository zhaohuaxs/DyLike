package me.lingci.dy.player.ui.short_video

import android.content.Context
import android.content.res.Configuration
import android.graphics.Matrix
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import me.lingci.lib.base.util.Log
import me.lingci.lib.base.util.dp
import me.lingci.lib.player.capability.SubtitleLayoutCapability
import me.lingci.lib.player.capability.SubtitleLayoutSpec
import me.lingci.lib.player.view.SubtitleView
import me.lingci.lib.player.widget.component.SubtitleControlView
import me.lingci.lib.player.widget.videoview.CustomVideoView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 短视频字幕的字号与位置控制器。
 *
 * - 竖屏视频（按视频宽高判断，不看设备方向）：按最终渲染画面宽度设置字幕，字号取画面宽的 5%、
 *   有效宽按 520dp 封顶；行盒限制在视频矩形内（宽 88%、最多 2 行），自动压缩先换行后缩字，
 *   下限 4% 画面宽；字幕底边距画面底 25%，避开竖屏短视频底部交互区。Exo 侧将 SubtitleView
 *   默认 8% bottomPaddingFraction 置 0，使其与 MPV 后端共用同一底边。平板横屏居中显示 9:16
 *   视频时字号跟随竖屏画面本身，不随平板整屏放大，字幕也不会排进两侧黑边。
 * - 横屏/方形视频：保持原有策略——竖屏 UI 中停靠到底部控制栏；全屏、横屏 UI 或布局未就绪时
 *   恢复普通字幕布局，全屏仍使用 1.2× 字号。
 */
class SubtitleDockController(
    private val context: Context,
    private val videoViewProvider: () -> CustomVideoView,
    private val subtitleControlView: SubtitleControlView,
    private val currentPosition: () -> Int
) {

    private var verticalFrameLayoutApplied = false
    /** 是否由本控制器覆写了后端内部渲染字幕（MPV OSD）的几何。 */
    private var backendSubtitleLayoutApplied = false

    /** 根据当前渲染画面重新计算字幕字号与停靠区域。 */
    fun update() {
        val videoView = videoViewProvider()
        videoView.post {
            val subtitleWidth = subtitleControlView.width
            val subtitleHeight = subtitleControlView.height
            if (subtitleWidth <= 0 || subtitleHeight <= 0) {
                traceDecision(
                    reason = "host-not-ready",
                    subtitleWidth = subtitleWidth,
                    subtitleHeight = subtitleHeight
                )
                reset()
                return@post
            }

            val videoSize = videoViewProvider().videoSize
            val videoWidth = videoSize.getOrNull(0) ?: 0
            val videoHeight = videoSize.getOrNull(1) ?: 0
            if (videoWidth <= 0 || videoHeight <= 0) {
                traceDecision(
                    reason = "video-size-invalid",
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    subtitleWidth = subtitleWidth,
                    subtitleHeight = subtitleHeight
                )
                reset()
                return@post
            }

            val playerContainer = videoViewProvider().getChildAt(0) as? ViewGroup ?: run {
                traceDecision(
                    reason = "player-container-missing",
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    subtitleWidth = subtitleWidth,
                    subtitleHeight = subtitleHeight
                )
                reset()
                return@post
            }
            val renderView = videoViewProvider().getRenderTransformView() ?: playerContainer.getChildAt(0) ?: run {
                traceDecision(
                    reason = "render-view-missing",
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    subtitleWidth = subtitleWidth,
                    subtitleHeight = subtitleHeight,
                    containerWidth = playerContainer.width,
                    containerHeight = playerContainer.height
                )
                reset()
                return@post
            }
            if (renderView.width <= 0 || renderView.height <= 0) {
                traceDecision(
                    reason = "render-not-ready",
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    subtitleWidth = subtitleWidth,
                    subtitleHeight = subtitleHeight,
                    containerWidth = playerContainer.width,
                    containerHeight = playerContainer.height,
                    renderWidth = renderView.width,
                    renderHeight = renderView.height
                )
                reset()
                return@post
            }

            val containerWidth = playerContainer.width
            val containerHeight = playerContainer.height
            if (containerHeight <= 0) {
                traceDecision(
                    reason = "container-not-ready",
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    subtitleWidth = subtitleWidth,
                    subtitleHeight = subtitleHeight,
                    containerWidth = containerWidth,
                    containerHeight = containerHeight,
                    renderWidth = renderView.width,
                    renderHeight = renderView.height
                )
                reset()
                return@post
            }

            val renderedFrame = calculateRenderedVideoFrame(renderView, playerContainer, videoWidth, videoHeight)
            val isVerticalVideo = renderedFrame?.isVertical ?: (videoWidth < videoHeight)
            val isFullScreen = videoViewProvider().isFullScreen
            val isLandscapeUi = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

            if (!isVerticalVideo) {
                applyLegacyTextStyle(isFullScreen)
                if (isFullScreen || isLandscapeUi) {
                    traceDecision(
                        reason = if (isFullScreen) "fullscreen" else "landscape-ui",
                        videoWidth = videoWidth,
                        videoHeight = videoHeight,
                        subtitleWidth = subtitleWidth,
                        subtitleHeight = subtitleHeight,
                        containerWidth = containerWidth,
                        containerHeight = containerHeight,
                        renderWidth = renderView.width,
                        renderHeight = renderView.height
                    )
                    reset()
                    return@post
                }
            }
            if (renderedFrame == null) {
                traceDecision(
                    reason = "render-bounds-empty",
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    subtitleWidth = subtitleWidth,
                    subtitleHeight = subtitleHeight,
                    containerWidth = containerWidth,
                    containerHeight = containerHeight,
                    renderWidth = renderView.width,
                    renderHeight = renderView.height
                )
                reset()
                return@post
            }
            val renderBounds = renderedFrame.visibleBounds

            if (isVerticalVideo) {
                applyVerticalVideoLayout(
                    renderBounds = renderBounds,
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    subtitleWidth = subtitleWidth,
                    subtitleHeight = subtitleHeight,
                    containerWidth = containerWidth,
                    containerHeight = containerHeight,
                    renderWidth = renderView.width,
                    renderHeight = renderView.height
                )
                return@post
            }

            // 横屏/方形视频在竖屏 UI 内：字幕停靠到底部控制栏。
            val dockingTop = renderBounds.bottom.coerceIn(0f, containerHeight.toFloat()).toInt()
            val bottomBarHeight = (containerHeight - dockingTop).coerceAtLeast(0)
            val minDockHeight = if (videoWidth == videoHeight) 28f.dp.toInt() else 56f.dp.toInt()
            if (bottomBarHeight < minDockHeight) {
                traceDecision(
                    reason = "bottom-bar-too-small",
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    subtitleWidth = subtitleWidth,
                    subtitleHeight = subtitleHeight,
                    containerWidth = containerWidth,
                    containerHeight = containerHeight,
                    renderWidth = renderView.width,
                    renderHeight = renderView.height,
                    renderBounds = renderBounds,
                    dockingTop = dockingTop,
                    bottomBarHeight = bottomBarHeight,
                    minDockHeight = minDockHeight
                )
                reset()
                return@post
            }

            val boundsTop = dockingTop.coerceIn(0, subtitleHeight)
            val boundsBottom = subtitleHeight
            if (boundsBottom <= boundsTop) {
                traceDecision(
                    reason = "layout-bounds-invalid",
                    videoWidth = videoWidth,
                    videoHeight = videoHeight,
                    subtitleWidth = subtitleWidth,
                    subtitleHeight = subtitleHeight,
                    containerWidth = containerWidth,
                    containerHeight = containerHeight,
                    renderWidth = renderView.width,
                    renderHeight = renderView.height,
                    renderBounds = renderBounds,
                    dockingTop = dockingTop,
                    bottomBarHeight = bottomBarHeight,
                    minDockHeight = minDockHeight,
                    layoutBounds = intArrayOf(0, boundsTop, subtitleWidth, boundsBottom)
                )
                reset()
                return@post
            }
            subtitleControlView.setSubtitleDockMode(SubtitleView.DOCK_MODE_BOTTOM_BAR)
            subtitleControlView.setSubtitleLayoutBounds(0, boundsTop, subtitleWidth, boundsBottom)
            verticalFrameLayoutApplied = false
            traceDecision(
                reason = "apply-bottom-bar",
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                subtitleWidth = subtitleWidth,
                subtitleHeight = subtitleHeight,
                containerWidth = containerWidth,
                containerHeight = containerHeight,
                renderWidth = renderView.width,
                renderHeight = renderView.height,
                renderBounds = renderBounds,
                dockingTop = dockingTop,
                bottomBarHeight = bottomBarHeight,
                minDockHeight = minDockHeight,
                layoutBounds = intArrayOf(0, boundsTop, subtitleWidth, boundsBottom),
                dockMode = SubtitleView.DOCK_MODE_BOTTOM_BAR
            )
        }
    }

    /** 竖屏视频：字号、描边、行盒全部由渲染画面矩形换算，不跟随设备方向或整屏宽度。 */
    private fun applyVerticalVideoLayout(
        renderBounds: RectF,
        videoWidth: Int,
        videoHeight: Int,
        subtitleWidth: Int,
        subtitleHeight: Int,
        containerWidth: Int,
        containerHeight: Int,
        renderWidth: Int,
        renderHeight: Int
    ) {
        val density = context.resources.displayMetrics.density
        val renderedWidthPx = renderBounds.width()
        val effectiveWidthPx = ShortVideoSubtitleSizing.effectiveWidthPx(renderedWidthPx, density)
        if (effectiveWidthPx <= 0f) {
            traceDecision(
                reason = "vertical-frame-invalid",
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                subtitleWidth = subtitleWidth,
                subtitleHeight = subtitleHeight,
                containerWidth = containerWidth,
                containerHeight = containerHeight,
                renderWidth = renderWidth,
                renderHeight = renderHeight,
                renderBounds = renderBounds
            )
            reset()
            return
        }

        val textSizePx = ShortVideoSubtitleSizing.textSizePx(renderedWidthPx, density)
        val edgeWidthPx = ShortVideoSubtitleSizing.edgeStrokeWidthPx(renderedWidthPx, density)
        val captionBoxWidthPx = ShortVideoSubtitleSizing.captionBoxWidthPx(renderedWidthPx, density)
        val halfBoxWidth = captionBoxWidthPx / 2f
        val boxLeft = (renderBounds.centerX() - halfBoxWidth)
            .coerceAtLeast(renderBounds.left)
            .roundToInt()
        val boxRight = (renderBounds.centerX() + halfBoxWidth)
            .coerceAtMost(renderBounds.right)
            .roundToInt()
        val boxTop = renderBounds.top.roundToInt()
        val bottomInsetPx = ShortVideoSubtitleSizing.captionBottomInsetPx(renderBounds.height())
        val boxBottom = (renderBounds.bottom - bottomInsetPx).roundToInt()
        if (boxRight <= boxLeft || boxBottom <= boxTop) {
            traceDecision(
                reason = "vertical-layout-bounds-invalid",
                videoWidth = videoWidth,
                videoHeight = videoHeight,
                subtitleWidth = subtitleWidth,
                subtitleHeight = subtitleHeight,
                containerWidth = containerWidth,
                containerHeight = containerHeight,
                renderWidth = renderWidth,
                renderHeight = renderHeight,
                renderBounds = renderBounds,
                layoutBounds = intArrayOf(boxLeft, boxTop, boxRight, boxBottom)
            )
            reset()
            return
        }

        subtitleControlView.setSubtitleDockMode(SubtitleView.DOCK_MODE_NORMAL)
        // 底边已按渲染画面扣除 25%，清零 SubtitleView 默认 8% padding，避免 Exo 与 MPV 位置不一致。
        subtitleControlView.setSubtitleBottomPaddingFraction(0f)
        subtitleControlView.setSubtitleAutoShrinkPolicy(
            maxLines = ShortVideoSubtitleSizing.MAX_LINES,
            minShrinkFactor = ShortVideoSubtitleSizing.MIN_SHRINK_FACTOR
        )
        subtitleControlView.setSubtitleScale(1.0f)
        subtitleControlView.setSubtitleAbsoluteTextSizePx(textSizePx)
        subtitleControlView.setSubtitleEdgeWidthPx(edgeWidthPx)
        subtitleControlView.setSubtitleLayoutBounds(boxLeft, boxTop, boxRight, boxBottom)
        verticalFrameLayoutApplied = true
        applyBackendSubtitleLayout(
            hostWidth = subtitleWidth,
            hostHeight = subtitleHeight,
            textSizePx = textSizePx,
            captionBoxWidthPx = captionBoxWidthPx,
            captionBottomPx = boxBottom.toFloat()
        )

        traceDecision(
            reason = "vertical-video-frame",
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            subtitleWidth = subtitleWidth,
            subtitleHeight = subtitleHeight,
            containerWidth = containerWidth,
            containerHeight = containerHeight,
            renderWidth = renderWidth,
            renderHeight = renderHeight,
            renderBounds = renderBounds,
            layoutBounds = intArrayOf(boxLeft, boxTop, boxRight, boxBottom),
            dockMode = SubtitleView.DOCK_MODE_NORMAL,
            textSizePx = textSizePx,
            edgeWidthPx = edgeWidthPx,
            captionBoxWidthPx = captionBoxWidthPx
        )
    }

    /** 横屏/方形视频恢复原有字号策略；从竖屏规则切回时同时还原默认字号、描边与压缩策略。 */
    private fun applyLegacyTextStyle(isFullScreen: Boolean) {
        clearBackendSubtitleLayout()
        subtitleControlView.resetSubtitleBottomPaddingFraction()
        subtitleControlView.setSubtitleScale(
            if (isFullScreen) {
                ShortVideoSubtitleSizing.LEGACY_FULLSCREEN_SCALE
            } else {
                ShortVideoSubtitleSizing.LEGACY_NORMAL_SCALE
            }
        )
        restoreVerticalTextStyle()
    }

    /** 退出竖屏规则时恢复用户默认字号、默认描边和旧版单行/0.3 压缩策略。 */
    private fun restoreVerticalTextStyle() {
        if (!verticalFrameLayoutApplied) return
        verticalFrameLayoutApplied = false
        subtitleControlView.setSubtitleAutoShrinkPolicy(
            maxLines = ShortVideoSubtitleSizing.LEGACY_MAX_LINES,
            minShrinkFactor = ShortVideoSubtitleSizing.LEGACY_MIN_SHRINK_FACTOR
        )
        subtitleControlView.setSubtitleUserDefaultTextSize()
        subtitleControlView.setSubtitleDefaultEdgeWidth()
    }

    /** 恢复默认字幕布局与样式，清除底部停靠区域；瞬态失效后不会残留竖屏字号/描边/压缩策略。 */
    fun reset() {
        restoreVerticalTextStyle()
        clearBackendSubtitleLayout()
        subtitleControlView.resetSubtitleBottomPaddingFraction()
        subtitleControlView.setSubtitleDockMode(SubtitleView.DOCK_MODE_NORMAL)
        subtitleControlView.clearSubtitleLayoutBounds()
    }

    /** MPV 等后端自行绘制字幕时，把同一套几何参数交给后端（Exo 不实现该能力）。 */
    private fun applyBackendSubtitleLayout(
        hostWidth: Int,
        hostHeight: Int,
        textSizePx: Float,
        captionBoxWidthPx: Float,
        captionBottomPx: Float
    ) {
        val capability = videoViewProvider().getPlayerCapability(SubtitleLayoutCapability::class.java)
        if (capability == null) {
            return
        }
        val spec = SubtitleLayoutSpec(
            hostWidthPx = hostWidth,
            hostHeightPx = hostHeight,
            fontSizePx = textSizePx,
            captionBoxWidthPx = captionBoxWidthPx,
            captionBottomPx = captionBottomPx,
            minFontSizePx = textSizePx * ShortVideoSubtitleSizing.MIN_SHRINK_FACTOR,
            maxLines = ShortVideoSubtitleSizing.MAX_LINES
        )
        capability.applySubtitleLayout(spec)
        backendSubtitleLayoutApplied = true
        Log.d(
            "SubtitleDockTrace",
            "event=backend_subtitle_layout",
            "backend=${capability.javaClass.simpleName}",
            "host=${hostWidth}x$hostHeight",
            "fontSizePx=$textSizePx",
            "captionBoxWidthPx=$captionBoxWidthPx",
            "captionBottomPx=$captionBottomPx"
        )
    }

    private fun clearBackendSubtitleLayout() {
        if (!backendSubtitleLayoutApplied) {
            return
        }
        backendSubtitleLayoutApplied = false
        val capability = videoViewProvider().getPlayerCapability(SubtitleLayoutCapability::class.java)
        capability?.clearSubtitleLayout()
        Log.d(
            "SubtitleDockTrace",
            "event=backend_subtitle_layout_clear",
            "capability=${capability?.javaClass?.simpleName}"
        )
    }

    private data class RenderedVideoFrame(
        val visibleBounds: RectF,
        val isVertical: Boolean
    )

    /**
     * 计算视频画面在播放器容器内的可见矩形，兼容两种渲染视图：
     * - 按视频比例测量的视图（Exo 等）：视图自身就是画面矩形，矩阵包含缩放/平移；
     * - 保持容器尺寸的视图（MPV 等）：先按默认 fit-center 算出画面矩形，再应用视图矩阵。
     */
    private fun calculateRenderedVideoFrame(
        renderView: View,
        parent: View,
        videoWidth: Int,
        videoHeight: Int
    ): RenderedVideoFrame? {
        val viewWidth = renderView.width.toFloat()
        val viewHeight = renderView.height.toFloat()
        if (viewWidth <= 0f || viewHeight <= 0f || videoWidth <= 0 || videoHeight <= 0) {
            return null
        }
        val viewAspect = viewWidth / viewHeight
        val videoAspect = videoWidth.toFloat() / videoHeight.toFloat()
        // 倒数比例只用于视频被旋转 90/270° 的渲染视图（render view 测量尺寸是旋转前的）；
        // 不能无条件接受倒数匹配，否则容器尺寸的视图（竖屏容器 + 横屏视频）会被误判为整帧铺满。
        val rotation = ((renderView.rotation % 360f) + 360f) % 360f
        val quarterTurn = abs(rotation - 90f) < 1f || abs(rotation - 270f) < 1f
        val aspectFitted = isAspectClose(viewAspect, videoAspect) ||
            (quarterTurn && isAspectClose(viewAspect, 1f / videoAspect))
        val frameRect = if (aspectFitted) {
            RectF(0f, 0f, viewWidth, viewHeight)
        } else {
            fitCenterRect(viewWidth, viewHeight, videoAspect)
        }
        val matrix = Matrix(renderView.matrix)
        matrix.mapRect(frameRect)
        frameRect.offset(renderView.left.toFloat(), renderView.top.toFloat())
        val isVertical = frameRect.height() > frameRect.width()
        val visibleRect = RectF(frameRect)
        visibleRect.intersect(0f, 0f, parent.width.toFloat(), parent.height.toFloat())
        if (visibleRect.isEmpty) {
            return null
        }
        return RenderedVideoFrame(visibleBounds = visibleRect, isVertical = isVertical)
    }

    private fun fitCenterRect(viewWidth: Float, viewHeight: Float, videoAspect: Float): RectF {
        val viewAspect = viewWidth / viewHeight
        return if (viewAspect > videoAspect) {
            val fittedWidth = viewHeight * videoAspect
            val left = (viewWidth - fittedWidth) / 2f
            RectF(left, 0f, left + fittedWidth, viewHeight)
        } else {
            val fittedHeight = viewWidth / videoAspect
            val top = (viewHeight - fittedHeight) / 2f
            RectF(0f, top, viewWidth, top + fittedHeight)
        }
    }

    private fun isAspectClose(first: Float, second: Float): Boolean {
        if (first <= 0f || second <= 0f) return false
        return abs(first - second) <= max(first, second) * 0.03f
    }

    /** 输出每次判断的关键参数，便于排查不同比例视频的字幕布局问题。 */
    private fun traceDecision(
        reason: String,
        videoWidth: Int = 0,
        videoHeight: Int = 0,
        subtitleWidth: Int = 0,
        subtitleHeight: Int = 0,
        containerWidth: Int = 0,
        containerHeight: Int = 0,
        renderWidth: Int = 0,
        renderHeight: Int = 0,
        renderBounds: RectF? = null,
        dockingTop: Int = -1,
        bottomBarHeight: Int = -1,
        minDockHeight: Int = -1,
        layoutBounds: IntArray? = null,
        dockMode: Int = subtitleControlView.getDockMode(),
        textSizePx: Float = -1f,
        edgeWidthPx: Float = -1f,
        captionBoxWidthPx: Float = -1f
    ) {
        Log.d(
            SUBTITLE_DOCK_TRACE_TAG,
            "event=subtitle_dock_update",
            "reason=$reason",
            "curPos=${currentPosition()}",
            "playerState=${if (videoViewProvider().isFullScreen) "fullscreen" else "normal"}",
            "orientation=${if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait"}",
            "video=${videoWidth}x${videoHeight}",
            "subtitleHost=${subtitleWidth}x${subtitleHeight}",
            "container=${containerWidth}x${containerHeight}",
            "render=${renderWidth}x${renderHeight}",
            "renderBounds=${formatRectF(renderBounds)}",
            "dockTop=$dockingTop",
            "bottomBar=$bottomBarHeight",
            "minDock=$minDockHeight",
            "layout=${formatBounds(layoutBounds)}",
            "dockMode=${formatDockMode(dockMode)}",
            "textSizePx=${formatOptionalFloat(textSizePx)}",
            "edgeWidthPx=${formatOptionalFloat(edgeWidthPx)}",
            "captionBoxWidthPx=${formatOptionalFloat(captionBoxWidthPx)}"
        )
    }

    private fun formatOptionalFloat(value: Float): String {
        return if (value > 0f) {
            String.format(java.util.Locale.US, "%.2f", value)
        } else {
            "-"
        }
    }

    private fun formatRectF(rect: RectF?): String {
        if (rect == null) return "null"
        return "[${rect.left.toInt()},${rect.top.toInt()},${rect.right.toInt()},${rect.bottom.toInt()}]"
    }

    private fun formatBounds(bounds: IntArray?): String {
        if (bounds == null || bounds.size < 4) return "null"
        return "[${bounds[0]},${bounds[1]},${bounds[2]},${bounds[3]}]"
    }

    private fun formatDockMode(mode: Int): String {
        return if (mode == SubtitleView.DOCK_MODE_BOTTOM_BAR) "bottom_bar" else "normal"
    }

    private companion object {
        const val SUBTITLE_DOCK_TRACE_TAG = "SubtitleDockTrace"
    }
}
