package app.bolbol.tv.core.cast

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BrowserLinkTest {
    private val media = LinkMedia("t", "کری", null, null, "https://cdn/a.mp4", "http://p/t/film.mp4", null, null, 65_000)

    @Test fun `waits for the TV, hands over the film once, then mirrors it`() = runTest {
        val link = BrowserLink(backgroundScope, now = { testScheduler.currentTime + 1 })
        link.setSubtitles("[[0,1,\"س\"]]", "{\"on\":1}")
        link.load(media)
        assertEquals(CastPhase.WAITING_FOR_TV, link.state.value.phase)
        val first = link.poll(mapOf("v" to "0", "cv" to "0", "a" to "0", "st" to "idle", "p" to "0", "d" to "0"))
        assertTrue(first.contains("\"src\":[\"https://cdn/a.mp4\",\"http://p/t/film.mp4\"]"))
        assertTrue(first.contains("\"start\":65000"))
        assertTrue(first.contains("\"cues\":[[0,1,\"س\"]]"))
        val second = link.poll(mapOf("v" to "1", "cv" to "1", "a" to "0", "st" to "playing", "p" to "66000", "d" to "600000"))
        assertEquals("{\"v\":1,\"cv\":1,\"cmd\":[]}", second)
        assertEquals(LinkState(CastPhase.PLAYING, 66_000, 600_000), link.state.value)
    }

    @Test fun `commands repeat until confirmed and hold the slider meanwhile`() = runTest {
        val link = BrowserLink(backgroundScope, now = { testScheduler.currentTime + 1 })
        link.load(media)
        val q = mapOf("v" to "1", "cv" to "0", "a" to "0", "st" to "playing", "p" to "1000", "d" to "600000")
        link.poll(q)
        link.seekTo(300_000)
        link.pause()
        assertTrue(link.poll(q).contains("\"cmd\":[{\"n\":1,\"op\":\"seek\",\"t\":300000},{\"n\":2,\"op\":\"pause\",\"t\":0}]"))
        assertEquals(300_000L, link.state.value.positionMs)
        assertFalse(link.poll(q + ("a" to "2") + ("p" to "300100") + ("st" to "paused")).contains("seek"))
        assertEquals(LinkState(CastPhase.PAUSED, 300_100, 600_000), link.state.value)
    }

    @Test fun `a closed page keeps the place and a reopened one continues there`() = runTest {
        val link = BrowserLink(backgroundScope, now = { testScheduler.currentTime + 1 })
        link.load(media)
        link.poll(mapOf("v" to "1", "st" to "playing", "p" to "90000", "d" to "600000"))
        advanceTimeBy(15_000)
        assertEquals(CastPhase.WAITING_FOR_TV, link.state.value.phase)
        assertTrue(link.poll(mapOf("v" to "0")).contains("\"start\":90000"))
    }
}
