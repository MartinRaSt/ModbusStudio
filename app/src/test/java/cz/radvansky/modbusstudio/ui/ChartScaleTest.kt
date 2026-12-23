// File: ModbusStudio/app/src/test/java/cz/radvansky/modbusstudio/ui/ChartScaleTest.kt
package cz.radvansky.modbusstudio.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZoneOffset

class ChartScaleTest {
    @Test
    fun ticksAreRoundAndEncloseTheData() {
        assertEquals(listOf("0", "20", "40", "60", "80", "100"), axisLabels(niceTicks(3.0, 97.0, 5)))
        assertEquals(listOf("-0.2", "0.0", "0.2", "0.4"), axisLabels(niceTicks(-0.11, 0.35, 3)))
        assertEquals(listOf("4294967290", "4294967292", "4294967294", "4294967296"), axisLabels(niceTicks(4294967290.0, 4294967295.0, 3)))
    }

    @Test
    fun anyRangeGivesAUsableScale() {
        val numbers = listOf(0.0, 1e-9, 5.0, 1e17, 3.4e38, Double.MAX_VALUE, Double.MIN_VALUE)
        for (a in numbers + numbers.map { -it }) for (b in numbers + numbers.map { -it }) for (count in 2..6) {
            if (a > b) continue
            val ticks = niceTicks(a, b, count)
            val name = "$a..$b/$count: $ticks"
            assertTrue(name, ticks.size in 2..count + 3 && ticks.all { it.isFinite() } && ticks.zipWithNext().all { (x, y) -> x < y })
            // A number too small next to the step may be rounded to the edge
            val visible = -1e-9..1 + 1e-9
            assertTrue(name, fraction(a, ticks.first(), ticks.last()) in visible && fraction(b, ticks.first(), ticks.last()) in visible)
            assertEquals(name, ticks.size, axisLabels(ticks).toSet().size)
            assertTrue(name, axisLabels(ticks).all { it.length <= 24 })
        }
    }

    @Test
    fun constantIsInsideTheScale() {
        val ticks = niceTicks(250.0, 250.0, 4)
        assertTrue(ticks.first() < 250 && ticks.last() > 250)
    }

    @Test
    fun timeTicksFollowLocalTime() {
        val zone = ZoneId.of("Asia/Kolkata")
        val from = 1_700_000_123_456L
        val step = timeStep(5 * 3_600_000L, 5)
        assertEquals(3_600_000L, step)
        val ticks = timeTicks(from, from + 5 * 3_600_000L, step, zone)
        assertEquals(5, ticks.size)
        assertTrue(ticks.all { formatTime(it, timePattern(step, 5 * 3_600_000L), zone).endsWith(":00") })
    }

    @Test
    fun everySpanHasATimeTick() {
        for (span in listOf(1L, 7, 49, 50, 999, 1000, 61_000, 3_599_999, 43_200_000, 90_000_000, 400 * 86_400_000L)) for (count in 3..6) for (from in 0L..5000L step 777) {
            val ticks = timeTicks(from, from + span, timeStep(span, count), ZoneOffset.UTC)
            assertTrue("$span/$count/$from: $ticks", ticks.size in 1..count + 1 && ticks.all { it in from..from + span })
        }
    }

    @Test
    fun timePatternShowsWhatDiffers() {
        assertEquals("00:00:01.234", formatTime(1234, timePattern(1, 5), ZoneOffset.UTC))
        assertEquals("00:00:01.2", formatTime(1200, timePattern(200, 900), ZoneOffset.UTC))
        assertEquals("00:01:05", formatTime(65_000, timePattern(5000, 20_000), ZoneOffset.UTC))
        assertEquals("01-02 00:00", formatTime(86_400_000, timePattern(43_200_000, 200_000_000), ZoneOffset.UTC))
    }

    @Test
    fun nearestSampleAlsoWhenTheClockWasChanged() {
        val times = listOf(100L, 200, 1000, 50)
        assertEquals(1, nearestIndex(4, 500) { times[it] })
        assertEquals(2, nearestIndex(4, 9999) { times[it] })
        assertEquals(3, nearestIndex(4, 0) { times[it] })
    }

    @Test
    fun missingValuesSplitTheLine() {
        val values = listOf(null, 1, 2, null, null, 3, null, 4)
        assertEquals(listOf(1..2, 5..5, 7..7), segments(values.size) { values[it] == null })
        assertEquals(emptyList<IntRange>(), segments(3) { true })
        assertEquals(listOf(0..2), segments(3) { false })
    }

    @Test
    fun reductionKeepsPeaks() {
        val values = DoubleArray(5000) { (it % 7).toDouble() }.also { it[1234] = 99.0; it[4321] = -99.0 }
        val kept = reducePoints(0..4999, { it / 50 }, { values[it] })
        assertTrue(kept.size <= 400 && 1234 in kept && 4321 in kept && kept.first() == 0 && kept.last() == 4999)
        assertEquals(kept.sorted().distinct(), kept)
        assertEquals(listOf(3, 4, 5), reducePoints(3..5, { it }, { 1.0 }))
    }
}
