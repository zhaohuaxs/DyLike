package me.lingci.dy.player.ui.compose.settings

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.lingci.dy.player.R
import me.lingci.dy.player.core.DyPlayerCore
import me.lingci.dy.player.migrate.MigrationChecker
import me.lingci.dy.player.util.SpUtil
import me.lingci.lib.base.util.AppFile
import me.lingci.lib.dm.view.common.DmInitializer
import me.lingci.lib.dm.view.util.XmlConverter
import me.lingci.lib.dm.view.util.XmlParseMode
import me.lingci.lib.player.danmaku.PlayerInitializer
import java.io.File

/**
 * 设置的唯一状态源。
 *
 * 每个二级页只调用与自己相关的那一个 `applyXxx`，写入时按字段 diff，
 * 不会因为点一下开关就把几十个 SP 键全写一遍。
 *
 * 实例以 **Activity** 为 owner 创建（见 [settingsViewModel]），
 * 「我的」与各二级页读到的是同一个对象，改完返回上一页不会出现旧值。
 */
class SettingsViewModel(app: Application) : AndroidViewModel(app) {

    private val sp = SpUtil(app)

    private val _state = MutableStateFlow(
        SettingsState(
            player = readPlayback(),
            library = readLibrary(),
            // 这三项不在 readKernel/readDanmaku 里：它们复用旧 SP 键（sortRender / dmCurrentFont / dmFilter），
            // 在这里补齐，避免为了三个字段去改已经稳定的读取函数
            kernel = readKernel().copy(shortCropRender = sp.sortRender),
            danmaku = readDanmaku().copy(
                fontPath = sp.dmCurrentFont.orEmpty(),
                filterKeywords = parseFilterKeywords(sp.dmFilter.orEmpty())
            ),
            lab = readLab()
        )
    )

    val state: StateFlow<SettingsState> = _state.asStateFlow()

    init {
        refreshMigrationPending()
    }

    /**
     * 重读迁移标记。
     *
     * 迁移入口的显隐只能靠这一处查询刷新：状态是「库里有标记吗」，
     * 迁移页写完标记后不会通知这里，必须由调用方（迁移完成回调）主动触发。
     */
    fun refreshMigrationPending() {
        viewModelScope.launch {
            val pending = runCatching { MigrationChecker.isMigrationPending() }.getOrDefault(false)
            update { it.copy(lab = it.lab.copy(migrationPending = pending)) }
        }
    }

    // ---------- 播放 ----------

