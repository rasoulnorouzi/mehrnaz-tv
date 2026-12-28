package app.bolbol.tv.core.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerTuningTest {
    private val mb = 1024 * 1024

    @Test
    fun smallHeapsGetASmallerBuffer() {
        assertEquals(32 * mb, PlayerTuning.targetBufferBytes(memoryClassMb = 96))
    }

    @Test
    fun theTvKeepsTheFullCap() {
        assertEquals(PlayerTuning.TARGET_BUFFER_BYTES, PlayerTuning.targetBufferBytes(memoryClassMb = 192))
        assertEquals(PlayerTuning.TARGET_BUFFER_BYTES, PlayerTuning.targetBufferBytes(memoryClassMb = 512))
    }
}
