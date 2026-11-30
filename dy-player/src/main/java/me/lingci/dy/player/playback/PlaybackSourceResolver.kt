package me.lingci.dy.player.playback

import me.lingci.dy.player.core.DyPlayerCore
import me.lingci.dy.player.core.DyPlayerCoreRegistry
import me.lingci.dy.player.entity.VideoData
import me.lingci.lib.base.storage.entity.StorageType
import me.lingci.lib.base.storage.smb.SmbErrors
import me.lingci.lib.base.util.Log
import me.lingci.lib.player.mpv.smb.SmbHttpBridge

object PlaybackSourceResolver {

    data class ResolvedPlaybackSource(
        val core: DyPlayerCore,
        val url: String,
        val headers: Map<String, String>,
        val bridgeStreamId: String? = null
    )

    fun resolve(
        videoBean: VideoData,
        playUrl: String,
        configuredCore: DyPlayerCore,
        registrar: (String, Map<String, String>?) -> SmbHttpBridge.BridgeStream? = { uri, headers ->
            SmbHttpBridge.register(uri, headers)
        }
    ): ResolvedPlaybackSource {
        val requestedCore = DyPlayerCoreRegistry.resolveCore(configuredCore)
        val headers = videoBean.headers.toMap()
        val isSmb = videoBean.type == StorageType.SMB || playUrl.startsWith("smb://", ignoreCase = true)
        if (!isSmb) {
            return ResolvedPlaybackSource(requestedCore, playUrl, headers)
        }
        if (requestedCore != DyPlayerCore.MPV) {
            Log.d("PlaybackSourceResolver", "SMB source uses Exo")
            return ResolvedPlaybackSource(DyPlayerCore.EXO, playUrl, headers)
        }

        return try {
            val stream = registrar(playUrl, headers)
            if (stream == null) {
                fallback(playUrl, headers, "registration returned null")
            } else {
                Log.d("PlaybackSourceResolver", "SMB MPV source uses bridge")
                ResolvedPlaybackSource(
                    core = DyPlayerCore.MPV,
                    url = stream.url,
                    headers = emptyMap(),
                    bridgeStreamId = stream.streamId
                )
            }
        } catch (error: Exception) {
            fallback(playUrl, headers, "type=${SmbErrors.classify(error)}")
        }
    }

    private fun fallback(
        playUrl: String,
        headers: Map<String, String>,
        reason: String
    ): ResolvedPlaybackSource {
        Log.d("PlaybackSourceResolver", "SMB bridge registration failed; fallback to Exo: $reason")
        return ResolvedPlaybackSource(DyPlayerCore.EXO, playUrl, headers)
    }
}
