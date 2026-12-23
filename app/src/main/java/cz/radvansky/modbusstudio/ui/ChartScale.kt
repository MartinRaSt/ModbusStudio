// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/ChartScale.kt
package cz.radvansky.modbusstudio.ui

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

const val EXACT_TIME = "HH:mm:ss.SSS"
private const val DAY_MS = 86_400_000L

/** Round numbers about [count] steps apart, the first and the last enclose [min] and [max]. */
fun niceTicks(min: Double, max: Double, count: Int): List<Double> {
    val size = maxOf(abs(min), abs(max))
    // A constant is drawn in the middle; a difference lost in rounding counts as a constant
    val pad = if (max / 2 - min / 2 > size * 1e-12) 0.0 else if (size == 0.0) 1.0 else size * 0.05
    val lo = (min - pad).coerceAtLeast(-Double.MAX_VALUE)
    val hi = (max + pad).coerceAtMost(Double.MAX_VALUE)
    // Divided first, the difference of extreme values would overflow
    val raw = maxOf(hi / count - lo / count, 1e-300)
    val power = 10.0.pow(floor(log10(raw)))
    val step = (power * listOf(1.0, 2.0, 5.0, 10.0).first { it >= raw / power * 0.999999 || it == 10.0 }).coerceAtMost(1e308)
    val first = floor(lo / step)
    return List((ceil(hi / step) - first).toInt() + 1) { ((first + it) * step).coerceIn(-Double.MAX_VALUE, Double.MAX_VALUE) }
}

/** Position of [value] between [from] = 0 and [to] = 1, safe for the largest numbers. */
fun fraction(value: Double, from: Double, to: Double): Double = (value / 2 - from / 2) / (to / 2 - from / 2)

/** All labels of an axis have the same number of decimal places. */
fun axisLabels(ticks: List<Double>): List<String> {
    val size = ticks.maxOf { abs(it) }
    val stepPower = floor(log10(ticks[1] - ticks[0]) + 1e-9).toInt()
    if (size < 1e10 && stepPower >= -6) {
        return ticks.map { BigDecimal(it).setScale(maxOf(0, -stepPower), RoundingMode.HALF_UP).toPlainString() }
    }
    val digits = (floor(log10(size)).toInt() - stepPower).coerceIn(0, 15)
    return ticks.map { if (it == 0.0) "0" else String.format(Locale.US, "%.${digits}E", it) }
}

private val timeSteps: List<Long> = listOf(1L, 2, 5, 10, 20, 50, 100, 200, 500) +
    listOf(1L, 2, 5, 10, 15, 30, 60, 120, 300, 600, 900, 1800, 3600, 7200, 10_800, 21_600, 43_200, 86_400).map { it * 1000 }

/** The shortest usual step that divides [spanMs] into at most [count] parts. */
fun timeStep(spanMs: Long, count: Int): Long =
    timeSteps.firstOrNull { it * count >= spanMs } ?: ((spanMs + DAY_MS * count - 1) / (DAY_MS * count) * DAY_MS)

/** Multiples of [step] in local time. */
fun timeTicks(from: Long, to: Long, step: Long, zone: ZoneId): List<Long> {
    val offset = zone.rules.getOffset(Instant.ofEpochMilli(from)).totalSeconds * 1000L
    val first = Math.floorDiv(from + offset + step - 1, step) * step - offset
    return (first..to step step).toList()
}

fun timePattern(step: Long, spanMs: Long): String = when {
    spanMs >= DAY_MS -> "MM-dd HH:mm"
    step < 100 -> EXACT_TIME
    step < 1000 -> "HH:mm:ss.S"
    step < 60_000 -> "HH:mm:ss"
    else -> "HH:mm"
}

fun formatTime(timeMs: Long, pattern: String, zone: ZoneId): String =
    DateTimeFormatter.ofPattern(pattern, Locale.US).format(Instant.ofEpochMilli(timeMs).atZone(zone))

/** Index of the time nearest to [target]; the times need not be sorted, the tablet clock may be changed during a run. */
fun nearestIndex(count: Int, target: Long, time: (Int) -> Long): Int = (0 until count).minBy { abs(time(it) - target) }

/** Ranges of indices without a missing value. */
fun segments(count: Int, isMissing: (Int) -> Boolean): List<IntRange> = buildList {
    var start = 0
    for (i in 0..count) {
        if (i == count || isMissing(i)) {
            if (i > start) add(start until i)
            start = i + 1
        }
    }
}

/** Keeps the first, lowest, highest and last point of each pixel [column], so no peak is lost. */
fun reducePoints(range: IntRange, column: (Int) -> Int, value: (Int) -> Double): List<Int> = buildList {
    var first = range.first
    while (first <= range.last) {
        var low = first
        var high = first
        var last = first
        while (last < range.last && column(last + 1) == column(first)) {
            last++
            if (value(last) < value(low)) low = last
            if (value(last) > value(high)) high = last
        }
        addAll(sortedSetOf(first, low, high, last))
        first = last + 1
    }
}
