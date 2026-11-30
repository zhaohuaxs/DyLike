package me.lingci.lib.player.mpv.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class SmbHttpBridgeUrlTest {

    @Test
    fun `accepts only opaque loopback stream urls`() {
        val streamId = UUID.randomUUID().toString()
        assertEquals(
            streamId,
            SmbHttpBridge.streamIdFromUrl("http://127.0.0.1:12345/s/$streamId")
        )
    }

    @Test
    fun `rejects remote malformed and credential bearing urls`() {
        val streamId = UUID.randomUUID().toString()
        val rejected = listOf(
            null,
            "https://127.0.0.1:12345/s/$streamId",
            "http://192.168.1.2:12345/s/$streamId",
            "http://user:password@127.0.0.1:12345/s/$streamId",
            "http://127.0.0.1:12345/s/$streamId/extra",
            "http://127.0.0.1:12345/s/not-a-uuid"
        )
        rejected.forEach { url -> assertNull(url, SmbHttpBridge.streamIdFromUrl(url)) }
    }
}
