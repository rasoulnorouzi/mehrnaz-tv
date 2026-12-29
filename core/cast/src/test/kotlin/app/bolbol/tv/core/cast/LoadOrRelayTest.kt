package app.bolbol.tv.core.cast

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class LoadOrRelayTest {
    private class Tv(private val plays: (String) -> CastFailure?) : CastLink {
        val asked = mutableListOf<String>()
        override val state = MutableStateFlow(LinkState())
        override suspend fun load(media: LinkMedia) {
            asked += media.videoUrl
            plays(media.videoUrl)?.let { throw CastLinkException(it) }
        }
        override suspend fun play() = Unit
        override suspend fun pause() = Unit
        override suspend fun seekTo(positionMs: Long) = Unit
        override suspend fun close() = Unit
    }

    private val site = "https://cdn/a.mp4"
    private val phone = "http://192.168.1.5:8080/t/film.mp4"
    private fun media(url: String) = LinkMedia("t", "x", null, null, url, phone, null, null, 0)

    @Test fun `keeps the phone's copy as a spare while the TV plays from the site`() = runBlocking {
        val tv = Tv { null }
        assertEquals(phone, tv.loadOrRelay(media(site))?.videoUrl)
        assertEquals(listOf(site), tv.asked)
    }

    @Test fun `a film the TV cannot get from the site goes through the phone`() = runBlocking {
        val tv = Tv { if (it == site) CastFailure.TV_REFUSED else null }
        assertNull(tv.loadOrRelay(media(site)))
        assertEquals(listOf(site, phone), tv.asked)
    }

    @Test fun `no second try when it was already the phone or the TV is gone`() {
        val refuses = Tv { CastFailure.TV_REFUSED }
        assertThrows(CastLinkException::class.java) { runBlocking { refuses.loadOrRelay(media(phone)) } }
        assertEquals(listOf(phone), refuses.asked)
        val gone = Tv { CastFailure.TV_UNREACHABLE }
        assertThrows(CastLinkException::class.java) { runBlocking { gone.loadOrRelay(media(site)) } }
        assertEquals(listOf(site), gone.asked)
    }
}
