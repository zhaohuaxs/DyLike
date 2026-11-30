package me.lingci.lib.base.storage.smb

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import jcifs.smb.SmbRandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Test

class SmbSeekableSourceTest {

    @Test
    fun `delegates length seek and read`() {
        val file = mockk<SmbRandomAccessFile>()
        val buffer = ByteArray(16)
        every { file.length() } returns 4096L
        every { file.seek(2048L) } returns Unit
        every { file.read(buffer, 0, 16) } returns 7

        val source = SmbSeekableSource(file)
        assertEquals(4096L, source.length())
        source.seek(2048L)
        assertEquals(7, source.read(buffer, 0, 16))

        verify(exactly = 1) { file.seek(2048L) }
        verify(exactly = 1) { file.read(buffer, 0, 16) }
    }

    @Test
    fun `close is idempotent`() {
        val file = mockk<SmbRandomAccessFile>(relaxed = true)
        val source = SmbSeekableSource(file)

        source.close()
        source.close()

        verify(exactly = 1) { file.close() }
    }
}
