package me.lingci.lib.player.mpv.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SmbStreamRegistryTest {

    @Test
    fun `register uses unique opaque ids and copies headers`() {
        var now = 0L
        val registry = SmbStreamRegistry(now = { now }, ttlMillis = 100L)
        val headers = mutableMapOf("Authorization" to "smb:secret")

        val first = registry.register("smb://server/share/a.mp4", headers, 10L)
        headers["Authorization"] = "changed"
        now = 10L
        val second = registry.register("smb://server/share/b.mp4", null, 20L)

        assertNotEquals(first.streamId, second.streamId)
        assertEquals("smb:secret", registry.find(first.streamId)?.headers?.get("Authorization"))
        assertNull(registry.find(second.streamId)?.headers?.get("Authorization"))
        assertFalse(first.url().contains("secret"))
    }

    @Test
    fun `release is idempotent and ttl uses last access`() {
        var now = 0L
        val registry = SmbStreamRegistry(now = { now }, ttlMillis = 100L)
        val stream = registry.register("smb://server/share/a.mp4", null, 10L)

        now = 90L
        assertSame(stream.streamId, registry.find(stream.streamId)?.streamId)
        now = 110L
        assertEquals(0, registry.purgeExpired())
        now = 190L
        assertEquals(1, registry.purgeExpired())
        assertNull(registry.find(stream.streamId))
        assertNull(registry.release(stream.streamId))
    }

    @Test
    fun `ttl does not remove streams with active requests`() {
        var now = 0L
        val registry = SmbStreamRegistry(now = { now }, ttlMillis = 100L)
        val stream = registry.register("smb://server/share/a.mp4", null, 10L, pinned = false)

        registry.acquire(stream.streamId)
        now = 200L
        assertEquals(0, registry.purgeExpired())
        assertEquals(1, registry.find(stream.streamId)?.activeRequests)

        registry.endRequest(stream.streamId)
        now = 300L
        assertEquals(1, registry.purgeExpired())
        assertNull(registry.find(stream.streamId))
    }

    @Test
    fun `ttl keeps player owned stream that already served a request`() {
        // 暂停 / 后台时没有 HTTP 请求，但流仍被播放器持有。
        // TTL 回收它会让恢复播放或拖动直接拿到 404，所以只在 unpinned 或从未被请求时才清理。
        var now = 0L
        val registry = SmbStreamRegistry(now = { now }, ttlMillis = 100L)
        val stream = registry.register("smb://server/share/a.mp4", null, 10L)
        registry.acquire(stream.streamId)
        registry.endRequest(stream.streamId)

        now = 20 * 60 * 1000L
        assertEquals(0, registry.purgeExpired())
        assertEquals(stream.streamId, registry.find(stream.streamId)?.streamId)
    }

    @Test
    fun `ttl reclaims registration that never served a request`() {
        var now = 0L
        val registry = SmbStreamRegistry(now = { now }, ttlMillis = 100L)
        val stream = registry.register("smb://server/share/a.mp4", null, 10L)

        now = 200L
        assertEquals(1, registry.purgeExpired())
        assertNull(registry.find(stream.streamId))
    }

    @Test
    fun `release by url removes only matching stream`() {
        val registry = SmbStreamRegistry()
        val stream = registry.register("smb://server/share/a.mp4", null, 10L)
        assertEquals(stream.streamId, registry.releaseByUrl("http://127.0.0.1:1234/s/${stream.streamId}")?.streamId)
        assertEquals(0, registry.size())
    }

    private fun SmbStream.url(): String = "http://127.0.0.1:1234/s/$streamId"
}
