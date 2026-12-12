package me.lingci.dy.player.ui.danmaku_binding

import me.lingci.lib.base.storage.entity.FileEntity
import me.lingci.lib.base.storage.entity.StorageType
import me.lingci.lib.dm.view.entity.DmTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuBindingKeyTest {

    @Test
    fun remoteTrackAndRemoteFile_shareBindingKey() {
        val track = DmTrack(
            title = "01.xml",
            path = "/cache/remote-01.xml",
            remoteStorageId = "storage-a",
            remotePath = "/danmaku/01.xml"
        )
        val file = FileEntity(
            name = "01.xml",
            path = "/danmaku/01.xml",
            type = StorageType.WEBDAV,
            storageId = "storage-a"
        )

        assertEquals(file.bindingKey(), track.bindingKey())
    }

    @Test
    fun sameRemotePath_onDifferentStorage_isNotSameBinding() {
        val a = FileEntity(
            name = "01.xml",
            path = "/danmaku/01.xml",
            type = StorageType.WEBDAV,
            storageId = "storage-a"
        )
        val b = a.copy(storageId = "storage-b")

        assertNotEquals(a.bindingKey(), b.bindingKey())
    }

    @Test
    fun remoteTrack_isUsableEvenWhenCacheMissing() {
        val track = DmTrack(
            title = "01.xml",
            path = "/cache/not-exists.xml",
            remoteStorageId = "storage-a",
            remotePath = "/danmaku/01.xml"
        )

        assertTrue(track.isUsableBindingTrack())
    }

    @Test
    fun localFileWithoutStorage_keepsPathBinding() {
        val file = FileEntity(name = "01.xml", path = "/sdcard/dm/01.xml")
        val track = DmTrack(title = "01.xml", path = "/sdcard/dm/01.xml")

        assertEquals(file.bindingKey(), track.bindingKey())
        assertFalse(track.isRemoteTrack())
    }
}
