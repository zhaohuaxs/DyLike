package me.lingci.lib.player.mpv.smb

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class SmbStream(
    val streamId: String,
    val smbUri: String,
    val headers: Map<String, String>,
    val length: Long,
    val lastAccessAt: Long,
    val activeRequests: Int = 0,
    /**
     * 由播放器显式持有（register 返回、release 回收）。
     * TTL 不能清理这类流：暂停时没有 HTTP 请求，但用户随时可能恢复播放或拖动。
     */
    val pinned: Boolean = true,
    /** 是否被 HTTP 请求真正取用过；只用于判定「注册后从未起播」的残留。 */
    val everRequested: Boolean = false
)

class SmbStreamRegistry(
    private val now: () -> Long = System::currentTimeMillis,
    private val ttlMillis: Long = DEFAULT_TTL_MS
) {

    private val streams = ConcurrentHashMap<String, SmbStream>()

    fun register(
        smbUri: String,
        headers: Map<String, String>?,
        length: Long,
        pinned: Boolean = true
    ): SmbStream {
        require(length >= 0) { "SMB stream length must not be negative" }
        val stream = SmbStream(
            streamId = UUID.randomUUID().toString(),
            smbUri = smbUri,
            headers = headers?.toMap().orEmpty(),
            length = length,
            lastAccessAt = now(),
            pinned = pinned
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
            stream.copy(
                lastAccessAt = now(),
                activeRequests = stream.activeRequests + 1,
                everRequested = true
            )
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

    /**
     * 只回收真正的泄漏：无人持有（unpinned）或注册后从未被请求过的流。
     *
     * 已被播放器持有点亮过请求的流即使长时间空闲（暂停、后台）也保留，
     * 否则暂停超过 TTL 后恢复播放 / 拖动会直接拿到 404。
     */
    fun purgeExpired(): Int {
        val currentTime = now()
        var removed = 0
        streams.forEach { (streamId, stream) ->
            val idle = currentTime - stream.lastAccessAt >= ttlMillis
            val reclaimable = !stream.pinned || !stream.everRequested
            if (stream.activeRequests == 0 && idle && reclaimable) {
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
