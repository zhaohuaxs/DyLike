package me.lingci.lib.player.mpv.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.util.AttributeSet
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import `is`.xyz.mpv.MPV
import me.lingci.lib.base.util.Log
import me.lingci.lib.player.mpv.MpvMediaPlayer
import me.lingci.lib.player.util.SurfaceRenderTrace
import xyz.doikki.videoplayer.player.AbstractPlayer
import xyz.doikki.videoplayer.render.IRenderView
import xyz.doikki.videoplayer.render.MeasureHelper

class MpvSurfaceRenderView(
    context: Context, attrs: AttributeSet? = null
) : SurfaceView(context, attrs), IRenderView, SurfaceHolder.Callback {

    private var mMeasureHelper: MeasureHelper = MeasureHelper()
    private var mMediaPlayer: AbstractPlayer? = null
    private var mIsSurfaceCreated = false
    private var mIsReleased = false
    private var mHasBoundDisplay = false
    private val screenshotCapturer = MpvScreenshotCapturer(context)

    var mpv: MPV?= null

    init {
        holder.setFormat(PixelFormat.RGBA_8888)
        holder.addCallback(this)
    }

    override fun attachToPlayer(player: AbstractPlayer) {
        Log.d(this, "MPV attachToPlayer")
        SurfaceRenderTrace.d("MpvSurfaceRenderView", "attachToPlayer player=${player::class.java.simpleName} created=$mIsSurfaceCreated released=$mIsReleased")
        mIsReleased = false
        this.mMediaPlayer = player
        mpv = (player as? MpvMediaPlayer)?.mpv
        mHasBoundDisplay = false
        // 如果Surface已经创建，立即设置给播放器
        if (mIsSurfaceCreated) {
            val attachedPlayer = mMediaPlayer ?: return
            SurfaceRenderTrace.d("MpvSurfaceRenderView", "attachToPlayer immediate setDisplay surface=${holder.surface} valid=${holder.surface?.isValid}")
            attachedPlayer.setDisplay(holder)
        }
    }

    override fun setVideoSize(videoWidth: Int, videoHeight: Int) {
        if (videoWidth > 0 && videoHeight > 0) {
            // MPV already keeps the video aspect inside the Android surface. Keep this SurfaceView
            // at the container size to avoid a second MeasureHelper aspect pass causing first-frame
            // jumps or portrait videos being constrained by a landscape-sized surface.
            Log.d("MpvSurfaceRenderView", "Video size observed: $videoWidth x $videoHeight")
        }
    }

    override fun setVideoRotation(degree: Int) {
        // MPV内部已通过gpu-next VO根据视频元数据自动旋转画面
        // SurfaceView在独立窗口中渲染，不支持View rotation属性
        // 设置rotation会导致Surface渲染区域与View边界错位，造成画面偏移
        // resolveDisplayVideoSize()已返回旋转后的正确显示尺寸，MeasureHelper无需再处理旋转
        Log.d("MpvSurfaceRenderView", "Video rotation ignored: $degree (handled by MPV internally)")
    }

    override fun setScaleType(scaleType: Int) {
        // Let MPV handle fit/crop/stretch in the full surface instead of resizing SurfaceView.
        Log.d("MpvSurfaceRenderView", "Scale type ignored: $scaleType (handled by MPV)")
    }

    override fun getView(): View {
        return this
    }

    override fun doScreenShot(): Bitmap? {
        val player = mpv
        if (mMediaPlayer == null || player == null || mIsReleased) {
            Log.d("MpvSurfaceRenderView", "MPV is not initialized, cannot take screenshot")
            return null
        }
        return screenshotCapturer.capture(player)
    }

    override fun release() {
        Log.d("MpvSurfaceRenderView", "Releasing render view")
        SurfaceRenderTrace.d("MpvSurfaceRenderView", "release created=$mIsSurfaceCreated bound=$mHasBoundDisplay")
        mIsReleased = true
        mIsSurfaceCreated = false
        mHasBoundDisplay = false
        holder.removeCallback(this)
        mMediaPlayer = null
        mpv = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val measuredSize = mMeasureHelper.doMeasure(widthMeasureSpec, heightMeasureSpec)
        setMeasuredDimension(measuredSize[0], measuredSize[1])
        Log.d("MpvSurfaceRenderView", "Measured dimensions: ${measuredSize[0]}x${measuredSize[1]}")
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        Log.d("MpvSurfaceRenderView", "Surface created")
        SurfaceRenderTrace.d("MpvSurfaceRenderView", "surfaceCreated surface=${holder.surface} valid=${holder.surface?.isValid} frame=${holder.surfaceFrame} released=$mIsReleased")
        mIsSurfaceCreated = true

        val player = mMediaPlayer ?: return
        if (mIsReleased) return

        // Avoid hard-gating by isValid here. Some ROMs report false right after callback and then
        // never recover without a bind attempt.
        player.setDisplay(holder)
        mHasBoundDisplay = true
        post {
            if (!mIsReleased && mIsSurfaceCreated) {
                SurfaceRenderTrace.d("MpvSurfaceRenderView", "surfaceCreated fallback setDisplay surface=${holder.surface} valid=${holder.surface?.isValid}")
                mMediaPlayer?.setDisplay(holder)
            }
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        Log.d("MpvSurfaceRenderView", "Surface changed: ${width}x$height, format: $format")
        SurfaceRenderTrace.d("MpvSurfaceRenderView", "surfaceChanged width=$width height=$height format=$format surface=${holder.surface} valid=${holder.surface?.isValid} bound=$mHasBoundDisplay")
        val player = mpv ?: return
        if (mIsReleased) return
        try {
            player.setPropertyString("android-surface-size", "${width}x$height")
            SurfaceRenderTrace.d("MpvSurfaceRenderView", "surfaceChanged refresh setDisplay")
            mMediaPlayer?.setDisplay(holder)
            mHasBoundDisplay = true
        } catch (e: Exception) {
            Log.d("MpvSurfaceRenderView", "Error setting surface size: ${e.message}")
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        Log.d("MpvSurfaceRenderView", "Surface destroyed")
        SurfaceRenderTrace.d("MpvSurfaceRenderView", "surfaceDestroyed surface=${holder.surface} valid=${holder.surface?.isValid} bound=$mHasBoundDisplay released=$mIsReleased")
        val player = mMediaPlayer
        if (!mIsReleased) {
            player?.setDisplay(null)
        }
        mHasBoundDisplay = false
        mIsSurfaceCreated = false
    }

}