    fun applyPlayer(updated: PlaybackSettingsState) {
        val current = _state.value.player
        if (updated == current) return

        if (updated.longVideoMode != current.longVideoMode) sp.longVideoMode = updated.longVideoMode
        if (updated.autoNext != current.autoNext) sp.autoNext = updated.autoNext
        if (updated.loopList != current.loopList) sp.loopList = updated.loopList
        if (updated.longVideoPip != current.longVideoPip) sp.longVideoPip = updated.longVideoPip
        if (updated.longVideoBackgroundPlay != current.longVideoBackgroundPlay) {
            sp.longVideoBackgroundPlay = updated.longVideoBackgroundPlay
        }
        if (updated.longVideoShowScreenshot != current.longVideoShowScreenshot) {
            sp.longVideoShowScreenshot = updated.longVideoShowScreenshot
        }
        if (updated.longVideoShowMediaInfo != current.longVideoShowMediaInfo) {
            sp.longVideoShowMediaInfo = updated.longVideoShowMediaInfo
        }
        if (updated.longVideoShowDanmakuTools != current.longVideoShowDanmakuTools) {
            sp.longVideoShowDanmakuTools = updated.longVideoShowDanmakuTools
        }
        if (updated.longVideoShowTimeSync != current.longVideoShowTimeSync) {
            sp.longVideoShowTimeSync = updated.longVideoShowTimeSync
        }
        if (updated.longVideoShowSmoothCurve != current.longVideoShowSmoothCurve) {
            sp.longVideoShowSmoothCurve = updated.longVideoShowSmoothCurve
        }
        if (updated.longVideoShowStatusInfo != current.longVideoShowStatusInfo) {
            sp.longVideoShowStatusInfo = updated.longVideoShowStatusInfo
        }
        if (updated.longVideoShowManualPip != current.longVideoShowManualPip) {
            sp.longVideoShowManualPip = updated.longVideoShowManualPip
        }
        if (updated.audioFadeEnabled != current.audioFadeEnabled) sp.audioFadeEnabled = updated.audioFadeEnabled
        if (updated.audioFadeInDuration != current.audioFadeInDuration) {
            sp.audioFadeInDuration = updated.audioFadeInDuration
        }
        if (updated.audioFadeOutDuration != current.audioFadeOutDuration) {
            sp.audioFadeOutDuration = updated.audioFadeOutDuration
        }
        if (updated.shortRandom != current.shortRandom) sp.shortRandom = updated.shortRandom
        if (updated.shortAutoLoadProgress != current.shortAutoLoadProgress) {
            sp.shortAutoLoadProgress = updated.shortAutoLoadProgress
        }
        if (updated.longVideoPortrait != current.longVideoPortrait) {
            sp.labLongVideoPortrait = updated.longVideoPortrait
        }
        if (updated.shortKeepPortrait != current.shortKeepPortrait) {
            sp.shortKeepPortrait = updated.shortKeepPortrait
        }
        if (updated.shortTitleStrategy != current.shortTitleStrategy ||
            updated.shortTitleDelimiter != current.shortTitleDelimiter ||
            updated.shortTitleRegex != current.shortTitleRegex ||
            updated.shortTitleMaxLines != current.shortTitleMaxLines ||
            updated.shortTitlePrefix != current.shortTitlePrefix ||
            updated.shortTitlePrefixLine2 != current.shortTitlePrefixLine2
        ) {
            sp.shortTitleStrategy = updated.shortTitleStrategy
            sp.shortTitleDelimiter = updated.shortTitleDelimiter
            sp.shortTitleRegex = updated.shortTitleRegex
            sp.shortTitleMaxLines = updated.shortTitleMaxLines
            sp.shortTitlePrefix = updated.shortTitlePrefix
            sp.shortTitlePrefixLine2 = updated.shortTitlePrefixLine2
            // 同步运行时缓存：短视频页只在 onCreate 从 SP 同步一次，设置页改完必须立即覆盖，
            // 否则返回播放页仍按旧策略渲染标题（与旧 PlayerSettingsFragment 一致）
            PlayerInitializer.Player.shortTitleStrategy = updated.shortTitleStrategy
            PlayerInitializer.Player.shortTitleDelimiter = updated.shortTitleDelimiter
            PlayerInitializer.Player.shortTitleRegex = updated.shortTitleRegex
            PlayerInitializer.Player.shortTitleMaxLines = updated.shortTitleMaxLines
            PlayerInitializer.Player.shortTitlePrefix = updated.shortTitlePrefix
            PlayerInitializer.Player.shortTitlePrefixLine2 = updated.shortTitlePrefixLine2
        }

        update { it.copy(player = updated) }
    }

    // ---------- 媒体库与显示 ----------

    fun applyLibrary(updated: LibrarySettingsState) {
        val current = _state.value.library
        if (updated == current) return

        if (updated.videoDetailMode != current.videoDetailMode) sp.videoDetailMode = updated.videoDetailMode
        if (updated.coverRatio != current.coverRatio) sp.coverRatio = updated.coverRatio
        if (updated.coverShowHidden != current.coverShowHidden) {
            sp.coverPickerShowHidden = updated.coverShowHidden
        }

        update { it.copy(library = updated) }
    }

    // ---------- 内核 ----------

