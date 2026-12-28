package app.bolbol.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class BoxDisplayTest {
    @Test
    fun everyScreenGetsTheTvCanvas() {
        assertEquals(320, BoxDisplay.tvDensityDpi(1920, 1080))
        assertEquals(213, BoxDisplay.tvDensityDpi(1280, 720))
        assertEquals(640, BoxDisplay.tvDensityDpi(3840, 2160))
    }

    @Test
    fun aBoxThatReportsPortraitIsTreatedAsLandscape() {
        assertEquals(320, BoxDisplay.tvDensityDpi(1080, 1920))
    }
}
