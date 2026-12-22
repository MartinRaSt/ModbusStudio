// File: ModbusStudio/app/src/test/java/cz/radvansky/modbusstudio/transport/SerialTimingTest.kt
package cz.radvansky.modbusstudio.transport

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SerialTimingTest {
    @Test
    fun frameGapIsThreeAndHalfCharactersButNeverBelowTheFixedMinimum() {
        assertEquals(129, frameGapMs(300))
        assertEquals(5, frameGapMs(9600))
        assertEquals(3, frameGapMs(19200))
        assertEquals(2, frameGapMs(115200))
        assertEquals(2, frameGapMs(1_000_000))
    }

    @Test
    fun lineTimeIsRoundedUp() {
        assertEquals(37, lineTimeMs(1, 300))
        assertEquals(10, lineTimeMs(8, 9600))
        assertEquals(1, lineTimeMs(8, 1_000_000))
        assertEquals(0, lineTimeMs(0, 9600))
    }

    @Test
    fun silenceIsLongerThanAFullUsbPacketAndTheLatencyTimer() {
        for (baud in listOf(300, 1200, 9600, 115200, 1_000_000)) {
            assertTrue(silenceMs(baud) >= 60 + 64 * 11_000L / baud)
        }
        assertEquals(134, silenceMs(9600))
    }

    @Test
    fun writeTimeoutAllowsTheLongestFrameAtTheLowestRate() {
        assertTrue(writeTimeoutMs(256, 300) > 256 * 11_000 / 300)
    }

    @Test
    fun invalidBaudRateIsRefused() {
        assertThrows(IllegalArgumentException::class.java) { frameGapMs(0) }
    }
}
