package app.bolbol.tv.core.cast

import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanMediaServerTest {
    private val film = ByteArray(300_000) { (it * 31 + it / 251).toByte() }
    private val http = OkHttpClient()
    private val server = LanMediaServer({ "127.0.0.1" }, ports = listOf(0))
    private val cdn = MockWebServer()
    private val cdnRequests = AtomicInteger()

    @After fun tearDown() {
        server.stop()
        cdn.close()
    }

    /** A CDN with ranges that drops the connection part-way through every answer longer than [cutAfter]. */
    private fun startCdn(cutAfter: Int = Int.MAX_VALUE): MediaSource {
        cdn.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                cdnRequests.incrementAndGet()
                val range = ByteRange.parse(request.headers["Range"])!!
                if (range.start >= film.size) return MockResponse(code = 416).newBuilder().addHeader("Content-Range", "bytes */${film.size}").build()
                val end = (range.endInclusive ?: (film.size - 1L)).toInt().coerceAtMost(film.size - 1)
                val part = film.copyOfRange(range.start.toInt(), end + 1)
                val builder = MockResponse.Builder().code(206).addHeader("Content-Range", "bytes ${range.start}-$end/${film.size}")
                if (part.size > cutAfter) {
                    builder.body(Buffer().write(part, 0, cutAfter)).setHeader("Content-Length", part.size.toString())
                        .onResponseEnd(SocketEffect.ShutdownConnection)
                } else {
                    builder.body(Buffer().write(part))
                }
                return builder.build()
            }
        }
        cdn.start()
        return HttpMediaSource(http, cdn.url("/a.mp4").toString(), sleep = {})
    }

    private fun get(url: String, method: String = "GET", vararg headers: Pair<String, String>): Response =
        http.newCall(Request.Builder().url(url).method(method, null).apply { headers.forEach { header(it.first, it.second) } }.build()).execute()

    @Test fun `relays the whole film and a range`() {
        server.start()
        val m = server.publish(startCdn(), "WEBVTT\n", "1\r\n")
        get(server.videoUrl(m)).use {
            assertEquals(200, it.code)
            assertEquals("*", it.header("Access-Control-Allow-Origin"))
            assertEquals(server.srtUrl(m), it.header("CaptionInfo.sec"))
            assertArrayEquals(film, it.body.bytes())
        }
        get(server.videoUrl(m), "GET", "Range" to "bytes=1000-1999").use {
            assertEquals(206, it.code)
            assertEquals("bytes 1000-1999/300000", it.header("Content-Range"))
            assertArrayEquals(film.copyOfRange(1000, 2000), it.body.bytes())
        }
        get(server.videoUrl(m), "GET", "Range" to "bytes=300000-").use { assertEquals(416, it.code) }
    }

    @Test fun `a dropped CDN connection is picked up where it stopped`() {
        server.start()
        val m = server.publish(startCdn(cutAfter = 40_000), null, null)
        get(server.videoUrl(m)).use { assertArrayEquals(film, it.body.bytes()) }
        assertTrue(cdnRequests.get() >= 8)
    }

    @Test fun `HEAD answers the size without a body`() {
        server.start()
        val m = server.publish(startCdn(), null, null)
        get(server.videoUrl(m), "HEAD").use {
            assertEquals(200, it.code)
            assertEquals("300000", it.header("Content-Length"))
            assertNull(it.header("CaptionInfo.sec"))
        }
    }

    @Test fun `serves a saved copy`() {
        val file = File.createTempFile("film", ".mp4").apply { writeBytes(film); deleteOnExit() }
        server.start()
        val m = server.publish(FileMediaSource(file), null, null)
        get(server.videoUrl(m), "GET", "Range" to "bytes=299990-").use { assertArrayEquals(film.copyOfRange(299_990, 300_000), it.body.bytes()) }
    }

    @Test fun `subtitles are found only under the secret path, the page only in a browser session`() {
        val base = server.start()!!
        val m = server.publish(startCdn(), "WEBVTT\n\nسلام", null)
        get(server.vttUrl(m)).use {
            assertEquals("text/vtt; charset=utf-8", it.header("Content-Type"))
            assertEquals("WEBVTT\n\nسلام", it.body.string())
        }
        get(server.srtUrl(m)).use { assertEquals(404, it.code) }
        get("$base/guess/film.vtt").use { assertEquals(404, it.code) }
        get("$base/").use { assertEquals(404, it.code) }
        get(server.vttUrl(m), "GET", "Host" to "evil.example").use { assertEquals(403, it.code) }
        val next = server.publish(FileMediaSource(File("/none")), null, null)
        get(server.vttUrl(m)).use { assertEquals("the old film's path is dead", 404, it.code) }
        assertTrue(next.token != m.token)
    }

    @Test fun `ranges`() {
        assertEquals(ByteRange(0, null), ByteRange.parse("bytes=0-"))
        assertEquals(ByteRange(5, 9), ByteRange.parse("bytes=5-9"))
        for (bad in listOf(null, "", "bytes=-5", "bytes=9-5", "bytes=1-2,4-5", "items=1-2", "bytes=a-")) assertNull(ByteRange.parse(bad))
    }
}
