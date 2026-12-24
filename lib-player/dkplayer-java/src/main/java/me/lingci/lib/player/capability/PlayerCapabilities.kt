package me.lingci.lib.player.capability

/**
 * Describes optional backend features without requiring every player implementation to expose
 * backend-specific classes. UI code should branch on these flags instead of checking Exo/IJK/MPV.
 */
data class PlayerCapabilities(
    val canListTracks: Boolean = false,
    val canSelectVideoTrack: Boolean = false,
    val canSelectAudioTrack: Boolean = false,
    val canSelectSubtitleTrack: Boolean = false,
    val canDisableAudio: Boolean = false,
    val canDisableSubtitle: Boolean = false,
    val canAddExternalAudio: Boolean = false,
    val canAddExternalSubtitle: Boolean = false,
    val canProvideSubtitleCues: Boolean = false,
    val canRenderSubtitleInternally: Boolean = false,
    val canProvideChapters: Boolean = false,
    val canProvideMediaInfo: Boolean = false,
    val maxPlaybackSpeed: Float = 4f,
    val maxLongPressSpeed: Float = 4f,
    val requiresSurfaceRenderView: Boolean = false,
    val supportsScreenshot: Boolean = true,
)

/**
 * Implemented by player backends that can report their optional feature set at runtime.
 * Kept separate from AbstractPlayer to avoid breaking binary compatibility with dkplayer backends.
 */
interface PlayerCapabilityProvider {
    fun getPlayerCapabilities(): PlayerCapabilities
}

/**
 * 字幕几何参数（单位：播放器宿主视图像素，坐标为宿主左上角原点）。
 *
 * 用于后端自行绘制字幕（例如 MPV 内置 OSD/libass）的场景：
 * - [fontSizePx]：目标字号（像素）；
 * - [captionBoxWidthPx]：行盒最大宽度（像素），超出自动换行；
 * - [captionBottomPx]：字幕块底边在宿主坐标系中的 y（像素）；
 * - [hostWidthPx]、[hostHeightPx]：宿主/渲染表面尺寸，用于按后端缩放规则换算。
 */
data class SubtitleLayoutSpec(
    val hostWidthPx: Int,
    val hostHeightPx: Int,
    val fontSizePx: Float,
    val captionBoxWidthPx: Float,
    val captionBottomPx: Float,
    /** 自动压缩下限字号（像素）；与 [fontSizePx] 相等表示不启用自动压缩。 */
    val minFontSizePx: Float = fontSizePx,
    /** 自动压缩时允许的最大行数；<=0 或 1 行时不压缩（由后端自行处理换行）。 */
    val maxLines: Int = 1,
)

/**
 * 后端内部渲染字幕时的几何覆写能力。
 * Exo 等通过 SubtitleView 渲染 cue 的后端不实现此接口；
 * 未实现时由调用方直接配置 SubtitleView。
 */
interface SubtitleLayoutCapability {
    /**
     * 应用字幕字号/宽度/底边位置；调用方重复调用应覆盖上一次值。
     * 宿主坐标系假定视频画面与宿主水平居中。
     */
    fun applySubtitleLayout(layout: SubtitleLayoutSpec)

    /** 恢复后端默认字幕样式与位置（离开竖屏短视频规则时调用）。 */
    fun clearSubtitleLayout()
}
