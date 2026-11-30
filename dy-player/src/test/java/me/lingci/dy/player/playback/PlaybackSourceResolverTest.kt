package me.lingci.dy.player.playback

import me.lingci.dy.player.core.DyPlayerCore
import me.lingci.dy.player.entity.VideoData
import me.lingci.lib.base.storage.entity.StorageType
import me.lingci.lib.player.mpv.smb.SmbHttpBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSourceResolverTest {

    @Test
    fun `non SMB source keeps configured core and headers`() {
        var called = false
        val resolved = PlaybackSourceResolver.resolve(
            video("https://example.com/video.mp4", StorageType.WEBDAV),
            "https://example.com/video.mp4",
            DyPlayerCore.MPV
        ) { _, _ ->
            called = true
            null
        }

        assertFalse(called)
        assertEquals(DyPlayerCore.MPV, resolved.core)
        assertEquals("smb:token", resolved.headers["Authorization"])
        assertNull(resolved.bridgeStreamId)
    }

    @Test
    fun `SMB stays on Exo when Exo selected`() {
        val video = video("smb://server/share/video.mp4", StorageType.SMB)
        val exo = PlaybackSourceResolver.resolve(video, video.videoUrl, DyPlayerCore.EXO)

        assertEquals(DyPlayerCore.EXO, exo.core)
        assertEquals(video.videoUrl, exo.url)
    }

    @Test
    fun `SMB MPV source uses opaque bridge URL and no headers by default`() {
        val video = video("smb://server/share/video.mp4", StorageType.SMB)
        val resolved = PlaybackSourceResolver.resolve(
            video,
            video.videoUrl,
            DyPlayerCore.MPV
        ) { uri, headers ->
            assertEquals(video.videoUrl, uri)
            assertEquals("smb:token", headers?.get("Authorization"))
            SmbHttpBridge.BridgeStream("stream-id", "http://127.0.0.1:1234/s/stream-id")
        }

        assertEquals(DyPlayerCore.MPV, resolved.core)
        assertEquals("http://127.0.0.1:1234/s/stream-id", resolved.url)
        assertTrue(resolved.headers.isEmpty())
        assertEquals("stream-id", resolved.bridgeStreamId)
    }

    @Test
    fun `registration failure falls back to Exo with original source`() {
        val video = video("smb://server/share/video.mp4", StorageType.SMB)
        val failed = PlaybackSourceResolver.resolve(video, video.videoUrl, DyPlayerCore.MPV) { _, _ -> null }
        val thrown = PlaybackSourceResolver.resolve(video, video.videoUrl, DyPlayerCore.MPV) { _, _ ->
            throw IllegalStateException("failed")
        }

        assertEquals(DyPlayerCore.EXO, failed.core)
        assertEquals(video.videoUrl, failed.url)
        assertEquals("smb:token", failed.headers["Authorization"])
        assertEquals(DyPlayerCore.EXO, thrown.core)
        assertNull(thrown.bridgeStreamId)
    }

    @Test
    fun `SMB MPV falls back to Exo when bridge flag is off`() {
        val video = video("smb://server/share/video.mp4", StorageType.SMB)
        var called = false
        val resolved = PlaybackSourceResolver.resolve(
            videoBean = video,
            playUrl = video.videoUrl,
            configuredCore = DyPlayerCore.MPV,
            mpvSmbBridgeEnabled = false
        ) { _, _ ->
            called = true
            SmbHttpBridge.BridgeStream("stream-id", "http://127.0.0.1:1234/s/stream-id")
        }

        assertFalse("bridge must not be registered when the lab flag is off", called)
        assertEquals(DyPlayerCore.EXO, resolved.core)
        assertEquals(video.videoUrl, resolved.url)
        assertEquals("smb:token", resolved.headers["Authorization"])
        assertNull(resolved.bridgeStreamId)
    }

    private fun video(url: String, type: StorageType) = VideoData(
        videoUrl = url,
        type = type,
        headers = mutableMapOf("Authorization" to "smb:token")
    )
}
