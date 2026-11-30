package me.lingci.lib.player.mpv.smb

internal object SmbExternalTrackSource {

    data class Resolved(
        val url: String,
        val streamId: String,
    )

    fun open(
        smbUri: String,
        headers: Map<String, String>,
        registrar: (String, Map<String, String>?) -> SmbHttpBridge.BridgeStream? = SmbHttpBridge::register,
    ): Resolved {
        val stream = registrar(smbUri, headers)
            ?: error("SMB external track registration returned null")
        return Resolved(stream.url, stream.streamId)
    }
}
