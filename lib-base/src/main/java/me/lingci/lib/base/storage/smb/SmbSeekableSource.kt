package me.lingci.lib.base.storage.smb

import jcifs.smb.SmbException
import jcifs.smb.SmbFile
import jcifs.smb.SmbRandomAccessFile
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

class SmbSeekableSource internal constructor(
    private val randomAccessFile: SmbRandomAccessFile
) : Closeable {

    private val closed = AtomicBoolean(false)

    fun length(): Long = wrapErrors { randomAccessFile.length() }

    fun seek(position: Long) = wrapErrors { randomAccessFile.seek(position) }

    fun read(buffer: ByteArray, offset: Int, length: Int): Int = wrapErrors {
        randomAccessFile.read(buffer, offset, length)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            randomAccessFile.close()
        } catch (_: Exception) {
        }
    }

    private inline fun <T> wrapErrors(block: () -> T): T {
        return try {
            block()
        } catch (error: SmbException) {
            throw IOException("SMB source operation failed", error)
        }
    }

    companion object {
        val READ_AHEAD_SIZE = 1024 * 1024

        fun open(smbUri: String, headers: Map<String, String>?): SmbSeekableSource {
            return try {
                val smbFile = SmbFile(smbUri, SmbAuthContexts.fromHeaders(headers))
                SmbSeekableSource(SmbRandomAccessFile(smbFile, "r"))
            } catch (error: SmbException) {
                throw IOException("Failed to open SMB source", error)
            }
        }
    }
}
