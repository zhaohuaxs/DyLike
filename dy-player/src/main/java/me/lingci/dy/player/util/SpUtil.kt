package me.lingci.dy.player.util

import android.content.Context
import android.content.SharedPreferences
import android.preference.PreferenceManager
import me.lingci.dy.player.core.DyPlayerCore
import me.lingci.dy.player.core.MpvRenderMode
import me.lingci.dy.player.core.ShortTitleStrategy
import me.lingci.lib.base.util.SpBase

/**
 * SharedPreferences
 */
open class SpUtil(context: Context) : SpBase(context) {

    private val preferences = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    /**
     * New persisted player core id. Reading performs the one-time migration from videoPlayerExo;
     * runtime code should use this or dyPlayerCore and should not read the legacy boolean directly.
     */
    var videoPlayerCore: Int
        get() {
            if (!preferences.contains(KEY_VIDEO_PLAYER_CORE)) {
                // One-time migration from the old boolean: true stays Exo, false becomes MPV because
                // dy-player no longer ships IJK.
                val migratedCore = if (preferences.contains(KEY_VIDEO_PLAYER_EXO)) {
                    DyPlayerCore.fromLegacyExo(preferences.getBoolean(KEY_VIDEO_PLAYER_EXO, true))
                } else {
                    DyPlayerCore.EXO
                }
                preferences.edit().putInt(KEY_VIDEO_PLAYER_CORE, migratedCore.value).apply()
            }
            return DyPlayerCore.fromValue(
                preferences.getInt(KEY_VIDEO_PLAYER_CORE, DyPlayerCore.EXO.value)
            ).value
        }
        set(value) {
            // Normalize unknown persisted/restored values back to a supported enum.
            preferences.edit()
                .putInt(KEY_VIDEO_PLAYER_CORE, DyPlayerCore.fromValue(value).value)
                .apply()
        }

    var dyPlayerCore: DyPlayerCore
        get() = DyPlayerCore.fromValue(videoPlayerCore)
        set(value) {
            videoPlayerCore = value.value
        }

    /**
     * 备份用：整份 SharedPreferences 快照。
     *
     * 返回的是原始存储值（Boolean/Int/Long/Float/String/Set），不经过任何 getter，
     * 因此不会触发 [videoPlayerCore] 这类「读取时顺带迁移」的副作用。
     * 新增偏好字段自动纳入备份，不需要再到备份代码里补一行。
     */
    val allPreferences: Map<String, Any?>
        get() = preferences.all

    /**
     * 备份还原用：一次 editor 提交写入整批键。
     *
     * 逐键 `edit{}.apply()` 会在写入过程中让其它线程读到“还原了一半”的配置，
     * 这里收成一个 editor，内存里的值一次生效。
     */
    fun editAll(block: (SharedPreferences.Editor) -> Unit) {
        val editor = preferences.edit()
        block(editor)
        editor.apply()
    }

    /**
     * 通用字符串偏好读写。
     *
     * 给「按作用域分键」的配置用（各列表页的排序偏好 `sort.<scope>`）：
     * 每新增一页就加两个字段会让 SpUtil 无限膨胀，而且这些值只由对应页面解读。
     *
     * 仍然走同一份默认 SP，因此 [allPreferences]/[editAll] 的整份备份/还原天然覆盖它们。
     */
    fun stringPref(key: String, defaultValue: String): String =
        preferences.getString(key, defaultValue) ?: defaultValue

    fun putStringPref(key: String, value: String) {
        preferences.edit().putString(key, value).apply()
    }

    var isFirst by SPManager.boolean(true)

    var dataSchemaVersion by SPManager.int(0)

    // ---- SP→Room3 迁移（决策 10）：以下 6 个 JSON 字段迁移后停写 ----
    // 字段定义保留（兼容旧备份恢复写回）；剩余读写仅出现在迁移管线
    // （LibraryCompat.migrateIfNeeded 归一化、BackupSettingsFragment 旧备份恢复写回、迁移执行器预读），
    // 业务流一律走 Room DAO，禁止再新增对这几个字段的读写。

    var sourceJson by SPManager.string("[]")

    var mediaJson by SPManager.string("[]")

    var historyJson by SPManager.string("[]")

    var likeJson by SPManager.string("[]")

    var playlistJson by SPManager.string("[]")

    var dayStr by SPManager.string("")

    var videoDetailMode by SPManager.boolean(false)

    var longVideoMode by SPManager.boolean(true)

    var shortRandom by SPManager.boolean(true)

    /**
     * 短视频保持竖屏。
     *
     * 短视频页只有竖屏布局，默认锁定竖屏，避免系统「自动旋转」把 feed 转成未适配的横屏；
     * 关闭后恢复 UNSPECIFIED，交还给系统方向设置。
     */
    var shortKeepPortrait by SPManager.boolean(true)

