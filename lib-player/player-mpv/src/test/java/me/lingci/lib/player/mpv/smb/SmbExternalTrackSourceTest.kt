package me.lingci.lib.player.mpv.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SmbExternalTrackSourceTest {

    @Test
    fun `registers SMB URI with credentials and returns opaque URL`() {
        val headers = mapOf("Authorization" to "smb:token")
        val resolved = SmbExternalTrackSource.open(
            "smb://server/share/subtitle.ass",
            headers,
        ) { uri, passedHeaders ->
            assertEquals("smb://server/share/subtitle.ass", uri)
            assertEquals(headers, passedHeaders)
            SmbHttpBridge.BridgeStream("stream-id", "http://127.0.0.1:1234/s/stream-id")
        }

        assertEquals("http://127.0.0.1:1234/s/stream-id", resolved.url)
        assertEquals("stream-id", resolved.streamId)
    }

    @Test
    fun `null registration fails instead of passing SMB URI to MPV`() {
        assertThrows(IllegalStateException::class.java) {
            SmbExternalTrackSource.open("smb://server/share/audio.mka", emptyMap()) { _, _ -> null }
        }
    }
}
