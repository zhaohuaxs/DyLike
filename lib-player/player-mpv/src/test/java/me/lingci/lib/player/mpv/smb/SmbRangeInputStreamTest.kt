package me.lingci.lib.player.mpv.smb

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import me.lingci.lib.base.storage.smb.SmbSeekableSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class SmbRangeInputStreamTest {

    @Test
    fun `small consumer reads are backed by one megabyte SMB reads`() {
        val source = mockk<SmbSeekableSource>(relaxed = true)
        every { source.read(any(), any(), any()) } answers {
            val buffer = firstArg<ByteArray>()
            val offset = secondArg<Int>()
            val length = thirdArg<Int>()
            buffer.fill(0x5A, offset, offset + length)
            length
        }

        val input = SmbRangeInputStream(source, SmbSeekableSource.READ_AHEAD_SIZE.toLong() + 1)
        val target = ByteArray(16)
        assertEquals(16, input.read(target, 0, target.size))
        assertArrayEquals(ByteArray(16) { 0x5A }, target)

        verify(exactly = 1) {
            source.read(match { it.size == SmbSeekableSource.READ_AHEAD_SIZE }, 0, SmbSeekableSource.READ_AHEAD_SIZE)
        }
        input.close()
    }
}
