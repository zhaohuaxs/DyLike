package me.lingci.dy.player.ui.compose.library

import me.lingci.dy.player.room.entity.ResumeRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeKeyPolicyTest {

    @Test
    fun `duplicate source keys keep the first row`() {
        val newest = row(videoId = "v2", sourceKey = "lib:m1", progress = 80)
        val olderTie = row(videoId = "v1", sourceKey = "lib:m1", progress = 10)

        val result = ResumeKeyPolicy.selectLatest(listOf(newest, olderTie))

        assertEquals(1, result.size)
        assertEquals("v2", result.single().videoId)
        assertEquals(80, result.single().progress)
    }

    @Test
    fun `different source keys are all kept in order`() {
        val rows = listOf(
            row(videoId = "v1", sourceKey = "lib:m1", progress = 10),
            row(videoId = "v2", sourceKey = "lib:m2", progress = 20),
            row(videoId = "v3", sourceKey = "playlist:p1", progress = 30),
        )

        val result = ResumeKeyPolicy.selectLatest(rows)

        assertEquals(listOf("lib:m1", "lib:m2", "playlist:p1"), result.map { it.sourceKey })
    }

    @Test
    fun `library prefix is stripped from media id`() {
        assertEquals("media-1", ResumeKeyPolicy.mediaId("lib:media-1"))
        assertEquals("media-1", ResumeKeyPolicy.mediaId("media-1"))
        assertEquals("playlist:p1", ResumeKeyPolicy.mediaId("playlist:p1"))
    }

    @Test
    fun `blank source key stays stable`() {
        assertEquals("", ResumeKeyPolicy.mediaId(""))
        val result = ResumeKeyPolicy.selectLatest(
            listOf(row("v1", "", 1), row("v2", "", 2))
        )
        assertEquals(1, result.size)
        assertEquals("v1", result.single().videoId)
        assertTrue(ResumeKeyPolicy.mediaId("lib:").isEmpty())
    }

    private fun row(videoId: String, sourceKey: String, progress: Long): ResumeRow =
        ResumeRow(
            videoId = videoId,
            sourceKey = sourceKey,
            progress = progress,
            duration = 100L,
            mediaTitle = "media",
            videoName = "video",
        )
}
