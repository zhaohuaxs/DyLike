package me.lingci.dy.player.ui.compose.media_add

import me.lingci.dy.player.entity.CoverType
import me.lingci.dy.player.entity.MediaData
import me.lingci.dy.player.entity.MediaLibType
import me.lingci.dy.player.entity.VideoData
import me.lingci.lib.base.storage.entity.StorageType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaEditPolicyTest {

    @Test
    fun `edit only changes form fields`() {
        val original = MediaData(
            id = "media-1",
            title = "旧标题",
            path = "/dav/old",
            type = MediaLibType.WEBDAV,
            storageType = StorageType.WEBDAV,
            storageId = "source-1",
            playType = "webdav",
            opOffset = 10,
            edOffset = 20,
            pinned = true,
            pinnedAt = 123L,
            lastPlayedAt = 456L,
            playLast = "video-1",
            seriesKey = "series-key",
            seasonNumber = 2,
            searchTitle = "搜索标题",
            isVirtual = true,
            items = mutableListOf(VideoData()),
        )

        val edited = MediaEditPolicy.applyForm(
            original = original,
            title = " 新标题 ",
            path = "/dav/new",
            coverType = CoverType.CUSTOM,
            showFile = "/cover/new.jpg",
            playMode = 2,
        )

        assertEquals("新标题", edited.title)
        assertEquals("/dav/new", edited.path)
        assertEquals(CoverType.CUSTOM, edited.coverType)
        assertEquals("/cover/new.jpg", edited.showFile)
        assertEquals(2, edited.playMode)

        assertEquals("media-1", edited.id)
        assertEquals(MediaLibType.WEBDAV, edited.type)
        assertEquals(StorageType.WEBDAV, edited.storageType)
        assertEquals("source-1", edited.storageId)
        assertEquals("webdav", edited.playType)
        assertEquals(10, edited.opOffset)
        assertEquals(20, edited.edOffset)
        assertTrue(edited.pinned)
        assertEquals(123L, edited.pinnedAt)
        assertEquals(456L, edited.lastPlayedAt)
        assertEquals("video-1", edited.playLast)
        assertEquals("series-key", edited.seriesKey)
        assertEquals(2, edited.seasonNumber)
        assertEquals("搜索标题", edited.searchTitle)
        assertTrue(edited.isVirtual)
        assertEquals(original.items, edited.items)

        // 原实体不能被就地修改
        assertEquals("旧标题", original.title)
        assertEquals("/dav/old", original.path)
    }
}