    fun applyKernel(updated: KernelSettingsState) {
        val current = _state.value.kernel
        if (updated == current) return

        if (updated.longVideoCore != current.longVideoCore) sp.dyPlayerCore = updated.longVideoCore
        if (updated.shortVideoCore != current.shortVideoCore) sp.shortDyPlayerCore = updated.shortVideoCore
        if (updated.exoNetwork != current.exoNetwork) {
            sp.useOkhttp = updated.exoNetwork == ExoNetworkRoute.OkHttp
        }
        if (updated.exoRenderSurface != current.exoRenderSurface) sp.surfaceRender = updated.exoRenderSurface
        if (updated.exoSharpen != current.exoSharpen) {
            sp.labMpvSuperResolution = updated.exoSharpen
            // 旧实验室页在此处还发过广播，但接收器看到 SP 已写入会直接 return，
            // 实际从未生效；重建 render view 需要重播，这里只给用户明确提示。
            Toast.makeText(
                getApplication<Application>(),
                if (updated.exoSharpen) {
                    R.string.settings_kernel_sharpen_on_toast
                } else {
                    R.string.settings_kernel_sharpen_off_toast
                },
                Toast.LENGTH_SHORT
            ).show()
        }
        if (updated.exoSharpenStrength != current.exoSharpenStrength) {
            sp.labSuperResolutionStrength = updated.exoSharpenStrength
        }
        if (updated.mpvOutput != current.mpvOutput) sp.mpvVideoOutput = updated.mpvOutput.value
        if (updated.mpvHwdec != current.mpvHwdec) sp.mpvHwdec = updated.mpvHwdec.value
        if (updated.mpvSequentialRead != current.mpvSequentialRead) {
            sp.labMpvSequentialRead = updated.mpvSequentialRead
        }
        if (updated.mpvSpecialRender != current.mpvSpecialRender) {
            sp.labMpvSpecialRender = updated.mpvSpecialRender
        }
        if (updated.skipTlsVerify != current.skipTlsVerify) {
            // key 名沿用 labMpvSkipTlsVerify：MpvMediaPlayer / ExoMediaSourceHelper 都按这个字符串读，
            // 改名会让已经打开的开关失效，而且 MPV 那边是跨模块字符串约定。
            sp.labMpvSkipTlsVerify = updated.skipTlsVerify
        }
        if (updated.shortCropRender != current.shortCropRender) sp.sortRender = updated.shortCropRender

        update { it.copy(kernel = updated) }
    }

    // ---------- 弹幕 ----------

    fun applyDanmaku(updated: DanmakuSettingsState) {
        val current = _state.value.danmaku
        if (updated == current) return

        if (updated.fontPath != current.fontPath) sp.dmCurrentFont = updated.fontPath
        if (updated.xmlLenient != current.xmlLenient) {
            sp.dmXmlLenient = updated.xmlLenient
            // 解析模式是进程级静态状态，旧页面切换时立即改；这里保持同样行为，
            // 否则要等下次冷启动才按新开关解析。
            XmlConverter.parseMode = if (updated.xmlLenient) {
                XmlParseMode.LENIENT
            } else {
                XmlParseMode.STRICT
            }
        }
        if (updated.filterKeywords != current.filterKeywords) {
            sp.dmFilter = updated.filterKeywords.joinToString(DmInitializer.FILTER_SEPARATOR)
        }
        if (updated.gradient != current.gradient) sp.dmGradientMode = updated.gradient
        if (updated.gradientRatio != current.gradientRatio) sp.dmGradientRatio = updated.gradientRatio
        if (updated.keepTextColor != current.keepTextColor) {
            sp.dmGradientWithTextColor = updated.keepTextColor
        }
        if (updated.strokeMultipleMode != current.strokeMultipleMode) {
            sp.dmStrokeMultipleMode = updated.strokeMultipleMode
        }
        if (updated.strokeMultiple != current.strokeMultiple) sp.dmStrokeMultiple = updated.strokeMultiple
        if (updated.mergeMode != current.mergeMode) sp.dmMergeMode = updated.mergeMode
        if (updated.mergeShow != current.mergeShow) sp.dmMergeShow = updated.mergeShow
        if (updated.mergeTop != current.mergeTop) sp.dmMergeTop = updated.mergeTop
        if (updated.showTime != current.showTime) sp.dmShowTime = updated.showTime
        if (updated.showFps != current.showFps) sp.showDmFps = updated.showFps
        if (updated.fontMode != current.fontMode) sp.dmFontMode = updated.fontMode
        if (updated.filterMode != current.filterMode) sp.dmFilterMode = updated.filterMode

        update { it.copy(danmaku = updated) }
    }

