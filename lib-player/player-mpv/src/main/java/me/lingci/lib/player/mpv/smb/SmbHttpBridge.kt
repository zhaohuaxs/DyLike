package me.lingci.lib.player.mpv.smb

import fi.iki.elonen.NanoHTTPD
import me.lingci.lib.base.storage.smb.SmbErrors
import me.lingci.lib.base.storage.smb.SmbErrorType
import me.lingci.lib.base.storage.smb.SmbSeekableSource
import xyz.doikki.videoplayer.util.L
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object SmbHttpBridge {

    private const val HOST = "127.0.0.1"
    private const val SOCKET_READ_TIMEOUT = 15_000
    private const val CLEANUP_INTERVAL_MS = 60_000L

    data class BridgeStream(
        val streamId: String,
        val url: String
    )

    private val lock = Any()
    private val registry = SmbStreamRegistry()
    private var server: SmbBridgeServer? = null
    private var cleanupExecutor: ScheduledExecutorService? = null

    fun register(smbUri: String, headers: Map<String, String>?): BridgeStream {
        val length = SmbSeekableSource.open(smbUri, headers).use { it.length() }
        synchronized(lock) {
            ensureServerStarted()
            val stream = registry.register(smbUri, headers, length)
            val activeServer = server ?: error("SMB bridge server not started")
            L.d("SMB_BRIDGE register streamId=${stream.streamId} streams=${registry.size()} bytes=${stream.length}")
            return BridgeStream(stream.streamId, "${activeServer.baseUrl()}/s/${stream.streamId}")
        }
    }

    fun release(streamId: String) {
        synchronized(lock) {
            val removed = registry.release(streamId) ?: return
            L.d("SMB_BRIDGE release streamId=${removed.streamId} streams=${registry.size()}")
        }
    }

    fun releaseByUrl(url: String) {
        val streamId = streamIdFromUrl(url) ?: return
        synchronized(lock) {
            val removed = registry.release(streamId) ?: return
            L.d("SMB_BRIDGE release streamId=${removed.streamId} streams=${registry.size()}")
        }
    }

    fun streamIdFromUrl(url: String?): String? {
        val uri = try {
            java.net.URI(url ?: return null)
        } catch (_: Exception) {
            return null
        }
        if (uri.scheme != "http" || uri.host != HOST) return null
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        val path = uri.path ?: return null
        if (!path.startsWith("/s/")) return null
        val streamId = path.removePrefix("/s/")
        if (streamId.isEmpty() || streamId.contains('/')) return null
        return runCatching { java.util.UUID.fromString(streamId).toString() }.getOrNull()
    }

    fun contains(streamId: String): Boolean = synchronized(lock) { registry.contains(streamId) }

    fun shutdown() {
        synchronized(lock) {
            server?.stop()
            server = null
            cleanupExecutor?.shutdownNow()
            cleanupExecutor = null
            val removed = registry.clear()
            L.d("SMB_BRIDGE shutdown streams=${removed.size}")
        }
    }

    fun activeStreamCount(): Int = synchronized(lock) { registry.size() }

    private fun ensureServerStarted() {
        if (server != null) return
        val started = SmbBridgeServer(registry)
        started.start(SOCKET_READ_TIMEOUT, false)
        server = started
        if (cleanupExecutor == null) {
            cleanupExecutor = Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "smb-bridge-ttl").apply { isDaemon = true }
            }.also { executor ->
                executor.scheduleWithFixedDelay({
                    try {
                        val removed = registry.purgeExpired()
                        if (removed > 0) L.d("SMB_BRIDGE ttl removed=$removed streams=${registry.size()}")
                    } catch (error: Exception) {
                        L.w("SMB_BRIDGE ttl cleanup failed: ${error.javaClass.simpleName}")
                    }
                }, CLEANUP_INTERVAL_MS, CLEANUP_INTERVAL_MS, TimeUnit.MILLISECONDS)
            }
        }
    }
}

