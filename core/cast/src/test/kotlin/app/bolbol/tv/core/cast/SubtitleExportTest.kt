package app.bolbol.tv.core.cast

import app.bolbol.tv.core.player.subtitles.VttParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleExportTest {
    private val track = VttParser.parse(
        "WEBVTT\n\n00:00:01.000 --> 00:00:03.000\nارائه شده توسط وب سايت بلبل جان\n\n" +
            "00:00:05.000 --> 00:00:07.500\nسلام <i>علی</i>\nخوبی؟\n\n01:00:00.000 --> 01:00:02.000\nA &lt; B\n",
    )

    @Test fun `vtt keeps times, drops the site credit, escapes text`() {
        val vtt = SubtitleExport.webVtt(track, 0)
        assertTrue(vtt.startsWith("WEBVTT\n\n00:00:05.000 --> 00:00:07.500\nسلام علی\nخوبی؟\n\n"))
        assertTrue(vtt.contains("01:00:00.000 --> 01:00:02.000\nA &lt; B\n"))
        assertFalse(vtt.contains("بلبل"))
        assertEquals(track.cues, VttParser.parse(vtt).cues)
    }

    @Test fun `srt is utf-8 marked, numbered, comma times, right to left`() {
        val srt = SubtitleExport.srt(track, 1_500)
        assertTrue(srt.startsWith("\uFEFF1\r\n00:00:06,500 --> 00:00:09,000\r\n\u202Bسلام علی\u202C\r\n"))
        assertTrue(srt.contains("\r\n2\r\n01:00:01,500 --> 01:00:03,500\r\n"))
    }

    @Test fun `a cue moved before zero is cut or dropped`() {
        assertTrue(SubtitleExport.webVtt(track, -6_000).contains("00:00:00.000 --> 00:00:01.500"))
        assertFalse(SubtitleExport.webVtt(track, -8_000).contains("سلام"))
    }

    @Test fun `json text cannot break out of a string or a script`() {
        assertEquals("\"a\\\"\\\\\\u000a\\u003c/script>\"", jsonString("a\"\\\n</script>"))
        assertTrue(SubtitleExport.json(track, 0).startsWith("[[5000,7500,\"سلام علی\\u000aخوبی؟\"],"))
    }
}
