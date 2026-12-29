package app.bolbol.tv.core.cast

import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaTest {
    private val lg = """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device>
        <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>[LG] webOS TV &amp; Co</friendlyName>
        <manufacturer>LG Electronics</manufacturer><modelName>OLED55</modelName><UDN>uuid:1</UDN><serviceList>
        <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType><controlURL>/rc</controlURL></service>
        <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType><controlURL>/AVTransport/x/control.xml</controlURL></service>
        </serviceList></device></root>"""
    private val media = LinkMedia("t", "کری & <x>", "قسمت ۱", null, "https://cdn/a.mp4", "http://192.168.1.5:8080/t/film.mp4", null, "http://192.168.1.5:8080/t/film.srt", 65_000)

    @Test fun `reads a TV description`() {
        val d = Dlna.parseDevice(lg, "http://192.168.1.9:1234/desc.xml")!!
        assertEquals(DlnaDevice("uuid:1", "[LG] webOS TV & Co", "LG Electronics OLED55", "http://192.168.1.9:1234/AVTransport/x/control.xml"), d)
        assertNull(Dlna.parseDevice(lg.replace("AVTransport:1", "Other:1"), "http://192.168.1.9:1234/desc.xml"))
        assertNull(Dlna.parseDevice(lg.replace("/AVTransport/x/control.xml", "http://evil.example/c"), "http://192.168.1.9:1234/desc.xml"))
        assertNull(Dlna.parseDevice("<!DOCTYPE x>$lg", "http://192.168.1.9/"))
        assertNull(Dlna.parseDevice("junk", "http://192.168.1.9/"))
    }

    @Test fun `accepts only a location on the answering host`() {
        val answer = "HTTP/1.1 200 OK\r\nLocation: http://192.168.1.9:1/d.xml\r\n\r\n"
        assertEquals("http://192.168.1.9:1/d.xml", Dlna.locationOf(answer, "192.168.1.9"))
        assertNull(Dlna.locationOf(answer, "192.168.1.8"))
        assertNull(Dlna.locationOf("NOTIFY * HTTP/1.1\r\nLocation: http://192.168.1.9:1/d.xml\r\n", "192.168.1.9"))
    }

    @Test fun `times`() {
        assertEquals(3_723_000L, Dlna.parseTime("1:02:03"))
        assertEquals(3_723_450L, Dlna.parseTime("01:02:03.450"))
        for (bad in listOf(null, "", "NOT_IMPLEMENTED", "1:2", "0:61:00")) assertNull(Dlna.parseTime(bad))
        assertEquals("01:02:03", Dlna.formatTime(3_723_900))
    }

    // ---- against a fake TV ----

    private val tv = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val actions = CopyOnWriteArrayList<String>()

    @Volatile private var transport = "NO_MEDIA_PRESENT"

    @Volatile private var position = 0L

    /** The film ends right after the TV said it is playing. */
    @Volatile private var endAfterNextAnswer = false
    private var uriBody = ""
    private var refuse = false

    @After fun tearDown() {
        scope.cancel()
        tv.close()
    }

    private fun startTv(): DlnaLink {
        tv.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val action = request.headers["SOAPACTION"]!!.trim('"').substringAfter('#')
                val body = request.body!!.utf8()
                if (!action.startsWith("Get")) actions += action
                if (refuse && action == "SetAVTransportURI") return MockResponse(code = 500, body = "<x><errorCode>714</errorCode></x>")
                var out = ""
                when (action) {
                    "SetAVTransportURI" -> { uriBody = body; transport = "STOPPED" }
                    "Play" -> transport = "PLAYING"
                    "Pause" -> transport = "PAUSED_PLAYBACK"
                    "Stop" -> transport = "STOPPED"
                    "Seek" -> position = Dlna.parseTime(Dlna.responseValue(body, "Target"))!!
                    "GetTransportInfo" -> {
                        out = "<CurrentTransportState>$transport</CurrentTransportState>"
                        if (endAfterNextAnswer) { position = 0; transport = "STOPPED" }
                    }
                    "GetPositionInfo" -> out = "<TrackDuration>0:10:00</TrackDuration><RelTime>${Dlna.formatTime(position)}</RelTime>"
                }
                return MockResponse(body = "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body><u:${action}Response xmlns:u=\"${Dlna.AV_TRANSPORT}\">$out</u:${action}Response></s:Body></s:Envelope>")
            }
        }
        tv.start()
        return DlnaLink(tv.url("/c").toString(), OkHttpClient(), scope, pollMs = 20)
    }

    private suspend fun DlnaLink.await(what: (LinkState) -> Boolean): LinkState = withTimeout(5_000) { state.first(what) }

    @Test fun `plays from the saved place with the subtitle, pauses, seeks, finishes`() = runBlocking {
        val link = startTv()
        link.load(media)
        link.await { it.phase == CastPhase.PLAYING && it.positionMs == 65_000L }
        assertEquals(listOf("Stop", "SetAVTransportURI", "Play", "Seek"), actions.toList())
        val didl = Dlna.responseValue(uriBody, "CurrentURIMetaData")!!
        assertEquals("کری & <x> · قسمت ۱", Dlna.responseValue(didl, "title"))
        assertEquals(media.srtUrl, Dlna.responseValue(didl, "CaptionInfoEx"))
        assertTrue(didl.contains("pv:subtitleFileUri=\"${media.srtUrl}\""))
        link.pause()
        link.await { it.phase == CastPhase.PAUSED && it.durationMs == 600_000L }
        link.play()
        link.seekTo(595_000)
        link.await { it.phase == CastPhase.PLAYING && it.positionMs == 595_000L }
        endAfterNextAnswer = true
        assertEquals(600_000L, link.await { it.phase == CastPhase.ENDED }.positionMs)
    }

    @Test fun `stopping with the TV's own remote ends the session, not the film`() = runBlocking {
        val link = startTv()
        link.load(media)
        link.await { it.phase == CastPhase.PLAYING && it.positionMs == 65_000L }
        transport = "STOPPED"
        val s = link.await { it.closedByTv }
        assertEquals(65_000L, s.positionMs)
    }

    @Test fun `a TV that refuses the film says so`() = runBlocking {
        refuse = true
        val link = startTv()
        val e = runCatching { link.load(media) }.exceptionOrNull() as CastLinkException
        assertEquals(CastFailure.TV_REFUSED, e.failure)
    }

    @Test fun `a TV that is gone says so`() = runBlocking {
        val link = startTv()
        tv.close()
        val e = runCatching { link.load(media) }.exceptionOrNull() as CastLinkException
        assertEquals(CastFailure.TV_UNREACHABLE, e.failure)
    }
}
