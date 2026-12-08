package me.lingci.dy.player.ui.short_video

enum class ShortVideoOrientation {
    PORTRAIT,
    UNSPECIFIED,
}

/**
 * 短视频屏幕方向策略。
 *
 * 短视频页只有竖屏布局：
 * - 保持竖屏开关开启时锁 PORTRAIT；
 * - 关闭时交还 UNSPECIFIED，跟随系统旋转；
 * - 全屏播放期间不应用策略，避免把用户手动进入的横屏顶回竖屏。
 */
internal object ShortVideoOrientationPolicy {

    fun orientationFor(keepPortrait: Boolean): ShortVideoOrientation =
        if (keepPortrait) ShortVideoOrientation.PORTRAIT else ShortVideoOrientation.UNSPECIFIED

    /** VideoView 尚未构造时允许应用（onCreate 阶段）；构造后仅非全屏允许应用。 */
    fun shouldApply(isVideoViewInitialized: Boolean, isFullScreen: Boolean): Boolean =
        !isVideoViewInitialized || !isFullScreen
}
