package me.lingci.lib.player.mpv.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.util.AttributeSet
import android.view.Surface
import android.view.TextureView
import android.view.View
import `is`.xyz.mpv.MPV
import me.lingci.lib.base.util.Log
import me.lingci.lib.player.mpv.MpvMediaPlayer
import me.lingci.lib.player.util.SurfaceRenderTrace
import xyz.doikki.videoplayer.player.AbstractPlayer
import xyz.doikki.videoplayer.player.VideoView
import xyz.doikki.videoplayer.render.IRenderView
import xyz.doikki.videoplayer.render.MeasureHelper

/**
 * MPV 专用 TextureView 渲染视图。
 *
 * 与 [MpvSurfaceRenderView] 同一原则：View 始终保持容器尺寸，`setVideoSize` / `setVideoRotation`
 * 不改变 View，画面比例与旋转完全交给 MPV 在 Surface 内处理。dkplayer 的 `TextureRenderView`
 * 用 MeasureHelper 按视频比例改 View 尺寸、再用 `View.setRotation` 旋转，会和 MPV 内部
 * `keepaspect` / 自动旋转叠加成双重适配，导致比例错乱。
 *
 * TextureView 的 SurfaceTexture 缓冲区尺寸跟随 View；mpv 的 Android gpu 上下文只在 VO/context
 * reconfig 时读取 `android-surface-size`（未设置时回退 ANativeWindow 尺寸）。因此每次 surface
 * 可用或尺寸变化，都通过 [MpvMediaPlayer.setSurfaceSized] 写入新尺寸并重新 setSurface（与
 * SurfaceView.surfaceChanged 同路径），让 EGL window surface / swapchain 按新几何重建。
 * 只要 View 保持容器全尺寸，日常播放不会触发尺寸变化，天然避开 mpv 与 TextureView 之间的
 * resize 同步问题；横竖屏切换、小窗等仍会走重绑路径。
 */
