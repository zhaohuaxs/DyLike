package me.lingci.dy.player.ui.compose.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import me.lingci.dy.player.ui.compose.theme.LocalDyLikeColors
import kotlin.math.roundToInt

/** 触区宽度：比看得见的滑块宽得多，手指不用瞄准。 */
private val TOUCH_WIDTH = 28.dp

/** 轨道与滑块的可见宽度。 */
private val THUMB_WIDTH = 5.dp

private val THUMB_HEIGHT = 40.dp

private val BUBBLE_HEIGHT = 30.dp

/** 条数太少时不占这条边：短列表一屏就看完，滑块反而挡内容。 */
private const val MIN_ITEMS = 30

/**
 * 列表右侧的快速滑动条。
 *
 * [progress] 是「当前首项 / 全量总数」的 0..1 进度，只在滑块内部读取，列表滚动时不会带动外层重组。
 * 拖动中每帧回调 [onScrub]（只能滚到已加载的范围），松手回调 [onScrubEnd]（由调用方决定补页并定位）。
 */
@Composable
fun FastScrollbar(
    progress: () -> Float,
    totalCount: Int,
    onScrub: (Int) -> Unit,
    onScrubEnd: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (totalCount < MIN_ITEMS) return
    FastScrollbarImpl(progress, totalCount, onScrub, onScrubEnd, modifier)
}

@Composable
private fun FastScrollbarImpl(
    progress: () -> Float,
    totalCount: Int,
    onScrub: (Int) -> Unit,
    onScrubEnd: (Int) -> Unit,
    modifier: Modifier
) {
    val c = LocalDyLikeColors.current
    val density = LocalDensity.current
    var dragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    var trackHeight by remember { mutableIntStateOf(0) }
    val count by rememberUpdatedState(totalCount)
    val scrub by rememberUpdatedState(onScrub)
    val scrubEnd by rememberUpdatedState(onScrubEnd)
    val shown = if (dragging) dragProgress else progress().coerceIn(0f, 1f)

    Box(
        modifier
            .width(TOUCH_WIDTH)
            .fillMaxHeight()
            .onSizeChanged { trackHeight = it.height }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var current = (down.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                    dragging = true
                    dragProgress = current
                    scrub(indexOf(current, count))
                    down.consume()
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            current = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            dragProgress = current
                            scrub(indexOf(current, count))
                            change.consume()
                        }
                        scrubEnd(indexOf(current, count))
                    } finally {
                        dragging = false
                    }
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val thumbW = THUMB_WIDTH.toPx()
            val thumbH = THUMB_HEIGHT.toPx()
            val top = (size.height - thumbH).coerceAtLeast(0f) * shown
            if (dragging) {
                drawRoundRect(
                    color = c.track,
                    topLeft = Offset(size.width - thumbW, 0f),
                    size = Size(thumbW, size.height),
                    cornerRadius = CornerRadius(thumbW / 2f)
                )
            }
            drawRoundRect(
                color = c.textPrimary.copy(alpha = if (dragging) 1f else 0.35f),
                topLeft = Offset(size.width - thumbW, top),
                size = Size(thumbW, thumbH),
                cornerRadius = CornerRadius(thumbW / 2f)
            )
        }
        if (dragging) {
            val thumbH = with(density) { THUMB_HEIGHT.toPx() }
            val bubbleH = with(density) { BUBBLE_HEIGHT.toPx() }
            val y = ((trackHeight - thumbH).coerceAtLeast(0f) * shown + thumbH / 2f - bubbleH / 2f)
                .roundToInt()
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, y) }
                    .padding(end = TOUCH_WIDTH + 4.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(c.surfaceRaised)
                    .padding(horizontal = 12.dp)
            ) {
                Text(
                    text = "${indexOf(shown, count) + 1} / $count",
                    style = MaterialTheme.typography.labelLarge,
                    color = c.textPrimary,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }
    }
}

/** 进度换成全量下标：与 [totalCount] 对齐，而不是与「已加载条数」对齐。 */
private fun indexOf(progress: Float, total: Int): Int =
    (progress * (total - 1)).roundToInt().coerceIn(0, total - 1)
