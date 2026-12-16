package me.lingci.dy.player.core

import me.lingci.lib.player.exo.CustomExoMediaPlayerFactory
import me.lingci.lib.player.exo.render.GlRenderViewFactory
import me.lingci.lib.player.mpv.MpvMediaPlayerFactory
import me.lingci.lib.player.mpv.render.MpvSurfaceRenderViewFactory
import me.lingci.lib.player.mpv.render.MpvTextureRenderViewFactory
import me.lingci.lib.player.widget.videoview.CustomVideoView

/**
 * dy-player owns core selection now that CustomVideoView no longer knows about Exo/IJK/MPV.
 * Keep all backend factory/render-view wiring here so screens only choose a DyPlayerCore.
 */
object DyPlayerCoreRegistry {

    fun applyCore(
        videoView: CustomVideoView,
        core: DyPlayerCore,
        mpvRenderMode: MpvRenderMode = MpvRenderMode.SURFACE,
        useSuperResolution: Boolean = false
    ) {
        when (resolveCore(core)) {
            DyPlayerCore.EXO -> {
                videoView.setPlayerFactory(CustomExoMediaPlayerFactory.create())
                // 画质增强（SGSR1）开启时用 GlRenderView
                if (useSuperResolution) {
                    videoView.setRenderViewFactory(GlRenderViewFactory.create())
                }
            }
            DyPlayerCore.MPV -> {
                videoView.setPlayerFactory(MpvMediaPlayerFactory.create())
                // 两种都是 player-mpv 自有渲染视图：SurfaceView / TextureView，View 都保持容器尺寸，
                // 画面比例与旋转都交给 MPV；不再回退 dkplayer TextureRenderView（会与 MPV 双重适配）。
                videoView.setRenderViewFactory(
                    when (mpvRenderMode) {
                        MpvRenderMode.SURFACE -> MpvSurfaceRenderViewFactory.create()
                        MpvRenderMode.TEXTURE -> MpvTextureRenderViewFactory.create()
                    }
                )
            }
            // Unreachable while resolveCore(AUTO) returns EXO; keep exhaustive for future AUTO policy.
            DyPlayerCore.AUTO -> Unit
        }
    }

    fun resolveCore(core: DyPlayerCore): DyPlayerCore {
        return when (core) {
            // AUTO is kept as a persisted enum value but intentionally falls back to Exo until MPV
            // short-video lifecycle behavior is validated on devices.
            DyPlayerCore.AUTO -> DyPlayerCore.EXO
            else -> core
        }
    }
}
