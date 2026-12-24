package me.lingci.lib.player.mpv

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.preference.PreferenceManager
import android.text.TextPaint
import android.view.Surface
import android.view.SurfaceHolder
import androidx.core.content.ContextCompat
import `is`.xyz.mpv.MPV
import `is`.xyz.mpv.MPV.mpvEvent
import `is`.xyz.mpv.MPVNode
import `is`.xyz.mpv.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.lingci.lib.base.util.Log
import me.lingci.lib.base.util.logD
import me.lingci.lib.player.mpv.smb.ExternalTrackBridgeRegistry
import me.lingci.lib.player.mpv.smb.SmbExternalTrackSource
import me.lingci.lib.player.mpv.smb.SmbHttpBridge
import me.lingci.lib.player.mpv.track.MpvMediaInfoProvider
import me.lingci.lib.player.mpv.track.MpvTrackManager
import me.lingci.lib.player.mpv.track.TrackInfo
import me.lingci.lib.player.mpv.track.TrackType
import org.json.JSONArray
import org.json.JSONObject
import me.lingci.lib.player.capability.PlayerCapabilities
import me.lingci.lib.player.capability.PlayerCapabilityProvider
import me.lingci.lib.player.capability.SubtitleLayoutCapability
import me.lingci.lib.player.capability.SubtitleLayoutSpec
import me.lingci.lib.player.chapter.ChapterController
import me.lingci.lib.player.chapter.ChapterNode
import me.lingci.lib.player.chapter.ChapterProvider
import me.lingci.lib.player.chapter.OnChapterChangeListener
import me.lingci.lib.player.mediainfo.MediaInfoProvider
import me.lingci.lib.player.mediainfo.MediaInfoProviderOwner
import kotlin.math.roundToInt
import xyz.doikki.videoplayer.player.AbstractPlayer
import me.lingci.lib.player.track.ExternalTrackController
import me.lingci.lib.player.track.ExternalTrackRequest
import me.lingci.lib.player.track.MediaTrack
import me.lingci.lib.player.track.MediaTrackController
import me.lingci.lib.player.track.MediaTrackKey
import me.lingci.lib.player.track.MediaTrackProvider
import me.lingci.lib.player.track.MediaTrackSnapshot
import me.lingci.lib.player.track.MediaTrackSource
import me.lingci.lib.player.track.MediaTrackType
import me.lingci.lib.player.track.OnMediaTracksChangedListener
import xyz.doikki.videoplayer.util.L
import me.lingci.lib.player.util.SurfaceRenderTrace
import kotlin.collections.find

/**
 * https://github.com/allentown521/mpv-video/blob/main/src/main/java/is/xyz/mpv/MPVActivity.kt
 *
 * MPV backend adapter. MPV native properties/events stay in this module and are surfaced through
 * dkplayer-java optional interfaces so app modules can share the same track/media-info UI as Exo.
 */