    var dmGradientMode by SPManager.boolean(false)

    var dmGradientRatio by SPManager.int(40)

    var dmGradientWithTextColor by SPManager.boolean(false)

    var dmStrokeMultipleMode by SPManager.boolean(false)

    var dmStrokeMultiple by SPManager.float(1.2f)

    var dmFontMode by SPManager.boolean(false)

    var dmCurrentFont by SPManager.string("")

    var firstScanMovie by SPManager.boolean(true)

    // Generic render preferences are non-MPV only; DyPlayerCoreRegistry installs MPV's required
    // Surface renderer regardless of these persisted switches.
    var surfaceRender by SPManager.boolean(false)

    var dmMergeMode by SPManager.boolean(false)

    var dmShowTime by SPManager.boolean(false)

    var dmMergeTop by SPManager.int(9)

    var dmMergeShow by SPManager.int(9)

    var dmFilterMode by SPManager.boolean(false)

    var dmFilter by SPManager.string("")

    // 遗留键，只为旧备份还原保留（`BackupsViewModel` 的旧格式白名单会写这两个值）：
    // browserUsedAll 从未被任何页面读取，browserSort 存的是 RadioGroup 控件 id（别人根本对不上），
    // 两者对应的开关/单选组已从「文件浏览设置」面板移除。新代码请用下面的 browserSortKey/Ascending。
    var browserUsedAll by SPManager.boolean(false)

    var browserSort by SPManager.int(-1)

    // Compose 浏览页的排序字段（FileSortKey.name）与升降序；旧 browserSort 是 RadioGroup id，语义不同不复用
    var browserSortKey by SPManager.string("")

    var browserSortAscending by SPManager.boolean(true)

    var browserShowHide by SPManager.boolean(false)

    // 媒体库详情页（短视频瀑布流）卡片显示偏好：全局一套，不按 mediaId 区分（同 sort.detail）。
    // detailShowText：图片下方标题，默认隐藏（等价于旧 hideText = true）；
    // detailShowFileMeta：缩略图内左下角「日期 | 大小」角标，默认隐藏。
    var detailShowText by SPManager.boolean(false)

    var detailShowFileMeta by SPManager.boolean(false)

    var navLabels by SPManager.boolean(false)

    var themeMode by SPManager.int(0)

    var brandHue by SPManager.int(0)

    var dynamicColor by SPManager.boolean(false)

    // 媒体库首页布局：false=平铺（卡片网格） true=分类（按资源库分组）。
    // 入口在首页 toolbar 的「切换布局」，键名沿用旧 newHome 以兼容备份文件
    var newHome by SPManager.boolean(false)

    var sortRender by SPManager.boolean(false)

    // Exo-only HTTP stack option. It remains persisted when MPV is selected but MPV does not use it.
    var useOkhttp by SPManager.boolean(false)

    var autoNext by SPManager.boolean(true)

    var loopList by SPManager.boolean(true)

    var showShortTitle by SPManager.boolean(true)

    // 短视频标题策略：RAW(0)原始显示 / SPLIT_ALL(1)分隔符换行 / FIRST_LINE(2)首行提取 / REGEX_FIRST(3)正则首行+分隔符
    var shortTitleStrategy by SPManager.int(ShortTitleStrategy.RAW.value)

    // 短视频标题分隔符（单字符，默认 "-"；非法时格式化器回退为 "-"）
    var shortTitleDelimiter by SPManager.string("-")

    // 短视频标题首行提取正则（仅 REGEX_FIRST 模式用；空则回退为 FIRST_LINE 语义）
    var shortTitleRegex by SPManager.string("")

    // 短视频标题最大行数（超过则末行合并剩余；0 表示不限制）
    var shortTitleMaxLines by SPManager.int(0)

    // 短视频标题首行开头文本：按字面拼到首行行首，纯空白视为关闭（RAW 策略忽略）
    var shortTitlePrefix by SPManager.string("")

    // 第二行开头文本：仅当标题确实拆出第二行时拼接，只有一行时不会显示
    var shortTitlePrefixLine2 by SPManager.string("")

    var showShortLike by SPManager.boolean(true)

    var showShortComment by SPManager.boolean(true)

    var showShortSeekbar by SPManager.boolean(true)

    var showShortPager by SPManager.boolean(true)

    var shortPlayNext by SPManager.boolean(false)

    var showSysBar by SPManager.boolean(true)

    var shortLifeSpeed by SPManager.float(0.5f)

    var shortRightSpeed by SPManager.float(2.0f)

    var showShortMore by SPManager.boolean(true)

    var shortVideoPlayerCore by SPManager.int(DyPlayerCore.EXO.value)

