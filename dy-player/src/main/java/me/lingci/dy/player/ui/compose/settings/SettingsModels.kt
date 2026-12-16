package me.lingci.dy.player.ui.compose.settings

import androidx.compose.runtime.Immutable
import me.lingci.dy.player.core.DyPlayerCore
import me.lingci.dy.player.core.MpvRenderMode

/**
 * 播放偏好（不含媒体库与显示，后者见 [LibrarySettingsState]）。
 *
 * 字段名直接对齐 [me.lingci.dy.player.util.SpUtil] 的属性，默认值必须与 SP 声明一致，
 * 否则首帧会短暂显示错误状态。
 */
@Immutable
data class PlaybackSettingsState(
    val longVideoMode: Boolean = true,
    val autoNext: Boolean = true,
    val loopList: Boolean = true,
    val longVideoPip: Boolean = true,
    val longVideoBackgroundPlay: Boolean = false,
    val longVideoShowScreenshot: Boolean = true,
    val longVideoShowMediaInfo: Boolean = true,
    val longVideoShowDanmakuTools: Boolean = true,
    val longVideoShowTimeSync: Boolean = true,
    val longVideoShowSmoothCurve: Boolean = true,
    val longVideoShowStatusInfo: Boolean = true,
    val longVideoShowManualPip: Boolean = true,
    val audioFadeEnabled: Boolean = false,
    val audioFadeInDuration: Int = 1000,
    val audioFadeOutDuration: Int = 1000,
    val shortRandom: Boolean = true,
    /** 切换短视频时是否恢复上次播放进度（关闭后从头播放） */
    val shortAutoLoadProgress: Boolean = true,
    /** 长视频是否默认进入竖屏播放 */
    val longVideoPortrait: Boolean = false,
    /** 短视频页是否锁定竖屏（默认开启，关闭后跟随系统自动旋转） */
    val shortKeepPortrait: Boolean = true,
    /** 短视频标题策略，取值见 [me.lingci.dy.player.core.ShortTitleStrategy]；0 = 原始显示 */
    val shortTitleStrategy: Int = 0,
    /** 标题换行分隔符，单字符；非法时格式化器回退为 "-" */
    val shortTitleDelimiter: String = "-",
    /** 首行提取正则，仅「正则首行」策略生效；留空回退为首行提取 */
    val shortTitleRegex: String = "",
    /** 标题最大行数，0 = 不限 */
    val shortTitleMaxLines: Int = 0,
    /** 首行开头文本，按字面拼到首行行首；纯空白表示不启用 */
    val shortTitlePrefix: String = "",
    /** 第二行开头文本，仅当标题拆出第二行时生效 */
    val shortTitlePrefixLine2: String = ""
)

/** 媒体库与显示偏好：媒体库详情页、封面比例；与 [PlaybackSettingsState] 共用同一个 SP 写入入口 */
@Immutable
data class LibrarySettingsState(
    val videoDetailMode: Boolean = false,
    val coverRatio: String = "3:4",
    /** 封面选取是否显示隐藏目录与隐藏图片 */
    val coverShowHidden: Boolean = false
)

/** Exo 网络路线：系统默认数据源 vs OkHttp（旧 useOkhttp 布尔开关的语义化表达） */
enum class ExoNetworkRoute { System, OkHttp }

/** MPV 视频输出（vo）：gpu 为旧管线，gpu-next 为新管线 */
enum class MpvVideoOutput(val value: String) {
    Gpu("gpu"),
    GpuNext("gpu-next");

    companion object {
        fun fromValue(raw: String?): MpvVideoOutput = entries.firstOrNull { it.value == raw } ?: Gpu
    }
}

/** MPV 硬解方式，对应 hwdec 选项；Auto 保留 MPV 的「先硬解失败回退软解」语义 */
enum class MpvHwdec(val value: String) {
    Auto("auto"),
    MediaCodec("mediacodec"),
    MediaCodecCopy("mediacodec-copy"),
    Off("no");