class MpvTextureRenderView(
    context: Context, attrs: AttributeSet? = null
) : TextureView(context, attrs), IRenderView, TextureView.SurfaceTextureListener {

    private val mMeasureHelper = MeasureHelper()
    private var mMediaPlayer: AbstractPlayer? = null
    private var mpvPlayer: MpvMediaPlayer? = null
    private var mpv: MPV? = null
    private var mSurface: Surface? = null
    private var mIsReleased = false
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var boundWidth = 0
    private var boundHeight = 0
    private var currentScaleType = VideoView.SCREEN_SCALE_DEFAULT
    private val screenshotCapturer = MpvScreenshotCapturer(context)

    init {
        setSurfaceTextureListener(this)
    }

    override fun attachToPlayer(player: AbstractPlayer) {
        SurfaceRenderTrace.d(
            "MpvTextureRenderView",
            "attachToPlayer player=${player::class.java.simpleName} released=$mIsReleased " +
                "surface=${mSurface != null} size=${surfaceWidth}x$surfaceHeight"
        )
        mIsReleased = false
        mMediaPlayer = player
        mpvPlayer = player as? MpvMediaPlayer
        mpv = mpvPlayer?.mpv
        // 后台 Service 取回 player 或 render view 复用时 surface 可能已存在，需要立即重新绑定。
        val surface = mSurface
        if (surface != null && surface.isValid) {
            val w = if (surfaceWidth > 0) surfaceWidth else this.width
            val h = if (surfaceHeight > 0) surfaceHeight else this.height
            bindSurfaceToPlayer(surface, w, h)
        }
    }

    override fun setVideoSize(videoWidth: Int, videoHeight: Int) {
        // 比例交给 MPV：View 保持容器尺寸，避免 MeasureHelper 再按视频比例缩 View 造成双重适配。
        if (videoWidth > 0 && videoHeight > 0) {
            Log.d("MpvTextureRenderView", "Video size observed: $videoWidth x $videoHeight (kept container size)")
        }
    }

    override fun setVideoRotation(degree: Int) {
        // MPV 已按视频元数据自动旋转画面；TextureView 不能再 setRotation，否则旋转 90/270 会二次应用。
        Log.d("MpvTextureRenderView", "Video rotation ignored: $degree (handled by MPV internally)")
    }

    override fun setScaleType(scaleType: Int) {
        currentScaleType = scaleType
        applyScaleTypeToMpv()
    }

    override fun getView(): View {
        return this
    }

    override fun doScreenShot(): Bitmap? {
        val player = mpv
        if (mMediaPlayer == null || player == null || mIsReleased) {
            Log.d("MpvTextureRenderView", "MPV is not initialized, cannot take screenshot")
            return null
        }
        return screenshotCapturer.capture(player)
    }

    override fun release() {
        SurfaceRenderTrace.d(
            "MpvTextureRenderView",
            "release surface=${mSurface != null} bound=${boundWidth}x$boundHeight released=$mIsReleased"
        )
        mIsReleased = true
        setSurfaceTextureListener(null)
        mSurface?.release()
        mSurface = null
        boundWidth = 0
        boundHeight = 0
        mMediaPlayer = null
        mpvPlayer = null
        mpv = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val measuredSize = mMeasureHelper.doMeasure(widthMeasureSpec, heightMeasureSpec)
        setMeasuredDimension(measuredSize[0], measuredSize[1])
    }

    override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        if (mIsReleased) return
        SurfaceRenderTrace.d(
            "MpvTextureRenderView",
            "surfaceAvailable size=${width}x$height player=${mpvPlayer != null} released=$mIsReleased"
        )
        surfaceWidth = width
        surfaceHeight = height
        boundWidth = 0
        boundHeight = 0
        if (width > 0 && height > 0) {
            runCatching { surfaceTexture.setDefaultBufferSize(width, height) }
                .onFailure { Log.d("MpvTextureRenderView", "setDefaultBufferSize failed: ${it.message}") }
        }
        mSurface?.release()
        val surface = Surface(surfaceTexture)
        mSurface = surface
        bindSurfaceToPlayer(surface, width, height)
    }

    override fun onSurfaceTextureSizeChanged(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
        if (mIsReleased || width <= 0 || height <= 0) return
        surfaceWidth = width
        surfaceHeight = height
        runCatching { surfaceTexture.setDefaultBufferSize(width, height) }
            .onFailure { Log.d("MpvTextureRenderView", "setDefaultBufferSize failed: ${it.message}") }
        val surface = mSurface ?: return
        if (mpvPlayer == null) return
        if (width == boundWidth && height == boundHeight) return
        SurfaceRenderTrace.d(
            "MpvTextureRenderView",
            "surfaceSizeChanged ${boundWidth}x$boundHeight -> ${width}x$height rebind"
        )
        // TextureView 尺寸变化时 SurfaceTexture 仍是同一个；mpv 视角的尺寸通过
        // android-surface-size + 重新 setSurface 生效，对应 SurfaceView.surfaceChanged 的路径。
        bindSurfaceToPlayer(surface, width, height)
    }

    override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
        SurfaceRenderTrace.d(
            "MpvTextureRenderView",
            "surfaceDestroyed bound=${boundWidth}x$boundHeight released=$mIsReleased"
        )
        if (!mIsReleased) {
            // 与 SurfaceView 路径一致：surface 销毁时解绑并切到无 Surface 态，等待下次 available 重绑。
            mMediaPlayer?.setDisplay(null)
        }
        mSurface = null
        boundWidth = 0
        boundHeight = 0
        return true
    }

    override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit

    private fun bindSurfaceToPlayer(surface: Surface, width: Int, height: Int) {
        val player = mpvPlayer ?: return
        if (mIsReleased) return
        SurfaceRenderTrace.d(
            "MpvTextureRenderView",
            "bindSurface size=${width}x$height surfaceValid=${surface.isValid} released=$mIsReleased"
        )
        player.setSurfaceSized(surface, width, height)
        boundWidth = width
        boundHeight = height
        applyScaleTypeToMpv()
    }

    /**
     * 把 dkplayer 的缩放模式翻译成 mpv 自身的画面参数，避免通过改 View 尺寸/裁剪实现。
     * 当前短视频与长视频页对 MPV 固定下发 SCREEN_SCALE_DEFAULT；其他档位为后续缩放面板预留。
     */
    private fun applyScaleTypeToMpv() {
        val player = mpv ?: return
        try {
            when (currentScaleType) {
                VideoView.SCREEN_SCALE_CENTER_CROP -> {
                    setPropertyQuietly(player, "keepaspect", "yes")
                    setPropertyQuietly(player, "video-unscaled", "no")
                    setPropertyQuietly(player, "panscan", "1.0")
                    setPropertyQuietly(player, "video-aspect-override", "-1")
                }
                VideoView.SCREEN_SCALE_MATCH_PARENT -> {
                    setPropertyQuietly(player, "keepaspect", "no")
                    setPropertyQuietly(player, "video-unscaled", "no")
                    setPropertyQuietly(player, "panscan", "0")
                    setPropertyQuietly(player, "video-aspect-override", "-1")
                }
                VideoView.SCREEN_SCALE_ORIGINAL -> {
                    setPropertyQuietly(player, "keepaspect", "yes")
                    setPropertyQuietly(player, "video-unscaled", "yes")
                    setPropertyQuietly(player, "panscan", "0")
                    setPropertyQuietly(player, "video-aspect-override", "-1")
                }
                VideoView.SCREEN_SCALE_16_9 -> {
                    setPropertyQuietly(player, "keepaspect", "yes")
                    setPropertyQuietly(player, "video-unscaled", "no")
                    setPropertyQuietly(player, "panscan", "0")
                    setPropertyQuietly(player, "video-aspect-override", "16:9")
                }
                VideoView.SCREEN_SCALE_4_3 -> {
                    setPropertyQuietly(player, "keepaspect", "yes")
                    setPropertyQuietly(player, "video-unscaled", "no")
                    setPropertyQuietly(player, "panscan", "0")
                    setPropertyQuietly(player, "video-aspect-override", "4:3")
                }
                else -> {
                    setPropertyQuietly(player, "keepaspect", "yes")
                    setPropertyQuietly(player, "video-unscaled", "no")
                    setPropertyQuietly(player, "panscan", "0")
                    setPropertyQuietly(player, "video-aspect-override", "-1")
                }
            }
        } catch (t: Throwable) {
            Log.d("MpvTextureRenderView", "applyScaleType failed: ${t.message}")
        }
    }

    private fun setPropertyQuietly(player: MPV, name: String, value: String) {
        runCatching { player.setPropertyString(name, value) }
            .onFailure { Log.d("MpvTextureRenderView", "set $name=$value failed: ${it.message}") }
    }
}