    // ---------- 实验室 ----------

    fun applyLab(updated: LabSettingsState) {
        val current = _state.value.lab
        if (updated == current) return

        if (updated.autoPlayOnLaunch != current.autoPlayOnLaunch) {
            sp.autoPlayOnLaunch = updated.autoPlayOnLaunch
        }
        if (updated.shortVideoBlurBackground != current.shortVideoBlurBackground) {
            sp.labShortVideoBlurBackground = updated.shortVideoBlurBackground
        }
        if (updated.mpvSmbPlayback != current.mpvSmbPlayback) {
            sp.labMpvSmbPlayback = updated.mpvSmbPlayback
        }
        if (updated.debugMode != current.debugMode) sp.debugMode = updated.debugMode

        update { it.copy(lab = updated) }
    }

    // ---------- 读取 ----------

    /**
     * 导入弹幕字体：把选中的字体复制进应用私有目录后再写偏好。
     *
     * 旧页面在 Fragment 里做同样的事（AppFile.buildCustom("font", name)），
     * 搬到 ViewModel 是为了让 Compose 页面只负责拿路径，不持 IO 逻辑。
     * 选完字体顺手打开字体开关，否则用户选完看不到任何变化。
     */
    fun applyDanmakuFont(sourcePath: String) {
        if (sourcePath.isBlank()) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val copied = withContext(Dispatchers.IO) {
                runCatching {
                    val source = File(sourcePath)
                    if (!source.exists()) return@runCatching null
                    val target = AppFile(app).buildCustom("font", source.name)
                    if (!target.exists()) source.copyTo(target)
                    target
                }.getOrNull()
            } ?: return@launch

            sp.dmCurrentFont = copied.path
            sp.dmFontMode = true
            update {
                it.copy(
                    danmaku = it.danmaku.copy(
                        fontPath = copied.path,
                        fontName = copied.nameWithoutExtension,
                        fontMode = true
                    )
                )
            }
        }
    }

    private fun parseFilterKeywords(raw: String): List<String> =
        raw.split(DmInitializer.FILTER_SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }

    private fun readPlayback() = PlaybackSettingsState(
        longVideoMode = sp.longVideoMode,
        autoNext = sp.autoNext,
        loopList = sp.loopList,
        longVideoPip = sp.longVideoPip,
        longVideoBackgroundPlay = sp.longVideoBackgroundPlay,
        longVideoShowScreenshot = sp.longVideoShowScreenshot,
        longVideoShowMediaInfo = sp.longVideoShowMediaInfo,
        longVideoShowDanmakuTools = sp.longVideoShowDanmakuTools,
        longVideoShowTimeSync = sp.longVideoShowTimeSync,
        longVideoShowSmoothCurve = sp.longVideoShowSmoothCurve,
        longVideoShowStatusInfo = sp.longVideoShowStatusInfo,
        longVideoShowManualPip = sp.longVideoShowManualPip,
        audioFadeEnabled = sp.audioFadeEnabled,
        audioFadeInDuration = sp.audioFadeInDuration,
        audioFadeOutDuration = sp.audioFadeOutDuration,
        shortRandom = sp.shortRandom,
        shortAutoLoadProgress = sp.shortAutoLoadProgress,
        longVideoPortrait = sp.labLongVideoPortrait,
        shortKeepPortrait = sp.shortKeepPortrait,
        shortTitleStrategy = sp.shortTitleStrategy,
        shortTitleDelimiter = sp.shortTitleDelimiter ?: "-",
        shortTitleRegex = sp.shortTitleRegex.orEmpty(),
        shortTitleMaxLines = sp.shortTitleMaxLines,
        shortTitlePrefix = sp.shortTitlePrefix.orEmpty(),
        shortTitlePrefixLine2 = sp.shortTitlePrefixLine2.orEmpty()
    )

    private fun readLibrary() = LibrarySettingsState(
        videoDetailMode = sp.videoDetailMode,
        coverRatio = sp.coverRatio ?: DEFAULT_COVER_RATIO,
        coverShowHidden = sp.coverPickerShowHidden
    )

    private fun readKernel() = KernelSettingsState(
        longVideoCore = DyPlayerCore.fromValue(sp.videoPlayerCore),
        shortVideoCore = sp.shortDyPlayerCore,
        exoNetwork = if (sp.useOkhttp) ExoNetworkRoute.OkHttp else ExoNetworkRoute.System,
        exoRenderSurface = sp.surfaceRender,
        exoSharpen = sp.labMpvSuperResolution,
        exoSharpenStrength = sp.labSuperResolutionStrength,
        mpvOutput = MpvVideoOutput.fromValue(sp.mpvVideoOutput),
        mpvHwdec = MpvHwdec.fromValue(sp.mpvHwdec),
        mpvSequentialRead = sp.labMpvSequentialRead,
        mpvSpecialRender = sp.labMpvSpecialRender,
        skipTlsVerify = sp.labMpvSkipTlsVerify
    )

    private fun readDanmaku() = DanmakuSettingsState(
        xmlLenient = sp.dmXmlLenient,
        gradient = sp.dmGradientMode,
        gradientRatio = sp.dmGradientRatio,
        keepTextColor = sp.dmGradientWithTextColor,
        strokeMultipleMode = sp.dmStrokeMultipleMode,
        strokeMultiple = sp.dmStrokeMultiple,
        mergeMode = sp.dmMergeMode,
        mergeShow = sp.dmMergeShow,
        mergeTop = sp.dmMergeTop,
        showTime = sp.dmShowTime,
        showFps = sp.showDmFps,
        fontMode = sp.dmFontMode,
        fontName = fontDisplayName(sp.dmCurrentFont),
        filterMode = sp.dmFilterMode
    )

    private fun readLab() = LabSettingsState(
        autoPlayOnLaunch = sp.autoPlayOnLaunch,
        shortVideoBlurBackground = sp.labShortVideoBlurBackground,
        mpvSmbPlayback = sp.labMpvSmbPlayback,
        debugMode = sp.debugMode
    )

    private fun fontDisplayName(path: String?): String {
        val name = path?.takeIf { it.isNotBlank() }?.let { File(it).nameWithoutExtension }.orEmpty()
        return name
    }

    private inline fun update(block: (SettingsState) -> SettingsState) {
        _state.value = block(_state.value)
    }

    private companion object {
        const val DEFAULT_COVER_RATIO = "3:4"
    }
}

/**
 * 取 Activity 作用域的共享实例。
 *
 * 不能用 `viewModel()` 的默认 owner——在 NavHost 里那是当前目的地的 NavBackStackEntry，
 * 每个二级页各一个实例，等于没共享，改完返回上一页还是旧值。
 */
@Composable
fun settingsViewModel(): SettingsViewModel {
    val activity = LocalContext.current.findComponentActivity()
    return if (activity != null) {
        viewModel(viewModelStoreOwner = activity)
    } else {
        // 预览等没有 Activity 的场景退回默认 owner，保证 @Preview 可用
        viewModel()
    }
}

private fun Context.findComponentActivity(): ComponentActivity? {
    var ctx: Context? = this
    while (ctx != null) {
        if (ctx is ComponentActivity) return ctx
        ctx = (ctx as? ContextWrapper)?.baseContext
    }
    return null
}
