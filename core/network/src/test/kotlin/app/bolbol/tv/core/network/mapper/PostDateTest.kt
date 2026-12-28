package app.bolbol.tv.core.network.mapper

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class PostDateTest {
    private fun utc(iso: String) = Instant.parse(iso).epochSecond

    @Test
    fun readsTheSiteTimeAsUtc() {
        assertEquals(utc("2026-10-23T18:35:54Z"), parsePostDate("2026-10-23 18:35:54"))
        assertEquals(utc("2026-10-23T18:35:00Z"), parsePostDate("2026-10-23T18:35"))
        assertEquals(utc("2024-02-29T00:00:00Z"), parsePostDate("2024-02-29 00:00:00"))
    }

    @Test
    fun absentOrImpossibleDatesAreZero() {
        for (bad in listOf("", "0000-00-00 00:00:00", "2026-13-01 10:00:00", "2025-02-29 10:00:00", "2026-10-23 25:00:00")) {
            assertEquals(bad, 0L, parsePostDate(bad))
        }
    }
}