internal class SmbBridgeServer(
    private val registry: SmbStreamRegistry,
    private val sourceOpener: (SmbStream) -> SmbSeekableSource = { stream ->
        SmbSeekableSource.open(stream.smbUri, stream.headers)
    },
    private val logger: (String) -> Unit = L::d
) : NanoHTTPD(SmbHttpBridgeHost, 0) {

    fun baseUrl(): String = "http://$SmbHttpBridgeHost:${listeningPort}"

    override fun serve(session: IHTTPSession): Response {
        if (session.remoteIpAddress != SmbHttpBridgeHost) {
            logger("SMB_BRIDGE reject nonLoopback")
            return emptyResponse(Response.Status.FORBIDDEN)
        }
        if (session.method != Method.GET && session.method != Method.HEAD) {
            return emptyResponse(Response.Status.METHOD_NOT_ALLOWED).apply {
                addHeader("Allow", "GET, HEAD")
            }
        }

        val streamId = session.uri.substringBefore('?')
            .takeIf { it.startsWith("/s/") }
            ?.removePrefix("/s/")
            ?.takeIf { it.isNotEmpty() && !it.contains('/') }
        val stream = streamId?.let(registry::acquire)
            ?: return logResponse("unknown", Response.Status.NOT_FOUND, null, null, emptyResponse(Response.Status.NOT_FOUND))

        var requestTransferred = false
        var requestStart: Long? = null
        var requestEnd: Long? = null
        return try {
            val parsed = HttpRangeParser.parse(header(session.headers, "Range"), stream.length)
            if (parsed == ParsedHttpRange.Unsatisfiable) {
                return logResponse(
                    stream.streamId,
                    Response.Status.RANGE_NOT_SATISFIABLE,
                    null,
                    null,
                    emptyResponse(Response.Status.RANGE_NOT_SATISFIABLE).apply {
                        addHeader("Content-Range", "bytes */${stream.length}")
                    }
                )
            }

            val start = when (parsed) {
                is ParsedHttpRange.Full -> 0L
                is ParsedHttpRange.Partial -> parsed.start
                ParsedHttpRange.Unsatisfiable -> 0L
            }
            val responseLength = when (parsed) {
                is ParsedHttpRange.Full -> parsed.size
                is ParsedHttpRange.Partial -> parsed.length
                ParsedHttpRange.Unsatisfiable -> 0L
            }
            val status = if (parsed is ParsedHttpRange.Partial) {
                Response.Status.PARTIAL_CONTENT
            } else {
                Response.Status.OK
            }
            val end = start + responseLength - 1
            requestStart = start
            requestEnd = end

            if (session.method == Method.HEAD) {
                return logResponse(
                    stream.streamId,
                    status,
                    start,
                    end,
                    mediaResponse(status, ByteArrayInputStream(ByteArray(0)), responseLength).apply {
                        if (status == Response.Status.PARTIAL_CONTENT) {
                            addHeader("Content-Range", "bytes $start-$end/${stream.length}")
                        }
                    }
                )
            }

            val source = sourceOpener(stream)
            try {
                if (start > 0) source.seek(start)
                val input = SmbRangeInputStream(
                    source = source,
                    remaining = responseLength,
                    onError = { error ->
                        logger(
                            "SMB_BRIDGE readError streamId=${stream.streamId} " +
                                "type=${SmbErrors.classify(error)}"
                        )
                    },
                    onClose = { registry.endRequest(stream.streamId) }
                )
                val response = mediaResponse(status, input, responseLength).apply {
                    if (status == Response.Status.PARTIAL_CONTENT) {
                        addHeader("Content-Range", "bytes $start-$end/${stream.length}")
                    }
                }
                val logged = logResponse(stream.streamId, status, start, end, response)
                requestTransferred = true
                logged
            } catch (error: Exception) {
                source.close()
                throw error
            }
        } catch (error: Exception) {
            val responseStatus = when (SmbErrors.classify(error)) {
                SmbErrorType.AUTH -> Response.Status.UNAUTHORIZED
                SmbErrorType.NOT_FOUND -> Response.Status.NOT_FOUND
                SmbErrorType.NETWORK -> GatewayTimeout
                SmbErrorType.UNKNOWN -> Response.Status.INTERNAL_ERROR
            }
            logResponse(stream.streamId, responseStatus, requestStart, requestEnd, emptyResponse(responseStatus))
        } finally {
            if (!requestTransferred) registry.endRequest(stream.streamId)
        }
    }

    private fun mediaResponse(status: Response.Status, input: InputStream, length: Long): Response {
        return NanoHTTPD.newFixedLengthResponse(status, MIME_OCTET_STREAM, input, length).apply {
            addHeader("Accept-Ranges", "bytes")
            addHeader("Cache-Control", "no-store")
        }
    }

    private fun emptyResponse(status: NanoHTTPD.Response.IStatus): Response {
        return NanoHTTPD.newFixedLengthResponse(
            status,
            MIME_PLAINTEXT,
            ByteArrayInputStream(ByteArray(0)),
            0
        ).apply {
            addHeader("Cache-Control", "no-store")
        }
    }

    private fun logResponse(
        streamId: String,
        status: NanoHTTPD.Response.IStatus,
        start: Long?,
        end: Long?,
        response: Response
    ): Response {
        logger(
            "SMB_BRIDGE request streamId=$streamId status=${status.requestStatus} " +
                "start=${start ?: "-"} end=${end ?: "-"} streams=${registry.size()}"
        )
        return response
    }

    private fun header(headers: Map<String, String>, name: String): String? {
        return headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }

    private companion object {
        const val MIME_OCTET_STREAM = "application/octet-stream"
        const val MIME_PLAINTEXT = "text/plain"
    }
}

