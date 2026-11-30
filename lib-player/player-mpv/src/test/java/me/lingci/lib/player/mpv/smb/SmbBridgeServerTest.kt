package me.lingci.lib.player.mpv.smb

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import me.lingci.lib.base.storage.smb.SmbSeekableSource
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.URL

class SmbBridgeServerTest {

    private lateinit var registry: SmbStreamRegistry
    private lateinit var source: SmbSeekableSource
    private lateinit var server: SmbBridgeServer
    private lateinit var stream: SmbStream

    @Before
    fun setUp() {
        registry = SmbStreamRegistry()
        source = mockk(relaxed = true)
        var position = 0L
        every { source.length() } returns 10L
        every { source.seek(any()) } answers { position = firstArg() }
        every { source.read(any(), any(), any()) } answers {
            val buffer = firstArg<ByteArray>()
            val offset = secondArg<Int>()
            val length = thirdArg<Int>()
            for (index in 0 until length) {
                buffer[offset + index] = ((position + index) % 256).toByte()
            }
            position += length
            length
        }
        stream = registry.register("smb://server/share/a.bin", null, 10L)
        server = SmbBridgeServer(registry, sourceOpener = { source }, logger = {})
        server.start(0, false)
    }

    @After
    fun tearDown() {
        server.stop()
    }

    @Test
    fun `head reports full length without reading body`() {
        val response = request("HEAD", null)
        assertEquals(200, response.status)
        assertEquals("10", response.headers["Content-Length"])
        assertEquals("bytes", response.headers["Accept-Ranges"])
        assertEquals(0, response.body.size)
    }

    @Test
    fun `full and partial get return exact bytes`() {
        val full = request("GET", null)
        assertEquals(200, full.status)
        assertArrayEquals(byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9), full.body)

        val partial = request("GET", "bytes=3-5")
        assertEquals(206, partial.status)
        assertEquals("bytes 3-5/10", partial.headers["Content-Range"])
        assertEquals("3", partial.headers["Content-Length"])
        assertArrayEquals(byteArrayOf(3, 4, 5), partial.body)
        assertEquals(0, registry.find(stream.streamId)?.activeRequests)
        verify(exactly = 1) { source.seek(3L) }
    }

    @Test
    fun `suffix invalid and unknown stream responses are correct`() {
        val suffix = request("GET", "bytes=-3")
        assertEquals(206, suffix.status)
        assertArrayEquals(byteArrayOf(7, 8, 9), suffix.body)

        val invalid = request("GET", "bytes=10-")
        assertEquals(416, invalid.status)
        assertEquals("bytes */10", invalid.headers["Content-Range"])

        val unknown = request("GET", null, "missing")
        assertEquals(404, unknown.status)
    }

    private fun request(method: String, range: String?, streamId: String = stream.streamId): TestResponse {
        val connection = URL("${server.baseUrl()}/s/$streamId").openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.connectTimeout = 3000
        connection.readTimeout = 3000
        range?.let { connection.setRequestProperty("Range", it) }
        val status = connection.responseCode
        val body = if (status in 200..299) {
            connection.inputStream.use { it.readBytes() }
        } else {
            connection.errorStream?.use { it.readBytes() } ?: ByteArray(0)
        }
        val headers = connection.headerFields.mapValues { it.value.lastOrNull().orEmpty() }
        connection.disconnect()
        return TestResponse(status, headers, body)
    }

    private data class TestResponse(
        val status: Int,
        val headers: Map<String, String>,
        val body: ByteArray
    )
}