    var shortDyPlayerCore: DyPlayerCore
        get() = DyPlayerCore.fromValue(shortVideoPlayerCore)
        set(value) { shortVideoPlayerCore = value.value }

    // 音频渐入渐出设置
    var audioFadeEnabled by SPManager.boolean(false)

    var audioFadeInDuration by SPManager.int(1000)

    var audioFadeOutDuration by SPManager.int(1000)

    var coverRatio by SPManager.string("3:4")

    // 迁移后停写（决策 10，同上）：置顶乱序状态已迁移至 media_shuffle_state 表
    var mediaShuffleJson by SPManager.string("{}")

    var labSurfaceRgba by SPManager.boolean(false)

    var labSurfaceZOrder by SPManager.boolean(false)

    /**
     * MPV 渲染视图类型：Surface（无闪屏专用 SurfaceView）或 Texture（支持 View 变换的专用 TextureView）。
     * 两种视图都由 player-mpv 提供、都保持容器尺寸并把画面比例交给 MPV。
     *
     * 旧键 [KEY_LAB_MPV_SPECIAL_RENDER] 是布尔语义：true = 专用 Surface Render，false = 回退 dkplayer Texture。
     * 首次读取且新键不存在时按旧值一次性迁移（true→SURFACE，false→TEXTURE），老用户升级后的
     * 实际渲染视图保持不变；旧键保留给旧备份与回滚读取。
     */
    var mpvRenderMode: MpvRenderMode
        get() {
            if (!preferences.contains(KEY_MPV_RENDER_MODE)) {
                val legacySpecialRender = preferences.getBoolean(KEY_LAB_MPV_SPECIAL_RENDER, true)
                val migrated = if (legacySpecialRender) {
                    MpvRenderMode.SURFACE
                } else {
                    MpvRenderMode.TEXTURE
                }
                preferences.edit().putString(KEY_MPV_RENDER_MODE, migrated.value).apply()
                return migrated
            }
            return MpvRenderMode.fromValue(
                preferences.getString(KEY_MPV_RENDER_MODE, MpvRenderMode.SURFACE.value)
            )
        }
        set(value) {
            preferences.edit().putString(KEY_MPV_RENDER_MODE, value.value).apply()
        }

    /**
     * MPV 顺序读优化（禁用 ffmpeg mov demuxer 的 interleaved_read，避免 badly-interleaved
     * MP4 over HTTP 触发 seek 风暴，缓解拖动进度条卡顿）。
     *
     * ⚠️ 跨模块约定：此 key 由 lib-player/player-mpv/MpvMediaPlayer 在 init 时直接读取
     * （app 默认 SharedPreferences）。重命名属性会破坏 MPV 端读取。
     */
    var labMpvSequentialRead by SPManager.boolean(true)

    /**
     * MPV 跳过 TLS 证书校验（对应 mpv 的 `tls-verify=no`）。
     *
     * 场景：自签名证书、证书链不全、企业内网代理的 NAS / WebDAV。默认关闭。
     * 只作用于播放链路（mpv → ffmpeg 的 https），WebDAV 列目录走 OkHttp，本身已信任全部证书。
     *
     * ⚠️ 跨模块约定：此 key 由 lib-player/player-mpv/MpvMediaPlayer 在 init 时直接读取
     * （app 默认 SharedPreferences）。重命名属性会破坏 MPV 端读取。
     */
    var labMpvSkipTlsVerify by SPManager.boolean(false)

    /**
     * SMB + MPV 播放桥接（应用内 127.0.0.1 HTTP Range 代理）。
     *
     * 默认开启，不开放给普通设置页，只在实验室里作为回滚开关：
     * 关闭后 SMB 源即使选了 MPV 内核也退回 Exo，这样某个 NAS / 机型上桥接出问题时，
     * 用户仍可保留 MPV 播 HTTP、WebDAV，不必整体切回 Exo，也不用等发版。
     */
    var labMpvSmbPlayback by SPManager.boolean(true)

    /**
     * MPV 视频输出（vo）：gpu / gpu-next。
     *
     * 旧版本硬编码 "gpu"，这里只是把已有的两条渲染管线暴露成偏好，默认值保持 gpu，
     * 不改变已发版用户的实际渲染路径；gpu-next 仅供排查/尝鲜切换。
     */
    var mpvVideoOutput by SPManager.string("gpu")

    /**
     * MPV 硬件解码方式：auto / mediacodec / mediacodec-copy / no。
     *
     * 默认 auto，与 MpvMediaPlayer 里 hwdecMode 的默认值一致（先硬解，失败回退软解）。
     */
    var mpvHwdec by SPManager.string("auto")

