package me.lingci.lib.player.mpv.render

import android.content.Context
import me.lingci.lib.base.util.Log
import xyz.doikki.videoplayer.render.IRenderView
import xyz.doikki.videoplayer.render.RenderViewFactory

class MpvTextureRenderViewFactory : RenderViewFactory() {

    override fun createRenderView(context: Context): IRenderView {
        return try {
            val renderView = MpvTextureRenderView(context)
            Log.d("MpvTextureRenderViewFactory", "Created new MpvTextureRenderView instance")
            renderView
        } catch (e: Exception) {
            Log.d("MpvTextureRenderViewFactory", "Failed to create MpvTextureRenderView: ${e.message}")
            throw e
        }
    }

    companion object {
        private var instance: MpvTextureRenderViewFactory? = null

        fun create(): MpvTextureRenderViewFactory {
            return instance ?: synchronized(this) {
                instance ?: MpvTextureRenderViewFactory().also { instance = it }
            }
        }
    }
}