    companion object {
        fun fromValue(raw: String?): MpvHwdec = entries.firstOrNull { it.value == raw } ?: Auto
    }
}

/**
 * 内核偏好。内核是「枚举」不是「开关」：Exo / MPV 各自带一组专属选项，
 * 页面用按钮组切换后只显示当前内核那一组（见 KernelSettingsScreen）。
 */
@Immutable
data class KernelSettingsState(
    val longVideoCore: DyPlayerCore = DyPlayerCore.EXO,
    val shortVideoCore: DyPlayerCore = DyPlayerCore.EXO,
    /** Exo 专属 */
    val exoNetwork: ExoNetworkRoute = ExoNetworkRoute.System,
    val exoRenderSurface: Boolean = false,
    val exoSharpen: Boolean = false,
    val exoSharpenStrength: Float = 1f,
    /** MPV 专属 */
    val mpvOutput: MpvVideoOutput = MpvVideoOutput.Gpu,
    val mpvHwdec: MpvHwdec = MpvHwdec.Auto,
    val mpvSequentialRead: Boolean = true,
    val mpvRenderMode: MpvRenderMode = MpvRenderMode.SURFACE,
    /**
     * 短视频画面尺寸（旧 sortRender）：开启后竖屏视频居中裁切填满屏幕，
     * 关闭则保持默认自适应显示；仅 Exo 生效。
     */
    val shortCropRender: Boolean = false,
    /**
     * 跳过 TLS 证书校验（自签 / 证书链异常的站点）。
     *
     * 两个内核共用：MPV 走 `tls-verify=no`；Exo 只有 OkHttp 数据源能关校验，
     * 走 System（DefaultHttpDataSource）时不生效。落盘 key 沿用 `labMpvSkipTlsVerify`。
     */
    val skipTlsVerify: Boolean = false
)

@Immutable
data class DanmakuSettingsState(
    /** 弹幕 XML 容错读取；关闭后使用严格解析（旧页面 dmXmlLenient） */
    val xmlLenient: Boolean = true,
    val gradient: Boolean = false,
    val gradientRatio: Int = 40,
    val keepTextColor: Boolean = false,
    val strokeMultipleMode: Boolean = false,
    val strokeMultiple: Float = 1.2f,
    val mergeMode: Boolean = false,
    /** 相同弹幕达到多少条才折叠成 xN（旧 DmMergeOptionDialog 的下限 2、上限 20） */
    val mergeShow: Int = 9,
    /** 达到多少条时把 xN 弹幕转到顶部固定（旧弹窗下限 5、上限 50） */
    val mergeTop: Int = 9,
    val showTime: Boolean = false,
    val showFps: Boolean = false,
    val fontMode: Boolean = false,
    val fontName: String = "",
    /** 已导入字体的绝对路径，空串表示用系统默认字 */
    val fontPath: String = "",
    val filterMode: Boolean = false,
    /** 过滤关键词，落盘时用 ",," 连接（与旧 DmFilterDialog 一致，弹幕链路无需改动） */
    val filterKeywords: List<String> = emptyList()
)

@Immutable
data class LabSettingsState(
    val autoPlayOnLaunch: Boolean = false,
    /** 短视频首帧高斯模糊背景：开启后视频不满屏时用首帧模糊画面填充留黑区域 */
    val shortVideoBlurBackground: Boolean = false,
    /** SMB 源是否通过本地桥接交给 MPV 播放；关闭后 SMB 退回 Exo */
    val mpvSmbPlayback: Boolean = true,
    val debugMode: Boolean = false,
    /** 旧数据迁移入口只在未迁移时出现，由 ViewModel 异步查询 */
    val migrationPending: Boolean = false
)

@Immutable
data class SettingsState(
    val player: PlaybackSettingsState = PlaybackSettingsState(),
    val library: LibrarySettingsState = LibrarySettingsState(),
    val kernel: KernelSettingsState = KernelSettingsState(),
    val danmaku: DanmakuSettingsState = DanmakuSettingsState(),
    val lab: LabSettingsState = LabSettingsState()
)
