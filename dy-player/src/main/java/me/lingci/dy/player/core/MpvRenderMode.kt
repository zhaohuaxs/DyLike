package me.lingci.dy.player.core

/**
 * MPV 渲染视图类型。两种视图都由 lib-player/player-mpv 提供、都保持容器尺寸并把画面比例交给 MPV，
 * 区别只在承载 Surface 的 View：
 * - SURFACE：SurfaceView，独立 Surface，无闪屏、性能更稳；无法参与 View 级裁切/缩放/透明度变换。
 * - TEXTURE：TextureView，支持圆角、缩放、转场等 View 变换；需要显式把 Surface 尺寸同步给 MPV。
 */
enum class MpvRenderMode(val value: String) {
    SURFACE("surface"),
    TEXTURE("texture");

    companion object {
        /** 未知/恢复出的非法值回退到 Surface（旧版本默认的专用 Render 路径）。 */
        fun fromValue(raw: String?): MpvRenderMode = entries.firstOrNull { it.value == raw } ?: SURFACE
    }
}
