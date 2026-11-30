package me.lingci.lib.player.mpv.smb

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class SmbStream(
    val streamId: String,
    val smbUri: String,
    val headers: Map<String, String>,
    val length: Long,
    val lastAccessAt: Long,
    val activeRequests: Int = 0
)

class SmbStreamRegistry(
    private val now: () -> Long = System::currentTimeMillis,
    private val ttlMillis: Long = DEFAULT_TTL_MS
) {

    private val streams = ConcurrentHashMap<String, SmbStream>()

    fun register(smbUri: String, headers: Map<String, String>?, length: Long): SmbStream {
        require(length >= 0) { "SMB stream length must not be negative" }
        val stream = SmbStream(
            streamId = UUID.randomUUID().toString(),
            smbUri = smbUri,
            headers = headers?.toMap().orEmpty(),
            length = length,
            lastAccessAt = now()
        )
        streams[stream.streamId] = stream
        return stream
    }

    fun find(streamId: String): SmbStream? {
        return streams.computeIfPresent(streamId) { _, stream ->
            stream.copy(lastAccessAt = now())
        }
    }

    fun acquire(streamId: String): SmbStream? {
        return streams.computeIfPresent(streamId) { _, stream ->
            stream.copy(lastAccessAt = now(), activeRequests = stream.activeRequests + 1)
        }
    }

    fun endRequest(streamId: String) {
        streams.computeIfPresent(streamId) { _, stream ->
            stream.copy(
                lastAccessAt = now(),
                activeRequests = (stream.activeRequests - 1).coerceAtLeast(0)
            )
        }
    }

    fun contains(streamId: String): Boolean = streams.containsKey(streamId)

    fun release(streamId: String): SmbStream? = streams.remove(streamId)

    fun releaseByUrl(url: String): SmbStream? {
        val streamId = url.substringBefore('?').trimEnd('/').substringAfterLast('/')
        return streamId.takeIf { it.isNotEmpty() }?.let(::release)
    }

    fun purgeExpired(): Int {
        val currentTime = now()
        var removed = 0
        streams.forEach { (streamId, stream) ->
            if (stream.activeRequests == 0 && currentTime - stream.lastAccessAt >= ttlMillis) {
                if (streams.remove(streamId, stream)) removed++
            }
        }
        return removed
    }

    fun clear(): List<SmbStream> {
        val snapshot = streams.values.toList()
        streams.clear()
        return snapshot
    }

    fun size(): Int = streams.size

    companion object {
        const val DEFAULT_TTL_MS = 30L * 60L * 1000L
    }
}