    /**
     * 画质增强：开启后给 ExoPlayer 内核挂 GLSurfaceView 渲染管线 + 锐化 shader，
     * 实时锐化视频画面。仅 ExoPlayer 内核生效。
     *
     * 历史命名：曾经是 MPV FSR 试用键（labMpvSuperResolution），后续路线均废弃
     * （MPV shader hook 输出不生效；Media3 setVideoEffects 1.9.0 有 output surface bug），
     * 但 SP 键名保留以兼容备份文件和已开过该开关的用户。
     *
     * ⚠️ 跨模块约定：此 key 由 dy-player/SpUtil 定义，dy-player/DyPlayerCoreRegistry
     * 在 applyCore 时读取以决定是否用 GlRenderView。重命名属性会破坏 Exo 端读取。
     */
    var labMpvSuperResolution by SPManager.boolean(false)

    /**
     * 画质增强锐化强度，0.0-3.0，默认 1.0。
     * 0 = 关闭锐化（但仍走 GlRenderView）；3 = 极强（可能过锐/噪点放大）。
     * 1.0 = 温和；2.0 = 明显锐利。
     *
     * ⚠️ 跨模块约定：此 key 由 lib-player/player-exo/SharpenVideoRenderer 在构造时读取。
     */
    var labSuperResolutionStrength by SPManager.float(1.0f)

    /**
     * 旧 NCNN 神经超分开关的一次性迁移。
     *
     * NCNN 超分已移除；曾开启过它的用户此前因为 native 未初始化，实际看到的是 SGSR1 回退画面，
     * 因此迁移为开启 [labMpvSuperResolution]，再删除旧键。App 启动时调用一次。
     */
    fun migrateLegacyNeuralSuperResolution() {
        if (!preferences.contains(KEY_LEGACY_NEURAL_SR)) return
        val wasOn = preferences.getBoolean(KEY_LEGACY_NEURAL_SR, false)
        preferences.edit().apply {
            if (wasOn) putBoolean("labMpvSuperResolution", true)
            remove(KEY_LEGACY_NEURAL_SR)
        }.apply()
    }

    // 长视频竖屏播放：开启后长视频默认竖屏，点击旋转按钮可切换横屏全屏
    var labLongVideoPortrait by SPManager.boolean(false)

    // 长视频画中画：开启后按 Home 键自动进入 PiP 小窗（需系统支持）
    var longVideoPip by SPManager.boolean(true)

    // 长视频后台播放：开启后 PiP 关闭/无 PiP 时按 Home 进入后台音频播放
    var longVideoBackgroundPlay by SPManager.boolean(false)

    // 长视频控制栏显示偏好；默认保持原有按钮布局
    var longVideoShowScreenshot by SPManager.boolean(true)
    var longVideoShowMediaInfo by SPManager.boolean(true)
    var longVideoShowDanmakuTools by SPManager.boolean(true)
    var longVideoShowTimeSync by SPManager.boolean(true)
    var longVideoShowSmoothCurve by SPManager.boolean(true)
    var longVideoShowStatusInfo by SPManager.boolean(true)
    var longVideoShowManualPip by SPManager.boolean(true)

    // 实验室开关：App 启动时自动播放指定媒体库的上次视频
    var autoPlayOnLaunch by SPManager.boolean(false)

    // 实验室开关：短视频自动加载播放进度（开启时恢复上次进度，关闭时每次从头播放）
    var shortAutoLoadProgress by SPManager.boolean(true)

    // 实验室开关：短视频首帧高斯模糊背景（开启后视频不满屏时用首帧模糊画面填充留黑区域）
    var labShortVideoBlurBackground by SPManager.boolean(false)

    // 实验室开关：封面选取是否显示隐藏目录与隐藏图片（仅影响封面选择器，默认关闭）
    var coverPickerShowHidden by SPManager.boolean(false)

    // 设为启动自动播放的媒体库 id（空字符串表示未设置；单选，仅保留一个）
    var autoPlayMediaId by SPManager.string("")

    // 设为启动自动播放的播放列表 id（空字符串表示未设置；与 autoPlayMediaId 互斥，仅保留一个）
    var autoPlayPlaylistId by SPManager.string("")

    private companion object {
        private const val KEY_VIDEO_PLAYER_CORE = "videoPlayerCore"
        private const val KEY_MPV_RENDER_MODE = "mpvRenderMode"
        // 旧 MPV 专用 Render 开关，仅用于一次性迁移与旧备份还原。
        private const val KEY_LAB_MPV_SPECIAL_RENDER = "labMpvSpecialRender"
        // Kept only for migration and old backup restore. New runtime reads videoPlayerCore.
        private const val KEY_VIDEO_PLAYER_EXO = "videoPlayerExo"
        // 已移除的 NCNN 神经超分开关，仅用于一次性迁移。
        private const val KEY_LEGACY_NEURAL_SR = "labNeuralSuperResolution"
    }

}