@Suppress("TooManyFunctions")
class MpvMediaPlayer(context: Context) : AbstractPlayer(),
    MPV.EventObserver,
    PlayerCapabilityProvider,
    SubtitleLayoutCapability,
    MediaTrackProvider,
    MediaTrackController,
    ExternalTrackController,
    ChapterProvider,
    ChapterController,
    MediaInfoProviderOwner {

    val mpv = MPV()

    /** 首次覆写字幕几何前保存的后端原值，用于离开竖屏短视频规则时恢复。 */
    private var savedSubtitleOptions: SavedSubtitleOptions? = null

    private data class SavedSubtitleOptions(
        val fontSize: String?,
        val pos: String?,
        val marginX: String?,
        val marginY: String?,
    )

    /** 当前生效的字幕几何以及基于当前字幕文本的自动压缩状态。 */
    private data class AppliedSubtitleLayout(
        val baseFontSizePx: Float,
        val minFontSizePx: Float,
        val captionBoxWidthPx: Float,
        val maxLines: Int,
        val baseFontUnits: Float,
    )

    private var activeSubtitleLayout: AppliedSubtitleLayout? = null
    private var lastObservedSubtitleText: String = ""
    /** 上一次真正写入 mpv 的 sub-font-size 文本，避免高频 sub-text 变化时重复设置同一值。 */
    private var lastAppliedSubtitleFontSize: String? = null
    // MPV 纯文本字幕使用应用私有目录的 subfont.ttf，按同一字体测量行宽才能与渲染结果对齐。
    private val subtitleShrinkPaint: TextPaint by lazy {
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG)
        val fontFile = java.io.File(appContext.filesDir, "subfont.ttf")
        paint.typeface = runCatching {
            if (fontFile.isFile) Typeface.createFromFile(fontFile) else Typeface.SANS_SERIF
        }.getOrDefault(Typeface.SANS_SERIF)
        paint
    }
    
    private var playerSupervisorJob = SupervisorJob()
    var playerScopeMain = CoroutineScope(Dispatchers.Main + playerSupervisorJob)
        private set
    var playerScopeIO = CoroutineScope(Dispatchers.IO + playerSupervisorJob)
        private set

    private var appContext: Context = context.applicationContext
    private var holder: SurfaceHolder? = null
    private var mMediaSourceHelper: MpvMediaSourceHelper = MpvMediaSourceHelper(appContext)
    private var currentPath = ""
    private var pendingPath: String? = null
    private var pendingHeaders: Map<String, String>? = null
    private var activeBridgeStreamId: String? = null
    private var pendingBridgeStreamId: String? = null
    private val externalBridgeStreams = ExternalTrackBridgeRegistry()
    /**
     * 播放源代次：每次 setDataSource 递增，用于丢弃切源后才完成的外部轨道异步注册。
     * MPV 实例会在切集时复用，迟到的 sub-add 会直接挂到新视频上。
     */
    @Volatile
    private var mediaGeneration = 0
    @Volatile
    private var hasAttachedSurface = false

    /** 后台 detach 后允许无 Surface loadfile；前台初始起播仍必须等待 Surface。 */
    @Volatile
    private var audioOnlyMode = false
    private var seekingBuffering = false
    private var cacheBuffering = false
    private var bufferingReported = false
    private var preparedNotified = false
    private var firstFrameNotified = false
    private var nativeLoadActive = false

    /**
     * 缓冲状态看门狗：mpv 的 seeking / paused-for-cache 属性事件可能丢失或延迟，
     * 一旦 bufferingReported 卡在 true，Java 层会永久停在 STATE_BUFFERING
     * （弹幕停住、中央 loading 圈不消失，而 native 视频仍在播）。
     */
    private val mainHandler = Handler(Looper.getMainLooper())
    // 显式标注 Runnable：lambda 内会重新 post 自身，省略类型会让 Kotlin 类型推断成环。
    private val bufferingWatchdog: Runnable = Runnable {
        if (bufferingReported && !isReleasing && !isReleased && !isNativeDestroyed) {
            // 缓存的布尔可能只是回调丢了，直接读 mpv 实时属性区分两种情况：
            // 真在缓冲 → 重新计时，保持 STATE_BUFFERING（不把"画面还卡着"谎报成播放中）；
            // 属性已复位 → 事件丢失，强制收尾，避免永久卡在 STATE_BUFFERING。
            val stillBuffering = try {
                mpv.getPropertyBoolean("seeking") == true
                        || mpv.getPropertyBoolean("paused-for-cache") == true
            } catch (e: Exception) {
                seekingBuffering || cacheBuffering
            }
            if (stillBuffering) {
                L.w("buffering watchdog: native still buffering, re-arm ${BUFFERING_WATCHDOG_MS}ms")
                mainHandler.postDelayed(bufferingWatchdog, BUFFERING_WATCHDOG_MS)
            } else {
                L.w("buffering watchdog: force BUFFERING_END after ${BUFFERING_WATCHDOG_MS}ms (event lost)")
                seekingBuffering = false
                cacheBuffering = false
                bufferingReported = false
                // BUFFERING_END 之后由 BaseVideoView 统一推进到 STATE_PLAYING（Exo/MPV 共用）。
                mPlayerEventListener?.onInfo(MEDIA_INFO_BUFFERING_END, psc.bufferedPercentage)
            }
        }
    }

    private var voInUse: String = "gpu"
    private var mIsPreparing = false
    private var configDir: String = appContext.filesDir.path
    private var cacheDir: String = appContext.cacheDir.path
    private val _psc = MpvUtil.PlaybackStateCache()
    val psc: MpvUtil.PlaybackStateCache get() = _psc
    private val trackManager = MpvTrackManager()
    // MPV reports tracks/chapters through observed properties. These cached values provide stable
    // snapshots for MediaTrackProvider and ChapterProvider callers.
    private var chapters: List<ChapterNode> = emptyList()
    private var currentChapterIndex: Int = -1
    private var mediaTracksChangedListener: OnMediaTracksChangedListener? = null
    private var chapterChangeListener: OnChapterChangeListener? = null
    var lastEventLabel: String = "idle"
        private set
    var lastEndFileReason: String = ""
        private set
    var lastEndFileError: String = ""
        private set
    
    // 初始化状态标志（由于MPV没有isInitialized方法，我们自己维护）
    @Volatile
    private var isMpvInitialized = false

    // 收到 shutdown 事件后，旧 handle 不再可靠，下次播放前需要重新初始化。
    @Volatile
    private var needsReinitialize = false
     
    // 释放状态标志（用于区分主动释放和意外关闭）
    @Volatile
    private var isReleasing = false

    @Volatile
    private var isReleased = false

    // D1: 切换源前禁用视频轨清旧帧，loadfile 后自动恢复
    @Volatile
    private var videoSuppressedForSwitch = false

    @Volatile
    private var isNativeDestroyed = false

    @Volatile
    private var hasNativeCreated = false
    
    // 硬件解码模式: "auto", "auto-copy", "no", "mediacodec", "mediacodec-copy"
    private var hwdecMode: String = "auto"
    
    // 缓存大小（MB）
    private var cacheSize: Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) 64 else 32

    /**
     * MPV 顺序读优化开关的 SharedPreferences key。
     *
     * ⚠️ 跨模块约定：值由 dy-player.SpUtil.labMpvSequentialRead 写入（app 默认 SharedPreferences）。
     * player-mpv 模块不能依赖 dy-player，所以按字符串 key 读取。
     * 默认 true：老用户升级后自动获益；如某文件出现副作用可手动关。
     */
    private val SP_KEY_LAB_MPV_SEQUENTIAL_READ = "labMpvSequentialRead"
    private val SP_LAB_MPV_SEQUENTIAL_READ_DEFAULT = true

    /**
     * MPV 视频输出 / 硬解方式的跨模块 SP key（由 dy-player.SpUtil.mpvVideoOutput / mpvHwdec 写入）。
     *
     * 短视频链路不走 LongVideoActivity 的 setVo/setHwdec 下发，如果只在那里读，
     * 用户在设置里选了 gpu-next 或软解，短视频仍然按默认值播。这里在初始化时统一同步一次，
     * 两条链路就一致了；没设置过时取不到值，保持构造默认（gpu / auto），不影响存量行为。
     */
    private val SP_KEY_MPV_VIDEO_OUTPUT = "mpvVideoOutput"
    private val SP_KEY_MPV_HWDEC = "mpvHwdec"

    /**
     * 跳过 TLS 证书校验的跨模块 SP key（由 dy-player.SpUtil.labMpvSkipTlsVerify 写入）。
     *
     * 默认 false：只有用户在「内核 → MPV 专属」里主动打开才生效，切到 `tls-verify=no`。
     * 用于自签证书 / 证书链不全的 NAS、WebDAV。
     */
    private val SP_KEY_LAB_MPV_SKIP_TLS_VERIFY = "labMpvSkipTlsVerify"
    private val SP_LAB_MPV_SKIP_TLS_VERIFY_DEFAULT = false

    // HDR模式
    enum class HdrMode {
        SDR_MAPPING,       // 稳定优先：映射到 SDR 目标显示。
        HDR10_TARGET_OUTPUT, // 面向 HDR10 目标输出的尝试，不代表已验证系统级直通。
        HLG_TARGET_OUTPUT    // 面向 HLG 目标输出的尝试，不代表已验证系统级直通。
    }
    
    private var hdrMode: HdrMode = HdrMode.SDR_MAPPING
    private var lastDisplayWidth = 0
    private var lastDisplayHeight = 0

    // ========== 外部配置方法 ==========
    
    fun setVo(vo: String) {
        voInUse = vo
        if (isMpvInitialized && !isNativeDestroyed) {
            mpv.setPropertyString("vo", vo)
        }
    }

    fun setConfigDir(dir: String) {
        configDir = dir
    }

    fun setCacheDir(dir: String) {
        cacheDir = dir
    }
    
    /**
     * 设置硬件解码模式
     * @param mode 可选值: "auto", "auto-copy", "no", "mediacodec", "mediacodec-copy"
     * "auto" 和 "auto-copy" 会在硬解失败时自动回退到软解
     */
    fun setHwdec(mode: String) {
        hwdecMode = mode
        if (isMpvInitialized && !isNativeDestroyed) {
            mpv.setOptionString("hwdec", mode)
        }
    }
    
    /**
     * 获取当前实际使用的硬件解码器
     */
    fun getHwdec(): String {
        return if (isMpvInitialized && !isNativeDestroyed) {
            mpv.getPropertyString("hwdec-current") ?: hwdecMode
        } else {
            hwdecMode
        }
    }
    
    /**
     * 设置缓存大小
     * @param megabytes 缓存大小（MB）
     */
    fun setCacheSize(megabytes: Int) {
        cacheSize = megabytes
        if (isMpvInitialized && !isNativeDestroyed) {
            val bytes = megabytes * 1024 * 1024L
            mpv.setOptionString("demuxer-max-bytes", bytes.toString())
            mpv.setOptionString("demuxer-max-back-bytes", bytes.toString())
        }
    }
    
    /**
     * 设置HDR模式
     * @param mode HDR模式
     */
    fun setHdrMode(mode: HdrMode) {
        hdrMode = mode
        if (!isMpvInitialized || isNativeDestroyed) return
        
        when (mode) {
            HdrMode.SDR_MAPPING -> {
                mpv.setOptionString("target-prim", "bt.709")
                mpv.setOptionString("target-trc", "srgb")
                mpv.setOptionString("tone-mapping", "auto")
            }
            HdrMode.HDR10_TARGET_OUTPUT -> {
                mpv.setOptionString("target-prim", "bt.2020")
                mpv.setOptionString("target-trc", "pq")
                mpv.setOptionString("tone-mapping", "auto")
            }
            HdrMode.HLG_TARGET_OUTPUT -> {
                mpv.setOptionString("target-prim", "bt.2020")
                mpv.setOptionString("target-trc", "hlg")
                mpv.setOptionString("tone-mapping", "auto")
            }
        }
    }
    
    /**
     * 设置色调映射算法
     * @param algorithm 可选值: "clip", "mobius", "reinhard", "hable", "bt.2390", "gamma", "linear"
     */
    fun setToneMapping(algorithm: String) {
        if (isMpvInitialized && !isNativeDestroyed) {
            mpv.setOptionString("tone-mapping", algorithm)
        }
    }

    override fun initPlayer() {
        if (isReleasing || isReleased || isNativeDestroyed) return
        // Assets 是进程级只读资源，多个 MPV 实例/切集不需要重复复制。
        if (assetsCopied.compareAndSet(false, true)) {
            try {
                Utils.copyAssets(appContext)
            } catch (e: Exception) {
                assetsCopied.set(false)
                L.e("MPV copyAssets failed: ${e.message}")
                return
            }
        }
        initialize()
    }

    override fun canReuseForNewMedia(): Boolean =
        !isReleasing && !isReleased && !isNativeDestroyed

    override fun suppressVideoForSwitch() {
        if (!isMpvInitialized || isNativeDestroyed) return
        videoSuppressedForSwitch = true
        try {
            mpv.setPropertyString("vid", "no")
            SurfaceRenderTrace.d("MpvMediaPlayer", "suppressVideoForSwitch vid=no")
        } catch (e: Exception) {
            L.e("MPV suppressVideoForSwitch failed: ${e.message}")
            videoSuppressedForSwitch = false
        }
    }

    fun getTrackManager(): MpvTrackManager {
        // Test/debug entry point. Normal UI should use MediaTrackProvider/MediaTrackController.
        return trackManager
    }

    fun cycleAudioTrack(): Boolean {
        return if (isMpvInitialized && !isNativeDestroyed) trackManager.cycleAudio(mpv) else false
    }

    fun cycleSubtitleTrack(): Boolean {
        return if (isMpvInitialized && !isNativeDestroyed) trackManager.cycleSubtitle(mpv) else false
    }

    fun disableSubtitleTrack(): Boolean {
        return if (isMpvInitialized && !isNativeDestroyed) trackManager.disableSubtitle(mpv) else false
    }

    fun selectAudioTrack(trackId: Int): Boolean {
        return if (isMpvInitialized && !isNativeDestroyed) trackManager.selectAudioTrack(mpv, trackId) else false
    }

    fun selectSubtitleTrack(trackId: Int): Boolean {
        return if (isMpvInitialized && !isNativeDestroyed) trackManager.selectSubtitleTrack(mpv, trackId) else false
    }

    fun selectVideoTrack(trackId: Int): Boolean {
        return if (isMpvInitialized && !isNativeDestroyed) trackManager.selectVideoTrack(mpv, trackId) else false
    }

    fun getSelectedAudioTrack(): TrackInfo? {
        return trackManager.getSelectedAudioTrack()
    }

    fun getSelectedSubtitleTrack(): TrackInfo? {
        return trackManager.getSelectedSubtitleTrack()
    }

    override fun getChapters(): List<ChapterNode> {
        return chapters
    }

    override fun getCurrentChapter(): ChapterNode? {
        return chapters.find { it.index == currentChapterIndex }
    }

    override fun setOnChapterChangeListener(listener: OnChapterChangeListener?) {
        chapterChangeListener = listener
        listener?.onChaptersLoaded(chapters)
        listener?.onCurrentChapterChanged(getCurrentChapter())
    }

    fun refreshObservedState() {
        if (!isMpvInitialized || isNativeDestroyed) return
        try {
            trackManager.updateCurrentTracks(mpv)
            notifyMediaTracksChanged()
            updateCurrentChapterByPosition(currentPosition)
            mpv.getPropertyNode("track-list")?.let {
                trackManager.updateFromMPVNode(it)
                trackManager.updateCurrentTracks(mpv)
                notifyMediaTracksChanged()
            }
            mpv.getPropertyNode("chapter-list")?.let {
                chapters = parseChapters(it)
                updateCurrentChapterByPosition(currentPosition)
                chapterChangeListener?.onChaptersLoaded(chapters)
            }
            lastEventLabel = "manual_refresh"
        } catch (e: Exception) {
            L.e("Error refreshing observed state: ${e.message}")
        }
    }

    override fun seekToChapter(index: Int): Boolean {
        val chapter = chapters.find { it.index == index } ?: return false
        seekTo(chapter.startTimeMs)
        currentChapterIndex = chapter.index
        chapterChangeListener?.onCurrentChapterChanged(chapter)
        return true
    }

    override fun seekToNextChapter(): Boolean {
        val nextChapter = chapters.firstOrNull { it.index > currentChapterIndex }
            ?: chapters.firstOrNull { it.startTimeMs > currentPosition }
            ?: return false
        return seekToChapter(nextChapter.index)
    }

    override fun seekToPreviousChapter(): Boolean {
        val position = currentPosition
        val previousChapter = chapters
            .filter { it.startTimeMs < position - 1000 }
            .maxByOrNull { it.startTimeMs }
            ?: chapters.firstOrNull()
            ?: return false
        return seekToChapter(previousChapter.index)
    }

    private fun clearChapterState() {
        chapters = emptyList()
        currentChapterIndex = -1
    }

    private fun parseChapters(node: MPVNode): List<ChapterNode> {
        return try {
            val jsonArray = JSONArray(node.toJson())
            val result = mutableListOf<ChapterNode>()
            for (i in 0 until jsonArray.length()) {
                val item = jsonArray.optJSONObject(i) ?: continue
                val startMs = ((item.optDouble("time", -1.0)) * 1000).toLong()
                if (startMs < 0) continue
                val title = item.optString("title").ifBlank { "Chapter ${i + 1}" }
                val language = item.optString("language").takeIf { it.isNotBlank() }
                result.add(ChapterNode(i, title, startMs, null, language))
            }
            result.sortBy { it.startTimeMs }
            result.mapIndexed { idx, chapter ->
                val endTimeMs = result.getOrNull(idx + 1)?.startTimeMs
                ChapterNode(idx, chapter.title, chapter.startTimeMs, endTimeMs, chapter.language)
            }
        } catch (e: Exception) {
            L.e("Error parsing chapter-list: ${e.message}")
            emptyList()
        }
    }

    private fun dispatchChaptersLoaded(newChapters: List<ChapterNode>) {
        chapters = newChapters
        if (chapters.isEmpty()) {
            currentChapterIndex = -1
            chapterChangeListener?.onChaptersLoaded(chapters)
            chapterChangeListener?.onCurrentChapterChanged(null)
            return
        }
        updateCurrentChapterByPosition(currentPosition)
        chapterChangeListener?.onChaptersLoaded(chapters)
        playerScopeMain.launch {
            if (isReleasing || isReleased || isNativeDestroyed) return@launch
            mPlayerEventListener?.onInfo(MEDIA_INFO_CHAPTERS_LOADED, chapters.size)
            mPlayerEventListener?.onChaptersLoaded(chapters)
        }
    }

    private fun updateCurrentChapterByPosition(positionMs: Long) {
        if (chapters.isEmpty()) {
            currentChapterIndex = -1
            return
        }
        val oldChapter = getCurrentChapter()
        currentChapterIndex = chapters.indexOfLast { it.startTimeMs <= positionMs }
            .takeIf { it >= 0 }
            ?: 0
        val newChapter = getCurrentChapter()
        if (oldChapter != newChapter) {
            chapterChangeListener?.onCurrentChapterChanged(newChapter)
        }
    }

    override fun getMediaTracks(): MediaTrackSnapshot {
        // MPV exposes the current selected id, not Exo-style explicit disabled overrides. Treat
        // "tracks exist but no selected track" as the common disabled state for the panel.
        val audioDisabled = trackManager.getSelectedAudioTrack() == null && trackManager.audioTracks.isNotEmpty()
        val subtitleDisabled = trackManager.getSelectedSubtitleTrack() == null && trackManager.subtitleTracks.isNotEmpty()
        val videoDisabled = trackManager.getSelectedVideoTrack() == null && trackManager.videoTracks.isNotEmpty()
        return MediaTrackSnapshot(
            videoTracks = trackManager.videoTracks.map { it.toMediaTrack() },
            audioTracks = trackManager.audioTracks.map { it.toMediaTrack() },
            subtitleTracks = trackManager.subtitleTracks.map { it.toMediaTrack() },
            disabledTypes = buildSet {
                if (videoDisabled) add(MediaTrackType.VIDEO)
                if (audioDisabled) add(MediaTrackType.AUDIO)
                if (subtitleDisabled) add(MediaTrackType.SUBTITLE)
            }
        )
    }

    override fun setOnMediaTracksChangedListener(listener: OnMediaTracksChangedListener?) {
        mediaTracksChangedListener = listener
        listener?.onMediaTracksChanged(getMediaTracks())
    }

    override fun selectTrack(key: MediaTrackKey): Boolean {
        // MediaTrackKey.id stores MPV's native numeric track id, not the adapter list position.
        if (key.backend != BACKEND_MPV) return false
        val trackId = key.id.toIntOrNull() ?: return false
        return when (key.type) {
            MediaTrackType.VIDEO -> selectVideoTrack(trackId)
            MediaTrackType.AUDIO -> selectAudioTrack(trackId)
            MediaTrackType.SUBTITLE -> selectSubtitleTrack(trackId)
            MediaTrackType.UNKNOWN -> false
        }
    }

    override fun disableTrack(type: MediaTrackType): Boolean {
        if (!isMpvInitialized || isNativeDestroyed) return false
        return try {
            when (type) {
                MediaTrackType.VIDEO -> mpv.setPropertyString("vid", "no")
                MediaTrackType.AUDIO -> mpv.setPropertyString("aid", "no")
                MediaTrackType.SUBTITLE -> mpv.setPropertyString("sid", "no")
                MediaTrackType.UNKNOWN -> return false
            }
            trackManager.updateCurrentTracks(mpv)
            notifyMediaTracksChanged()
            true
        } catch (e: Exception) {
            L.e("MPV disable track failed: ${e.message}")
            false
        }
    }

    override fun clearTrackOverride(type: MediaTrackType): Boolean {
        if (!isMpvInitialized || isNativeDestroyed) return false
        return try {
            when (type) {
                MediaTrackType.VIDEO -> mpv.setPropertyString("vid", "auto")
                MediaTrackType.AUDIO -> mpv.setPropertyString("aid", "auto")
                MediaTrackType.SUBTITLE -> mpv.setPropertyString("sid", "auto")
                MediaTrackType.UNKNOWN -> return false
            }
            trackManager.updateCurrentTracks(mpv)
            notifyMediaTracksChanged()
            true
        } catch (e: Exception) {
            L.e("MPV clear track override failed: ${e.message}")
            false
        }
    }

    override fun setPreferredLanguages(audioLanguages: List<String>, subtitleLanguages: List<String>): Boolean {
        if (!isMpvInitialized || isNativeDestroyed) return false
        audioLanguages.joinToString(",").takeIf { it.isNotBlank() }?.let { mpv.setOptionString("alang", it) }
        subtitleLanguages.joinToString(",").takeIf { it.isNotBlank() }?.let { mpv.setOptionString("slang", it) }
        return true
    }

    override fun addExternalTrack(request: ExternalTrackRequest): Boolean {
        val isSmb = request.uri.scheme.equals("smb", ignoreCase = true)
        if (isSmb) {
            L.w("MPV external SMB track requires asynchronous registration")
            return false
        }
        return addExternalTrackPrepared(request, null)
    }

    override fun addExternalTrackAsync(
        request: ExternalTrackRequest,
        callback: (Boolean) -> Unit,
    ) {
        val isSmb = request.uri.scheme.equals("smb", ignoreCase = true)
        if (!isSmb) {
            callback(addExternalTrack(request))
            return
        }
        if (isReleased || isReleasing || isNativeDestroyed) {
            callback(false)
            return
        }

        val generation = mediaGeneration
        playerScopeIO.launch {
            var externalSource: SmbExternalTrackSource.Resolved? = null
            var handedOff = false
            val success = try {
                externalSource = SmbExternalTrackSource.open(request.uri.toString(), request.headers)
                withContext(Dispatchers.Main) {
                    // 切源后才完成的注册必须丢弃，否则字幕会挂到新视频上。
                    if (isReleased || isReleasing || isNativeDestroyed || !isMpvInitialized ||
                        generation != mediaGeneration
                    ) {
                        false
                    } else {
                        handedOff = true
                        addExternalTrackPrepared(request, externalSource)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                L.w("MPV external SMB track registration failed: ${error.javaClass.simpleName}")
                false
            } finally {
                if (!handedOff) {
                    externalSource?.let { releaseBridgeStream(it.streamId) }
                }
            }
            withContext(Dispatchers.Main) { callback(success) }
        }
    }

    private fun addExternalTrackPrepared(
        request: ExternalTrackRequest,
        externalSource: SmbExternalTrackSource.Resolved?,
    ): Boolean {
        if (!isMpvInitialized || isNativeDestroyed) return false
        val isSmb = request.uri.scheme.equals("smb", ignoreCase = true)
        L.d("MPV external track add type=${request.type} bridge=$isSmb")
        // WebDAV 等远程字幕会先缓存成本地文件，file:// 轨道不需要也用不上 headers；
        // 只有 http(s) 远程轨道才存在 headers 无法透传的问题。
        val isRemoteHttp = request.uri.scheme.equals("http", ignoreCase = true) ||
            request.uri.scheme.equals("https", ignoreCase = true)
        if (!isSmb && isRemoteHttp && request.headers.isNotEmpty()) {
            L.w("MPV external track headers are not supported")
            return false
        }
        val path = externalSource?.url ?: if (request.uri.scheme == null || request.uri.scheme == "file") {
            request.uri.path ?: request.uri.toString()
        } else {
            request.uri.toString()
        }
        externalSource?.let { externalBridgeStreams.track(it.url, it.streamId) }
        val flags = if (request.selectAfterAdd) "select" else "auto"
        val success = when (request.type) {
            MediaTrackType.AUDIO -> trackManager.addExternalAudio(mpv, path, flags, request.title, request.language)
            MediaTrackType.SUBTITLE -> trackManager.addExternalSubtitle(mpv, path, flags, request.title, request.language)
            else -> false
        }
        if (!success) releaseExternalBridgeStream(path)
        if (success) refreshObservedState()
        return success
    }

    override fun removeExternalTrack(key: MediaTrackKey): Boolean {
        if (key.backend != BACKEND_MPV || !isMpvInitialized || isNativeDestroyed) return false
        val trackId = key.id.toIntOrNull() ?: return false
        val type = when (key.type) {
            MediaTrackType.VIDEO -> TrackType.VIDEO
            MediaTrackType.AUDIO -> TrackType.AUDIO
            MediaTrackType.SUBTITLE -> TrackType.SUBTITLE
            MediaTrackType.UNKNOWN -> return false
        }
        val track = when (key.type) {
            MediaTrackType.VIDEO -> trackManager.videoTracks
            MediaTrackType.AUDIO -> trackManager.audioTracks
            MediaTrackType.SUBTITLE -> trackManager.subtitleTracks
            MediaTrackType.UNKNOWN -> emptyList()
        }.firstOrNull { it.id == trackId }
        val success = trackManager.removeTrack(mpv, trackId, type)
        if (success) {
            releaseExternalBridgeStream(track?.filePath)
            notifyMediaTracksChanged()
        }
        return success
    }

    override fun createMediaInfoProvider(): MediaInfoProvider {
        return MpvMediaInfoProvider(this)
    }

    override fun getMediaInfoProviderName(): String {
        return "MPV"
    }

    override fun getPlayerCapabilities(): PlayerCapabilities {
        return PlayerCapabilities(
            canListTracks = true,
            canSelectVideoTrack = true,
            canSelectAudioTrack = true,
            canSelectSubtitleTrack = true,
            canDisableAudio = true,
            canDisableSubtitle = true,
            canAddExternalAudio = true,
            canAddExternalSubtitle = true,
            canProvideSubtitleCues = false,
            canRenderSubtitleInternally = true,
            canProvideChapters = true,
            canProvideMediaInfo = true,
            maxPlaybackSpeed = 4f,
            maxLongPressSpeed = 4f,
            requiresSurfaceRenderView = true,
            supportsScreenshot = true
        )
    }

    /**
     * MPV 自带 OSD/libass 字幕渲染，不经过 SubtitleView；竖屏短视频的字幕几何需换算成 MPV 选项。
     *
     * MPV 的 `sub-font-size` / `sub-margin-*` 以缩放像素计：窗口高度 720 为基准，
     * 且纯文本字幕样式按 0.75 倍字号渲染，因此实际像素/单位 = 宿主高度 / 960。
     * `sub-pos` 为宿主高度百分比，`sub-margin-y=0` 时字幕块底边落在 `sub-pos% × 宿主高度`。
     */
    override fun applySubtitleLayout(layout: SubtitleLayoutSpec) {
        if (isReleasing || isReleased || isNativeDestroyed || !isMpvInitialized) return
        if (layout.hostWidthPx <= 0 || layout.hostHeightPx <= 0 || layout.fontSizePx <= 0f) return
        val scale = layout.hostHeightPx / 960f
        if (scale <= 0f) return
        val fontSizeUnits = layout.fontSizePx / scale
        val sideMarginPx = ((layout.hostWidthPx - layout.captionBoxWidthPx) / 2f).coerceAtLeast(0f)
        // sub-margin-x / sub-margin-y 只接受整数缩放像素（小数会被 MPV 拒绝）。
        val marginXUnits = (sideMarginPx / scale).roundToInt().coerceAtLeast(0)
        val subPosPercent = (layout.captionBottomPx / layout.hostHeightPx * 100f).coerceIn(0f, 100f)
        val applied = AppliedSubtitleLayout(
            baseFontSizePx = layout.fontSizePx,
            minFontSizePx = layout.minFontSizePx.coerceIn(0.01f, layout.fontSizePx),
            captionBoxWidthPx = layout.captionBoxWidthPx,
            maxLines = layout.maxLines.coerceAtLeast(1),
            baseFontUnits = fontSizeUnits
        )
        val currentText = runCatching { mpv.getPropertyString("sub-text") }.getOrNull().orEmpty()
        val shrinkFactor = computeSubtitleShrinkFactor(currentText, applied)
        val effectiveFontUnits = fontSizeUnits * shrinkFactor
        try {
            if (savedSubtitleOptions == null) {
                savedSubtitleOptions = SavedSubtitleOptions(
                    fontSize = runCatching { mpv.getPropertyString("sub-font-size") }.getOrNull(),
                    pos = runCatching { mpv.getPropertyString("sub-pos") }.getOrNull(),
                    marginX = runCatching { mpv.getPropertyString("sub-margin-x") }.getOrNull(),
                    marginY = runCatching { mpv.getPropertyString("sub-margin-y") }.getOrNull(),
                )
            }
            activeSubtitleLayout = applied
            lastObservedSubtitleText = currentText
            writeSubtitleFontSize(effectiveFontUnits)
            mpv.setPropertyString("sub-margin-x", marginXUnits.toString())
            mpv.setPropertyString("sub-margin-y", "0")
            mpv.setPropertyString("sub-pos", formatMpvDecimal(subPosPercent))
            Log.d(
                "MpvMediaPlayer",
                "applySubtitleLayout host=${layout.hostWidthPx}x${layout.hostHeightPx}",
                "fontSizePx=${layout.fontSizePx} fontSizeUnits=$fontSizeUnits",
                "marginXUnits=$marginXUnits subPos=$subPosPercent",
                "maxLines=${layout.maxLines} minFontPx=${applied.minFontSizePx}",
                "shrinkFactor=$shrinkFactor effectiveUnits=$effectiveFontUnits",
                "saved=${savedSubtitleOptions}"
            )
        } catch (e: Exception) {
            L.e("MpvMediaPlayer applySubtitleLayout failed: ${e.message}")
        }
    }

    override fun clearSubtitleLayout() {
        val saved = savedSubtitleOptions ?: return
        savedSubtitleOptions = null
        activeSubtitleLayout = null
        lastObservedSubtitleText = ""
        lastAppliedSubtitleFontSize = null
        if (isReleasing || isReleased || isNativeDestroyed || !isMpvInitialized) return
        try {
            restoreSubtitleOption("sub-font-size", saved.fontSize)
            restoreSubtitleOption("sub-pos", saved.pos)
            restoreSubtitleOption("sub-margin-x", saved.marginX)
            restoreSubtitleOption("sub-margin-y", saved.marginY)
            Log.d("MpvMediaPlayer", "clearSubtitleLayout restored=$saved")
        } catch (e: Exception) {
            L.e("MpvMediaPlayer clearSubtitleLayout failed: ${e.message}")
        }
    }

    /** MPV 内部 OSD 不支持按 cue 自动压缩；监听当前字幕文本，按同一行宽规则动态收缩字号。 */
    private fun onSubtitleTextChanged(text: String) {
        lastObservedSubtitleText = text
        val layout = activeSubtitleLayout ?: return
        if (isReleasing || isReleased || isNativeDestroyed || !isMpvInitialized) return
        val factor = computeSubtitleShrinkFactor(text, layout)
        try {
            writeSubtitleFontSize(layout.baseFontUnits * factor)
            Log.d(
                "MpvMediaPlayer",
                "subtitleTextShrink len=${text.length} factor=$factor",
                "fontSizeUnits=${layout.baseFontUnits * factor} text=${text.take(24)}"
            )
        } catch (e: Exception) {
            L.e("MpvMediaPlayer subtitleTextShrink failed: ${e.message}")
        }
    }

    /**
     * 与 SubtitleView 的“先换行、超过最大行数再缩到下限”规则保持一致：
     * 按原始字号最多排 [AppliedSubtitleLayout.maxLines] 行，放不下则二分查找最小缩放倍率。
     */
    private fun computeSubtitleShrinkFactor(text: String, layout: AppliedSubtitleLayout): Float {
        if (layout.maxLines <= 1 || text.isEmpty()) return 1f
        val minFactor = (layout.minFontSizePx / layout.baseFontSizePx).coerceIn(0.05f, 1f)
        if (minFactor >= 1f) return 1f
        val paint = subtitleShrinkPaint
        fun fits(factor: Float): Boolean {
            val trialSize = layout.baseFontSizePx * factor
            if (trialSize <= 0f) return false
            paint.textSize = trialSize
            val contentWidth = layout.captionBoxWidthPx - 2f * (trialSize * 0.125f + 0.5f)
            if (contentWidth <= 0f) return false
            var lines = 0
            for (paragraph in text.replace("\r", "").split('\n')) {
                if (paragraph.isEmpty()) {
                    lines++
                    if (lines > layout.maxLines) return false
                    continue
                }
                var start = 0
                while (start < paragraph.length) {
                    val count = paint.breakText(
                        paragraph, start, paragraph.length, true, contentWidth, null
                    )
                    if (count <= 0) return false
                    start += count
                    lines++
                    if (lines > layout.maxLines) return false
                }
            }
            return lines <= layout.maxLines
        }
        if (fits(1f)) return 1f
        if (!fits(minFactor)) return minFactor
        var low = minFactor
        var high = 1f
        repeat(8) {
            val mid = (low + high) / 2f
            if (fits(mid)) low = mid else high = mid
        }
        return low
    }

    /** 仅在字号实际变化时写 `sub-font-size`，避免字幕高频刷新时反复触发 libass 重排。 */
    private fun writeSubtitleFontSize(units: Float) {
        val formatted = formatMpvDecimal(units)
        if (formatted == lastAppliedSubtitleFontSize) return
        mpv.setPropertyString("sub-font-size", formatted)
        lastAppliedSubtitleFontSize = formatted
    }

    private fun restoreSubtitleOption(name: String, value: String?) {
        if (value.isNullOrBlank()) return
        mpv.setPropertyString(name, value)
    }

    private fun formatMpvDecimal(value: Float): String =
        java.util.Locale.US.let { locale -> String.format(locale, "%.3f", value) }

    private fun notifyMediaTracksChanged() {
        playerScopeMain.launch {
            mediaTracksChangedListener?.onMediaTracksChanged(getMediaTracks())
        }
    }

    private fun TrackInfo.toMediaTrack(): MediaTrack {
        val type = this.type.toMediaTrackType()
        return MediaTrack(
            key = MediaTrackKey(
                type = type,
                id = id.toString(),
                // Duplicated for callers that still inspect the common index fields; MPV selection
                // always interprets this value as the native track id.
                groupIndex = id,
                trackIndex = id,
                backend = BACKEND_MPV
            ),
            title = displayName,
            language = lang,
            codec = codec,
            isSelected = isSelected,
            isDefault = isDefault,
            isExternal = isExternal,
            isSupported = true,
            source = if (isExternal) MediaTrackSource.EXTERNAL else MediaTrackSource.EMBEDDED,
            filePath = filePath
        )
    }

    private fun TrackType.toMediaTrackType(): MediaTrackType {
        return when (this) {
            TrackType.VIDEO -> MediaTrackType.VIDEO
            TrackType.AUDIO -> MediaTrackType.AUDIO
            TrackType.SUBTITLE -> MediaTrackType.SUBTITLE
        }
    }

    private fun ensurePlayerScopes() {
        if (!playerSupervisorJob.isActive) {
            playerSupervisorJob = SupervisorJob()
            playerScopeMain = CoroutineScope(Dispatchers.Main + playerSupervisorJob)
            playerScopeIO = CoroutineScope(Dispatchers.IO + playerSupervisorJob)
        }
    }

    fun getVoState(): String {
        return if (isMpvInitialized && !isNativeDestroyed) {
            mpv.getPropertyString("vo") ?: voInUse
        } else {
            voInUse
        }
    }

    private data class EndFileInfo(
        val reason: String,
        val error: String,
    )

    private fun parseEndFileInfo(data: MPVNode): EndFileInfo {
        return try {
            val json = JSONObject(data.toJson())
            EndFileInfo(
                reason = json.optString("reason").ifBlank { "unknown" },
                error = json.opt("file_error")?.toString()?.takeIf { it.isNotBlank() }
                    ?: json.opt("error")?.toString()?.takeIf { it.isNotBlank() }
                    ?: ""
            )
        } catch (e: Exception) {
            val raw = data.toString()
            EndFileInfo(
                reason = raw,
                error = ""
            )
        }
    }

    private fun initialize() {
        if (isReleasing || isReleased || isNativeDestroyed) return
        ensurePlayerScopes()
        logD("MPV initialize", isMpvInitialized)
        try {
            if (isMpvInitialized.not()) {

                mpv.create(appContext)
                hasNativeCreated = true
            }

            /* set normal options (user-supplied config can override) */
            mpv.setOptionString("config", "yes")
            mpv.setOptionString("config-dir", configDir)
            for (opt in arrayOf("gpu-shader-cache-dir", "icc-cache-dir")) {
                mpv.setOptionString(opt, cacheDir)
            }

            // 设置初始化选项（必须在mpv.init()之前）
            setInitOptions()

            if (isMpvInitialized.not()) {

                mpv.init()
            }
            
            // 设置运行时选项（在mpv.init()之后）
            setRuntimeOptions()

            /* set hardcoded options */
            mpv.setOptionString("force-window", "no")
            // Keep the embedded player alive after EOF so replay can reuse the instance.
            mpv.setOptionString("idle", "yes")

            mpv.removeObserver(this)
            mpv.addObserver(this)
            isReleasing = false
            isReleased = false
            isNativeDestroyed = false
            needsReinitialize = false
            isMpvInitialized = true
            // 开始监听属性变化
            observeProperties()
        } catch (e: Exception) {
            isMpvInitialized = false
            needsReinitialize = true
            if (!hasNativeCreated) {
                isNativeDestroyed = true
            }
            L.e("MPV initialize failed: ${e.message}")
        }
    }

    private fun ensureInitializedForPlayback() {
        if (isReleasing || isReleased || isNativeDestroyed) return
        if (!isMpvInitialized || needsReinitialize) {
            initialize()
        }
    }

    private fun detachSurfaceIfNeeded() {
        if (!hasNativeCreated || !isMpvInitialized || !hasAttachedSurface) return
        try {
            SurfaceRenderTrace.d("MpvMediaPlayer", "detachSurface hasNativeCreated=$hasNativeCreated initialized=$isMpvInitialized")
            mpv.detachSurface()
        } catch (e: Exception) {
            L.e("MPV detachSurface failed: ${e.message}")
            SurfaceRenderTrace.e("MpvMediaPlayer", "detachSurface failed: ${e.message}")
        } finally {
            hasAttachedSurface = false
        }
    }

    private fun safeRemoveObserver() {
        if (!hasNativeCreated || isNativeDestroyed) return
        try {
            mpv.removeObserver(this)
        } catch (e: Exception) {
            L.e("MPV removeObserver failed: ${e.message}")
        }
    }

    private fun safeStop() {
        if (!isMpvInitialized || isNativeDestroyed) return
        try {
            mpv.command("stop")
        } catch (e: Exception) {
            L.e("MPV stop failed: ${e.message}")
        }
    }

    private fun safeSetVoNull() {
        if (!isMpvInitialized || isNativeDestroyed) return
        try {
            mpv.setOptionString("vo", "null")
        } catch (e: Exception) {
            L.e("MPV set vo=null failed: ${e.message}")
        }
    }

    private fun safeDestroyNative() {
        if (!hasNativeCreated || isNativeDestroyed) {
            isNativeDestroyed = true
            return
        }
        try {
            mpv.destroy()
        } catch (e: Exception) {
            L.e("MPV destroy failed: ${e.message}")
        } finally {
            hasNativeCreated = false
            isNativeDestroyed = true
        }
    }

    private fun releaseBridgeStream(streamId: String?) {
        streamId?.let(SmbHttpBridge::release)
    }

    private fun releaseActiveBridgeStream() {
        val streamId = activeBridgeStreamId
        activeBridgeStreamId = null
        releaseBridgeStream(streamId)
    }

    private fun releaseExternalBridgeStream(path: String?) {
        externalBridgeStreams.releasePath(path)
    }

    private fun releaseExternalBridgeStreams() {
        val count = externalBridgeStreams.releaseAll()
        if (count > 0) L.d("SMB_BRIDGE release external tracks=$count")
    }

    private fun releaseBridgeSources() {
        val pending = pendingBridgeStreamId
        pendingBridgeStreamId = null
        releaseBridgeStream(pending)
        releaseActiveBridgeStream()
        releaseExternalBridgeStreams()
    }

    private fun preparePlaybackRequest(path: String, headers: Map<String, String>?) {
        if (isReleasing || isReleased || isNativeDestroyed) return
        releaseExternalBridgeStreams()
        val bridgeStreamId = SmbHttpBridge.streamIdFromUrl(path)
        if (pendingBridgeStreamId != null && pendingBridgeStreamId != bridgeStreamId) {
            releaseBridgeStream(pendingBridgeStreamId)
        }
        if (activeBridgeStreamId != null && activeBridgeStreamId != bridgeStreamId) {
            releaseActiveBridgeStream()
        }
        pendingBridgeStreamId = bridgeStreamId
        pendingPath = path
        pendingHeaders = headers?.toMap()

        safeStop()
        if (isMpvInitialized && !isNativeDestroyed) {
            mpv.setPropertyBoolean("pause", false)
        }

        psc.clear()
        lastDisplayWidth = 0
        lastDisplayHeight = 0
        trackManager.clear()
        clearChapterState()

        mMediaSourceHelper.setHeaders(mpv, headers?.toMutableMap() ?: mutableMapOf())

        mIsPreparing = true
        playbackHasStarted = false
        preparedNotified = false
        firstFrameNotified = false
        mainHandler.removeCallbacks(bufferingWatchdog)
        seekingBuffering = false
        cacheBuffering = false
        bufferingReported = false
    }

    private fun flushPendingLoadIfReady() {
        if (isReleasing || isReleased || isNativeDestroyed) return
        val path = pendingPath ?: return
        if (!isMpvInitialized || isNativeDestroyed || (!hasAttachedSurface && !audioOnlyMode)) {
            // 前台初始起播仍等待 Surface；只有明确 detach 到后台音频模式才允许无 Surface 换源。
            L.d("Defer loadfile until surface ready, path=$path attached=$hasAttachedSurface audioOnly=$audioOnlyMode")
            SurfaceRenderTrace.d("MpvMediaPlayer", "defer loadfile initialized=$isMpvInitialized nativeDestroyed=$isNativeDestroyed attached=$hasAttachedSurface audioOnly=$audioOnlyMode path=$path")
            return
        }
        if (nativeLoadActive) {
            // stop 与 loadfile 之间的 END_FILE 是旧文件事件，必须等它到达再装载新文件，
            // 否则旧 END_FILE 会把新文件的 mIsPreparing 清掉。
            L.d("Defer loadfile until previous END_FILE, path=$path")
            SurfaceRenderTrace.d("MpvMediaPlayer", "defer loadfile until previous END_FILE path=$path")
            return
        }

        pendingPath = null
        val headers = pendingHeaders
        pendingHeaders = null
        activeBridgeStreamId = pendingBridgeStreamId
        pendingBridgeStreamId = null
        mMediaSourceHelper.setHeaders(mpv, headers?.toMutableMap() ?: mutableMapOf())

        try {
            L.d("Flush deferred loadfile: $path")
            SurfaceRenderTrace.d("MpvMediaPlayer", "flush loadfile path=$path headers=${headers?.size ?: 0} audioOnly=$audioOnlyMode")
            if (audioOnlyMode) {
                safeSetVoNull()
                mpv.setOptionString("force-window", "no")
            }
            nativeLoadActive = true
            mpv.command("loadfile", path, "replace")
            // D1: 切换源后恢复视频轨，mpv 会自动选轨并渲染新首帧
            if (videoSuppressedForSwitch) {
                videoSuppressedForSwitch = false
                try {
                    mpv.setPropertyString("vid", "auto")
                    SurfaceRenderTrace.d("MpvMediaPlayer", "restoreVideoForSwitch vid=auto")
                } catch (e: Exception) {
                    L.e("MPV restoreVideoForSwitch failed: ${e.message}")
                }
            }
        } catch (e: Exception) {
            nativeLoadActive = false
            L.e("Error loading file: ${e.javaClass.simpleName}")
            SurfaceRenderTrace.e("MpvMediaPlayer", "loadfile failed: ${e.javaClass.simpleName}")
            releaseActiveBridgeStream()
            if (!isReleasing && !isReleased && !isNativeDestroyed) {
                mPlayerEventListener?.onError()
            }
            mIsPreparing = false
        }
    }

    override fun setDataSource(path: String?, headers: Map<String, String>?) {
        if (isReleasing || isReleased || isNativeDestroyed) return
        // 新来源请求即视为切源：让仍在打开 SMB 的字幕/音轨异步注册失效。
        mediaGeneration++
        val bridgeStreamId = SmbHttpBridge.streamIdFromUrl(path)
        Log.d(this, "setDataSource", "bridge=${bridgeStreamId != null}", "pathLength=${path?.length ?: 0}")
        if (path.isNullOrBlank()) {
            currentPath = ""
            releaseBridgeSources()
            return
        }
        if (bridgeStreamId != null && !SmbHttpBridge.contains(bridgeStreamId)) {
            L.e("SMB bridge stream is no longer registered")
            mPlayerEventListener?.onError()
            return
        }
        currentPath = path
        ensureInitializedForPlayback()
        if (!isMpvInitialized || isNativeDestroyed) {
            releaseBridgeStream(bridgeStreamId)
            return
        }
        preparePlaybackRequest(path, if (bridgeStreamId == null) headers else emptyMap())
        flushPendingLoadIfReady()
    }

    override fun setDataSource(fd: AssetFileDescriptor) {
        // 暂时不支持AssetFileDescriptor
        L.w("AssetFileDescriptor not supported")
    }

    override fun start() {
        if (isReleasing || isReleased || isNativeDestroyed) return
        logD("MPV start", isMpvInitialized)
        ensureInitializedForPlayback()
        if (isMpvInitialized && !isNativeDestroyed) {
            mpv.setPropertyBoolean("pause", false)
        }
    }

    override fun pause() {
        logD("MPV pause", isMpvInitialized)
        if (isMpvInitialized && !isNativeDestroyed) {
            mpv.setPropertyBoolean("pause", true)
        }
    }

    override fun stop() {
        logD("MPV stop", isMpvInitialized)
        playbackHasStarted = false
        safeStop()
    }

    override fun prepareAsync() {
        if (isReleasing || isReleased || isNativeDestroyed) return
        logD("MPV prepareAsync")
        mIsPreparing = true
        // MPV会自动准备，这里主要是标记状态
    }

    override fun reset() {
        if (isReleasing || isReleased || isNativeDestroyed) return
        logD("MPV reset", isMpvInitialized)
        playbackHasStarted = false
        pendingPath = null
        pendingHeaders = null
        releaseBridgeSources()
        if (isMpvInitialized && !isNativeDestroyed) {
            safeStop()
            // 不设置vo = "null"，保持当前vo设置，避免重新播放时无画面
        }
        mIsPreparing = false
        preparedNotified = false
        firstFrameNotified = false
        mainHandler.removeCallbacks(bufferingWatchdog)
        seekingBuffering = false
        cacheBuffering = false
        bufferingReported = false
        // 清空状态缓存
        psc.clear()
        lastDisplayWidth = 0
        lastDisplayHeight = 0
        trackManager.clear()
        clearChapterState()
    }

    override fun isPlaying(): Boolean {
        return if (isMpvInitialized && !isNativeDestroyed) {
            playbackHasStarted && mpv.getPropertyBoolean("pause")?.not() == true
        } else {
            false
        }
    }

    override fun seekTo(time: Long) {
        if (isMpvInitialized && !isNativeDestroyed) {
            L.d("seek to $time pos ${mpv.getPropertyDouble("time-pos")} duration ${mpv.getPropertyDouble("duration/full")}")
            mpv.setPropertyDouble("time-pos", time / 1000.0)
        }
    }

    override fun release() {
        logD("MPV release", isMpvInitialized)
        if (isReleased && isNativeDestroyed) return
        if (isReleasing) return
        isReleasing = true
        mIsPreparing = false
        playbackHasStarted = false
        nativeLoadActive = false
        currentPath = ""
        pendingPath = null
        pendingHeaders = null
        releaseBridgeSources()

        try {
            safeRemoveObserver()
            mPlayerEventListener = null
            playerSupervisorJob.cancel()
            safeStop()
            safeSetVoNull()
            detachSurfaceIfNeeded()
            safeDestroyNative()
        } finally {
            isMpvInitialized = false
            needsReinitialize = true
            hasAttachedSurface = false
            audioOnlyMode = false
            holder = null

            psc.clear()
            lastDisplayWidth = 0
            lastDisplayHeight = 0
            trackManager.clear()
            clearChapterState()
            mMediaSourceHelper.release()

            isReleased = true
            isReleasing = false
        }

        L.d("MPV player released")
    }

    fun destroy() {
        release()
    }

    override fun getCurrentPosition(): Long {
        return if (isMpvInitialized && !isNativeDestroyed) {
            val pos = mpv.getPropertyDouble("time-pos")
            if (pos != null) {
                (pos * 1000.0).toLong()
            } else {
                0L
            }
        } else {
            0L
        }
    }

    override fun getDuration(): Long {
        if (!isMpvInitialized || isNativeDestroyed) return 0L
        
        try {
            // 优先使用 duration/full 获取更准确的时长
            val durationFull = mpv.getPropertyDouble("duration/full")
            if (durationFull != null) {
                return (durationFull * 1000).toLong() // 转换为毫秒
            }
            // ... 其他备用方法
        } catch (e: Exception) {
            L.e("Error getting duration: ${e.message}")
        }
        
        return 0L
    }

    override fun getBufferedPercentage(): Int {
        if (!isMpvInitialized || isNativeDestroyed) return 0
        
        try {
            // 尝试获取缓冲百分比
            val buffered = mpv.getPropertyInt("cache-buffering-state")
            if (buffered != null) {
                return buffered
            }
            
            // 备用方案：通过已缓冲时间计算
            val cacheTime = mpv.getPropertyInt("demuxer-cache-time") ?: 0
            val duration = getDuration()
            return if (duration > 0L) {
                (cacheTime * 100 / duration).coerceIn(0, 100)
            } else {
                0
            }.toInt()
        } catch (e: Exception) {
            L.e("Error getting buffered percentage: ${e.message}")
            return 0
        }
    }

    override fun setSurface(surface: Surface?) {
        if (surface == null) {
            // Java 调用 setSurface(null) 是后台交接的合法契约；不能触发 Kotlin 非空参数 NPE。
            setDisplay(null)
            return
        }
        attachSurfaceInternal(surface, surfaceWidth = 0, surfaceHeight = 0)
    }

    /**
     * MPV 专用 TextureView 路径：带上 Surface 实际几何重新绑定。
     *
     * TextureView 的 SurfaceTexture 缓冲区尺寸跟随 View，而 mpv 的 Android gpu 上下文只在
     * VO/context reconfig 时读取 `android-surface-size`（缺省回退 ANativeWindow 尺寸）。
     * 与 SurfaceView.surfaceChanged 的处理一致：先把新尺寸写给 mpv，再走一次 setSurface
     * （attachSurface + vo + force-window），让 mpv 的 VO 按新几何重建 EGL window surface /
     * swapchain；否则 mpv 继续按旧 surface 尺寸排画面，TextureView 又把 buffer 拉伸到新 View
     * 边界，比例就会错乱。
     *
     * 这是同一播放会话内的尺寸重配，不走 setDisplay(null)（那会把 audioOnlyMode 置 true、
     * 清 vo 并允许无 Surface loadfile），避免瞬间进入后台音频态。
     */
    fun setSurfaceSized(surface: Surface, width: Int, height: Int) {
        if (width <= 0 || height <= 0) {
            attachSurfaceInternal(surface, surfaceWidth = 0, surfaceHeight = 0)
            return
        }
        attachSurfaceInternal(surface, surfaceWidth = width, surfaceHeight = height)
    }

    private fun attachSurfaceInternal(
        surface: Surface,
        surfaceWidth: Int,
        surfaceHeight: Int
    ) {
        if (isReleasing || isReleased || isNativeDestroyed) return
        Log.d(this, "setSurface", isMpvInitialized)
        SurfaceRenderTrace.d(
            "MpvMediaPlayer",
            "setSurface initialized=$isMpvInitialized released=$isReleased nativeDestroyed=$isNativeDestroyed " +
                "surface=$surface valid=${surface.isValid} size=${surfaceWidth}x$surfaceHeight attached=$hasAttachedSurface"
        )
        ensureInitializedForPlayback()
        if (!isMpvInitialized || isNativeDestroyed) return
        var attached = false
        try {
            // Surface attachment is the last prerequisite for deferred loadfile requests.
            audioOnlyMode = false
            if (surfaceWidth > 0 && surfaceHeight > 0) {
                mpv.setPropertyString("android-surface-size", "${surfaceWidth}x$surfaceHeight")
            }
            mpv.attachSurface(surface)
            attached = true
            hasAttachedSurface = true
            SurfaceRenderTrace.d("MpvMediaPlayer", "attachSurface success size=${surfaceWidth}x$surfaceHeight")
            mpv.setPropertyString("vo", voInUse)
            mpv.setOptionString("force-window", "yes")
            flushPendingLoadIfReady()
        } catch (e: Exception) {
            if (!attached) {
                hasAttachedSurface = false
            }
            L.e("MPV attachSurface failed: ${e.message}")
            SurfaceRenderTrace.e("MpvMediaPlayer", "attachSurface failed: ${e.message}")
        }
    }

    override fun setDisplay(holder: SurfaceHolder?) {
        this.holder = holder
        if (holder == null) {
            SurfaceRenderTrace.d("MpvMediaPlayer", "setDisplay null initialized=$isMpvInitialized attached=$hasAttachedSurface")
            audioOnlyMode = true
            if (isReleasing || isReleased || isNativeDestroyed) return
            if (!isMpvInitialized || isNativeDestroyed) return
            safeSetVoNull()
            try {
                mpv.setOptionString("force-window", "no")
            } catch (e: Exception) {
                L.e("MPV set force-window=no failed: ${e.message}")
            }
            detachSurfaceIfNeeded()
            return
        }

        audioOnlyMode = false
        if (isReleasing || isReleased || isNativeDestroyed) return
        ensureInitializedForPlayback()
        SurfaceRenderTrace.d("MpvMediaPlayer", "setDisplay holder surface=${holder.surface} valid=${holder.surface?.isValid} initialized=$isMpvInitialized attached=$hasAttachedSurface")
        holder.surface?.let {
            setSurface(it)
        }
    }

    override fun setVolume(leftVolume: Float, rightVolume: Float) {
        if (isMpvInitialized && !isNativeDestroyed) {
            try {
                // 计算平均音量 (0.0-1.0) 转换为百分比
                val volume = ((leftVolume + rightVolume) / 2 * 100).toInt()
                mpv.setPropertyInt("volume", volume)
            } catch (e: Exception) {
                L.e("Error setting volume: ${e.message}")
            }
        }
    }

    override fun setLooping(isLooping: Boolean) {
        if (isMpvInitialized && !isNativeDestroyed) {
            mpv.setOptionString("loop-file", if (isLooping) "inf" else "no")
        }
    }

    /**
     * 初始化选项（必须在mpv.init()之前设置）
     */
    private fun setInitOptions() {
        if (isReleasing || isReleased || isNativeDestroyed) return
        mpv.setOptionString("profile", "fast")

        // 本播放器只播直链/本地文件，不接 yt-dlp 的站点解析。
        // 关掉后打开失败不会再串行尝试 yt-dlp / ytdl_x86 / youtube-dl 三个子进程（实测白费 ~0.5s）。
        mpv.setOptionString("ytdl", "no")
        
        // GPU上下文
        mpv.setOptionString("gpu-context", "android")
        mpv.setOptionString("opengl-es", "yes")
        
        // 显示刷新率
        val disp = ContextCompat.getDisplayOrDefault(appContext)
        val refreshRate = disp.mode.refreshRate
        L.d("Display ${disp.displayId} reports FPS of $refreshRate")
        mpv.setOptionString("display-fps-override", refreshRate.toString())
        
        // 缓存与网络：demuxer-max-bytes / cache / network-timeout / 前读秒数统一在 helper 里设置，
        // 避免两处各写一份后互相覆盖（旧实现里 setupCache / setupNetworkSettings 根本没有调用点）。
        mMediaSourceHelper.setupCache(mpv, cacheEnabled = true, cacheSize = cacheSize)
        mMediaSourceHelper.setupNetworkSettings(mpv, timeout = NETWORK_TIMEOUT_SECONDS)

        // 跳过 TLS 证书校验：只影响播放链路（mpv → ffmpeg 的 https），默认关闭。
        // 由「设置 → 内核 → MPV 专属 → 跳过 TLS 证书校验」控制，下一次 init 生效。
        if (isSkipTlsVerifyEnabled()) {
            mpv.setOptionString("tls-verify", "no")
            L.d("MPV tls-verify disabled")
        }

        // MPV 顺序读优化：禁用 ffmpeg mov demuxer 的 interleaved_read，避免 badly-interleaved
        // MP4 over HTTP 触发 seek 风暴。跨模块读 dy-player 写入的 labMpvSequentialRead。
        val mpvSequentialRead = try {
            PreferenceManager.getDefaultSharedPreferences(appContext)
                .getBoolean(SP_KEY_LAB_MPV_SEQUENTIAL_READ, SP_LAB_MPV_SEQUENTIAL_READ_DEFAULT)
        } catch (e: Exception) {
            L.e("Failed to read mpv sequential read preference: ${e.message}")
            SP_LAB_MPV_SEQUENTIAL_READ_DEFAULT
        }
        if (mpvSequentialRead) {
            mpv.setOptionString("demuxer-lavf-o", "interleaved_read=0")
        }
    }
    
    /**
     * 运行时选项（可以在mpv.init()之后设置）
     */
    /**
     * 是否跳过 TLS 证书校验（用户在「内核 → MPV 专属」里打开的开关）。
     *
     * 读不到偏好（首次安装 / 读异常）时返回默认值 false，保持标准校验。
     */
    private fun isSkipTlsVerifyEnabled(): Boolean = try {
        PreferenceManager.getDefaultSharedPreferences(appContext)
            .getBoolean(SP_KEY_LAB_MPV_SKIP_TLS_VERIFY, SP_LAB_MPV_SKIP_TLS_VERIFY_DEFAULT)
    } catch (e: Exception) {
        L.e("Failed to read mpv skip tls preference: ${e.message}")
        SP_LAB_MPV_SKIP_TLS_VERIFY_DEFAULT
    }

    /**
     * 从 SP 同步 vo / hwdec。只在初始化选项时同步一次，之后仍可被 setVo() / setHwdec() 覆盖。
     */
    private fun syncRenderPrefsFromSp() {
        try {
            val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
            prefs.getString(SP_KEY_MPV_VIDEO_OUTPUT, null)
                ?.takeIf { it.isNotBlank() }
                ?.let { voInUse = it }
            prefs.getString(SP_KEY_MPV_HWDEC, null)
                ?.takeIf { it.isNotBlank() }
                ?.let { hwdecMode = it }
        } catch (e: Exception) {
            L.e("Failed to read mpv render preferences: ${e.message}")
        }
    }

    private fun setRuntimeOptions() {
        if (isReleasing || isReleased || isNativeDestroyed) return
        syncRenderPrefsFromSp()
        // 视频输出
        mpv.setOptionString("vo", voInUse)
        
        // 硬件解码（auto支持软解回退）
        mpv.setOptionString("hwdec", hwdecMode)
        mpv.setOptionString("hwdec-codecs", "all")
        
        // 音频输出
        mpv.setOptionString("ao", "audiotrack,opensles")
        
        // 视频同步
        mpv.setOptionString("video-sync", "audio")

        // SurfaceView 保持容器尺寸，画面比例交给 MPV 在 Surface 内自适应。
        mpv.setOptionString("keepaspect", "yes")
        mpv.setOptionString("video-unscaled", "no")
        mpv.setOptionString("panscan", "0")
        
        // 其他优化选项
        mpv.setOptionString("vd-lavc-film-grain", "cpu")
        
        // HDR/色彩空间配置
        setHdrMode(hdrMode)
    }

    override fun setOptions() {
        if (isReleasing || isReleased || isNativeDestroyed) return
        setInitOptions()
        if (isMpvInitialized && !isNativeDestroyed) {
            setRuntimeOptions()
        }
    }

    override fun setSpeed(speed: Float) {
        if (isMpvInitialized && !isNativeDestroyed) {
            mpv.setPropertyDouble("speed", speed.toDouble())
        }
    }

    override fun getSpeed(): Float {
        return if (isMpvInitialized && !isNativeDestroyed) {
            mpv.getPropertyDouble("speed")?.toFloat() ?: 1f
        } else {
            1f
        }
    }

    override fun getTcpSpeed(): Long {
        if (!isMpvInitialized || isNativeDestroyed) return 0

        return try {
            // mpv 没有 network-bandwidth 属性（旧实现读它，永远拿到 null → 网速恒为 0）。
            // cache-speed 是 demuxer 缓存填充速率，网络播放时近似当前下载速度，单位 B/s。
            val bytesPerSecond = mpv.getPropertyDouble("cache-speed") ?: 0.0
            if (bytesPerSecond <= 0.0) 0L else bytesPerSecond.toLong()
        } catch (e: Exception) {
            L.e("Error getting network speed: ${e.message}")
            0
        }
    }

    // 处理播放状态变化（用于when中未明确处理的事件）
    private fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
            // 保留给其他未在event()中直接处理的事件
            // MPV_EVENT_FILE_LOADED、MPV_EVENT_START_FILE、MPV_EVENT_END_FILE已在event()中处理
            else -> {
                L.d("Unhandled MPV event: $playbackState")
            }
        }
    }

    // 处理播放器错误
    private fun onPlayerError(error: Exception) {
        L.e("MPV Error: ${error.message}")
        playbackHasStarted = false
        mPlayerEventListener?.onError()
    }

    // 处理视频尺寸变化
    private fun onVideoSizeChanged() {
        if (psc.videoWidth > 0 && psc.videoHeight > 0) {
            // 首帧门控：raw 尺寸先到而 DAR 未到时不回调，避免首帧用编码尺寸显示后再跳变。
            if (!isDisplaySizeReadyForFirstFrame()) {
                return
            }
            val (displayWidth, displayHeight) = resolveDisplayVideoSize()
            if (displayWidth <= 0 || displayHeight <= 0) {
                return
            }
            if (displayWidth == lastDisplayWidth && displayHeight == lastDisplayHeight) {
                return
            }
            lastDisplayWidth = displayWidth
            lastDisplayHeight = displayHeight
            L.d(
                "Video size changed: raw=${psc.videoWidth}x${psc.videoHeight}, " +
                    "display=${displayWidth}x${displayHeight}, aspect=${psc.videoAspect}, rotation=${psc.videoRotation}"
            )
            mPlayerEventListener?.onVideoSizeChanged(displayWidth, displayHeight)
            if (psc.videoRotation != 0) {
                mPlayerEventListener?.onInfo(MEDIA_INFO_VIDEO_ROTATION_CHANGED, psc.videoRotation)
            }
        }
    }

    private fun isDisplaySizeReadyForFirstFrame(): Boolean {
        if (lastDisplayWidth > 0 && lastDisplayHeight > 0) {
            return true
        }
        if (psc.videoAspect > 0.0) {
            return true
        }
        return false
    }

    private fun resolveDisplayVideoSize(): Pair<Int, Int> {
        val rawWidth = psc.videoWidth
        val rawHeight = psc.videoHeight
        if (rawWidth <= 0 || rawHeight <= 0) {
            return rawWidth to rawHeight
        }

        var aspect = psc.videoAspect
        if (aspect <= 0.0 && isMpvInitialized && !isNativeDestroyed) {
            try {
                val latestAspect = mpv.getPropertyDouble("video-params/aspect") ?: 0.0
                if (latestAspect > 0.0) {
                    aspect = latestAspect
                    psc.update("video-params/aspect", latestAspect)
                }
            } catch (_: Exception) {
            }
        }
        if (aspect <= 0.0) {
            // 没有DAR信息，使用原始像素尺寸（旋转时宽高互换）
            return if (psc.videoRotation % 180 == 90) {
                rawHeight to rawWidth
            } else {
                rawWidth to rawHeight
            }
        }

        // 计算显示尺寸（video-params/aspect是原始存储的DAR，不含旋转）
        val displayHeight = (rawWidth / aspect).roundToInt().coerceAtLeast(1)
        val displayWidth = rawWidth

        // 旋转90/270度时，宽高互换（MPV内部已处理旋转，显示尺寸需对应旋转后的画面）
        return if (psc.videoRotation % 180 == 90) {
            displayHeight to displayWidth
        } else {
            displayWidth to displayHeight
        }
    }
    
    // 检查视频尺寸是否发生变化
    private fun checkVideoSizeChanged() {
        if (psc.videoWidth > 0 && psc.videoHeight > 0) {
            playerScopeMain.launch {
                if (isReleasing || isReleased || isNativeDestroyed) return@launch
                onVideoSizeChanged()
            }
        }
    }

    override fun eventProperty(property: String) {
        if (isReleasing || isReleased || isNativeDestroyed) return
        L.d("Property changed: $property")
        psc.update(property, mpv)
    }

    override fun eventProperty(property: String, value: Long) {
        if (isReleasing || isReleased || isNativeDestroyed) return
        //L.d("Long property changed: $property = $value")
        psc.update(property, value)
        when (property) {
            "time-pos" -> {
                updateCurrentChapterByPosition(value * 1000L)
            }
            "vid", "aid", "sid" -> {
                trackManager.updateCurrentTracks(mpv)
                notifyMediaTracksChanged()
            }
            "chapter" -> {
                currentChapterIndex = value.toInt().coerceAtLeast(-1)
            }
            "width", "height", "video-params/w", "video-params/h", "video-params/rotate" -> {
                checkVideoSizeChanged()
            }
        }
    }

    override fun eventProperty(property: String, value: Boolean) {
        if (isReleasing || isReleased || isNativeDestroyed) return
        L.d("Boolean property changed: $property = $value")
        psc.update(property, value)
        when(property) {
            "pause" -> {
                // 暂停状态由isPlaying()直接获取，无需回调
            }
            "paused-for-cache" -> {
                cacheBuffering = value
                reportMergedBuffering()
            }
            "seeking" -> {
                seekingBuffering = value
                reportMergedBuffering()
            }
        }
    }

    /** seek 与 cache 缓冲是合并条件，任一个结束都不能单独发 BUFFERING_END。 */
    private fun reportMergedBuffering() {
        val buffering = seekingBuffering || cacheBuffering
        // 每次属性变化都重排定时器：seek 结束后若仍在等网络缓冲，
        // 不该被 seek 开始时那一轮的 3s 打断。
        mainHandler.removeCallbacks(bufferingWatchdog)
        if (buffering) {
            mainHandler.postDelayed(bufferingWatchdog, BUFFERING_WATCHDOG_MS)
        }
        if (buffering == bufferingReported) return
        bufferingReported = buffering
        playerScopeMain.launch {
            if (isReleasing || isReleased || isNativeDestroyed) return@launch
            if (buffering) {
                mPlayerEventListener?.onInfo(MEDIA_INFO_BUFFERING_START, 0)
            } else {
                // BUFFERING_END 之后由 BaseVideoView 统一推进到 STATE_PLAYING（Exo/MPV 共用）。
                mPlayerEventListener?.onInfo(MEDIA_INFO_BUFFERING_END, psc.bufferedPercentage)
            }
        }
    }

    override fun eventProperty(property: String, value: String) {
        if (isReleasing || isReleased || isNativeDestroyed) return
        psc.update(property, value)
        L.d("String property changed: $property = $value")
        if (property == "sub-text") {
            onSubtitleTextChanged(value)
        }
    }

    override fun eventProperty(property: String, value: Double) {
        if (isReleasing || isReleased || isNativeDestroyed) return
        //L.d("Double property changed: $property = $value")
        psc.update(property, value)
        when (property) {
            "time-pos" -> {
                updateCurrentChapterByPosition((value * 1000.0).toLong())
            }
            "video-params/aspect" -> {
                checkVideoSizeChanged()
            }
        }
    }

    override fun eventProperty(property: String, value: MPVNode) {
        if (isReleasing || isReleased || isNativeDestroyed) return
        // Observed MPV properties are the source of truth for the generic track/chapter/media-info
        // adapters. New adapter fields usually need a matching property added in observeProperties().
        when (property) {
            "track-list" -> {
                trackManager.updateFromMPVNode(value)
                trackManager.updateCurrentTracks(mpv)
                notifyMediaTracksChanged()
            }
            "chapter-list" -> {
                dispatchChaptersLoaded(parseChapters(value))
            }

            else -> {
                L.d("mpvNode $property $value")
            }
        }
    }

    private var statsLuaMode = 0
    private var playbackHasStarted = false
    private var onloadCommands = mutableListOf<Array<String>>()

    override fun event(eventId: Int, data: MPVNode) {
        if (isReleasing || isReleased || isNativeDestroyed) return
        L.d("MPV Event ID: $eventId")
        
        when (eventId) {
            mpvEvent.MPV_EVENT_SHUTDOWN -> {
                lastEventLabel = "shutdown"
                playbackHasStarted = false
                nativeLoadActive = false
                mIsPreparing = false
                val unexpected = !isReleasing
                val listener = mPlayerEventListener
                isMpvInitialized = false
                needsReinitialize = true
                hasAttachedSurface = false
                hasNativeCreated = false
                isNativeDestroyed = true
                releaseBridgeSources()
                if (unexpected && listener != null) {
                    // 不能静默失活：会话层需要清理旧实例/展示错误。
                    Handler(Looper.getMainLooper()).post { listener.onError() }
                }
                L.d("MPV shutdown event received, isReleasing=$isReleasing unexpected=$unexpected")
            }
            mpvEvent.MPV_EVENT_START_FILE -> {
                lastEventLabel = "start_file"
                nativeLoadActive = true
                SurfaceRenderTrace.d("MpvMediaPlayer", "event START_FILE pending=${pendingPath != null} attached=$hasAttachedSurface")
                if (this.statsLuaMode > 0 && !playbackHasStarted) {
                    mpv.command("script-binding", "stats/display-page-${this.statsLuaMode}-toggle")
                }
                // START_FILE 仅表示开始装载，不代表解码器/时间轴可用；prepared 在 FILE_LOADED 提交。
                playbackHasStarted = true
            }
            mpvEvent.MPV_EVENT_FILE_LOADED -> {
                lastEventLabel = "file_loaded"
                SurfaceRenderTrace.d("MpvMediaPlayer", "event FILE_LOADED attached=$hasAttachedSurface preparing=$mIsPreparing")
                if (mIsPreparing && mPlayerEventListener != null) {
                    mIsPreparing = false
                    if (!preparedNotified) {
                        preparedNotified = true
                        firstFrameNotified = true
                        playerScopeMain.launch {
                            if (isReleasing || isReleased || isNativeDestroyed) return@launch
                            refreshVideoGeometryFromMpv()
                            onVideoSizeChanged()
                            mPlayerEventListener?.onPrepared()
                            // FILE_LOADED 即代表解码器已装载、时间轴可用，作为首帧起点上报。
                            mPlayerEventListener?.onInfo(MEDIA_INFO_RENDERING_START, 0)
                        }
                    }
                }
            }
            mpvEvent.MPV_EVENT_END_FILE -> {
                lastEventLabel = "end_file"
                playbackHasStarted = false
                nativeLoadActive = false
                val hasPendingSource = pendingPath != null
                if (!hasPendingSource) {
                    mIsPreparing = false
                }
                val endFileInfo = parseEndFileInfo(data)
                lastEndFileReason = endFileInfo.reason
                lastEndFileError = endFileInfo.error
                L.d("MPV end-file reason=${endFileInfo.reason} error=${endFileInfo.error} releasing=$isReleasing pending=$hasPendingSource")
                SurfaceRenderTrace.d("MpvMediaPlayer", "event END_FILE reason=${endFileInfo.reason} error=${endFileInfo.error} releasing=$isReleasing pending=$hasPendingSource")
                when {
                    isReleasing -> {
                    }
                    hasPendingSource -> {
                        L.d("Finish previous file before loading pending source")
                    }
                    endFileInfo.reason == "eof" -> {
                        playerScopeMain.launch {
                            if (isReleasing || isReleased || isNativeDestroyed) return@launch
                            mPlayerEventListener?.onCompletion()
                        }
                    }
                    endFileInfo.reason == "error" -> {
                        playerScopeMain.launch {
                            if (isReleasing || isReleased || isNativeDestroyed) return@launch
                            mPlayerEventListener?.onError()
                        }
                    }
                    else -> {
                        L.d("Ignore end-file event for reason=${endFileInfo.reason}")
                    }
                }
                flushPendingLoadIfReady()
            }
            mpvEvent.MPV_EVENT_VIDEO_RECONFIG -> {
                lastEventLabel = "video_reconfig"
                SurfaceRenderTrace.d("MpvMediaPlayer", "event VIDEO_RECONFIG attached=$hasAttachedSurface")
                // 视频重新配置时，触发视频尺寸更新
                playerScopeMain.launch {
                    if (isReleasing || isReleased || isNativeDestroyed) return@launch
                    // 尝试获取最新的尺寸信息
                    try {
                        refreshVideoGeometryFromMpv()
                        onVideoSizeChanged()
                    } catch (e: Exception) {
                        L.e("Error getting video dimensions on reconfig: ${e.message}")
                    }
                }
            }
            else -> {
                lastEventLabel = "event_$eventId"
                // 处理其他事件
                onPlaybackStateChanged(eventId)
            }
        }
    }


    fun observeProperties() {
        if (!isMpvInitialized || isNativeDestroyed) return
        try {
            // Keep this list aligned with PlaybackStateCache, MpvTrackManager and media-info fields.
            val props = mapOf(
                "time-pos" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
                "duration/full" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
                "pause" to MPV.mpvFormat.MPV_FORMAT_FLAG,
                "paused-for-cache" to MPV.mpvFormat.MPV_FORMAT_FLAG,
                "seeking" to MPV.mpvFormat.MPV_FORMAT_FLAG,
                "cache-buffering-state" to MPV.mpvFormat.MPV_FORMAT_INT64,
                "demuxer-cache-time" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
                "speed" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
                "track-list" to MPV.mpvFormat.MPV_FORMAT_NODE,
                "vid" to MPV.mpvFormat.MPV_FORMAT_INT64,
                "aid" to MPV.mpvFormat.MPV_FORMAT_INT64,
                "sid" to MPV.mpvFormat.MPV_FORMAT_INT64,
                "video-params/aspect" to MPV.mpvFormat.MPV_FORMAT_DOUBLE,
                "video-params/w" to MPV.mpvFormat.MPV_FORMAT_INT64,
                "video-params/h" to MPV.mpvFormat.MPV_FORMAT_INT64,
                "video-params/rotate" to MPV.mpvFormat.MPV_FORMAT_INT64,
                "chapter" to MPV.mpvFormat.MPV_FORMAT_INT64,
                "chapter-list" to MPV.mpvFormat.MPV_FORMAT_NODE,

                "playlist-pos" to MPV.mpvFormat.MPV_FORMAT_INT64,
                "playlist-count" to MPV.mpvFormat.MPV_FORMAT_INT64,
                "video-format" to MPV.mpvFormat.MPV_FORMAT_STRING,
                "media-title" to MPV.mpvFormat.MPV_FORMAT_STRING,
                "metadata/by-key/Artist" to MPV.mpvFormat.MPV_FORMAT_STRING,
                "metadata/by-key/Album" to MPV.mpvFormat.MPV_FORMAT_STRING,
                "loop-playlist" to MPV.mpvFormat.MPV_FORMAT_STRING,
                "loop-file" to MPV.mpvFormat.MPV_FORMAT_STRING,
                "shuffle" to MPV.mpvFormat.MPV_FORMAT_FLAG,
                "hwdec-current" to MPV.mpvFormat.MPV_FORMAT_STRING,
                // 当前字幕文本（去除 ASS 标签），用于 MPV 内部渲染字幕按行宽动态压缩字号。
                "sub-text" to MPV.mpvFormat.MPV_FORMAT_STRING
            )
            props.forEach { (k, v) ->
                mpv.observeProperty(k, v)
            }
        } catch (e: Exception) {
            L.e("Error observing properties: ${e.message}")
        }
    }

    private companion object {
        private const val BACKEND_MPV = "mpv"
        private val assetsCopied = java.util.concurrent.atomic.AtomicBoolean(false)

        /**
         * 网络流首字节超时（秒）。mpv 默认 60s，对一个已经不可达的 WebDAV 会让用户白等一分钟；
         * 15s 覆盖实测最慢的正常响应（9.5s），又能让坏链路尽快报错。
         */
        private const val NETWORK_TIMEOUT_SECONDS = 15

        /**
         * 缓冲状态检查周期。到点后读 mpv 实时属性：仍在缓冲就重新计时，
         * 属性已复位（只是回调丢了）才强制派 BUFFERING_END。
         * 不再用固定超时把慢网络的正常长缓冲误判成"事件丢失"。
         */
        private const val BUFFERING_WATCHDOG_MS = 3000L
    }

    private fun refreshVideoGeometryFromMpv() {
        if (!isMpvInitialized || isNativeDestroyed) return
        val latestW = mpv.getPropertyInt("video-params/w")?.toLong()
        if (latestW != null && latestW > 0L) {
            psc.update("video-params/w", latestW)
        }
        val latestH = mpv.getPropertyInt("video-params/h")?.toLong()
        if (latestH != null && latestH > 0L) {
            psc.update("video-params/h", latestH)
        }
        val latestAspect = mpv.getPropertyDouble("video-params/aspect")
        if (latestAspect != null && latestAspect > 0.0) {
            psc.update("video-params/aspect", latestAspect)
        }
        val latestRotate = mpv.getPropertyInt("video-params/rotate")?.toLong()
        if (latestRotate != null) {
            psc.update("video-params/rotate", latestRotate)
        }
    }





}
