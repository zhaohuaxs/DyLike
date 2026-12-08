package me.lingci.lib.player.mpv.smb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalTrackBridgeRegistryTest {

    private val released = mutableListOf<String>()
    private val registry = ExternalTrackBridgeRegistry { released += it }

    @Test
    fun `releases only the matching track path`() {
        registry.track("smb://server/share/a.ass", "stream-a")
        registry.track("smb://server/share/b.ass", "stream-b")

        assertEquals("stream-a", registry.releasePath("smb://server/share/a.ass"))
        assertEquals(listOf("stream-a"), released)
        assertEquals(1, registry.size())
    }

    @Test
    fun `duplicate path releases previous stream before replacing`() {
        registry.track("smb://server/share/a.ass", "stream-old")
        registry.track("smb://server/share/a.ass", "stream-new")

        assertEquals(listOf("stream-old"), released)
        assertEquals(1, registry.size())

        registry.releasePath("smb://server/share/a.ass")
        assertEquals(listOf("stream-old", "stream-new"), released)
    }

    @Test
    fun `release all clears every registration`() {
        registry.track("smb://server/share/a.ass", "stream-a")
        registry.track("smb://server/share/b.ass", "stream-b")

        assertEquals(2, registry.releaseAll())
        assertEquals(setOf("stream-a", "stream-b"), released.toSet())
        assertEquals(0, registry.size())
        assertEquals(0, registry.releaseAll())
    }

    @Test
    fun `null or unknown path is a no-op`() {
        assertNull(registry.releasePath(null))
        assertNull(registry.releasePath("smb://server/share/missing.ass"))
        assertTrue(released.isEmpty())
    }
}