private const val SmbHttpBridgeHost = "127.0.0.1"

private object GatewayTimeout : NanoHTTPD.Response.IStatus {
    override fun getDescription(): String = "504 Gateway Timeout"
    override fun getRequestStatus(): Int = 504
}

internal class SmbRangeInputStream(
    private val source: SmbSeekableSource,
    remaining: Long,
    private val onError: (Throwable) -> Unit = {},
    private val onClose: () -> Unit = {}
) : InputStream() {

    private val buffer = ByteArray(SmbSeekableSource.READ_AHEAD_SIZE)
    private val closed = AtomicBoolean(false)
    private var bufferOffset = 0
    private var bufferLength = 0
    private var remaining = remaining.coerceAtLeast(0)

    override fun read(): Int {
        val single = ByteArray(1)
        return if (read(single, 0, 1) == 1) single[0].toInt() and 0xFF else -1
    }

    override fun read(target: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return -1
        val requested = minOf(length.toLong(), remaining).toInt()
        var copied = 0
        while (copied < requested) {
            if (bufferOffset >= bufferLength && !fillBuffer()) {
                return if (copied > 0) copied else -1
            }
            val count = minOf(requested - copied, bufferLength - bufferOffset)
            System.arraycopy(buffer, bufferOffset, target, offset + copied, count)
            bufferOffset += count
            copied += count
            remaining -= count
        }
        if (remaining == 0L) close()
        return copied
    }

    private fun fillBuffer(): Boolean {
        val wanted = minOf(SmbSeekableSource.READ_AHEAD_SIZE.toLong(), remaining).toInt()
        if (wanted <= 0) return false
        var filled = 0
        return try {
            while (filled < wanted) {
                val read = source.read(buffer, filled, wanted - filled)
                if (read <= 0) break
                filled += read
            }
            if (filled <= 0) {
                close()
                false
            } else {
                bufferOffset = 0
                bufferLength = filled
                true
            }
        } catch (error: Exception) {
            onError(error)
            close()
            throw IOException("SMB range read failed", error)
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            source.close()
        } finally {
            onClose()
        }
    }
}
