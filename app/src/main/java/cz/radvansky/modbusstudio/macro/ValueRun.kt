// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/macro/ValueRun.kt
package cz.radvansky.modbusstudio.macro

/** Statistics of all values of a series, also of those no longer kept for the chart. */
data class SeriesStats(val count: Long = 0, val errors: Long = 0, val last: Double? = null, val min: Double? = null, val max: Double? = null, val mean: Double? = null) {
    fun add(value: Double?): SeriesStats = if (value == null) copy(errors = errors + 1, last = null) else SeriesStats(
        count + 1, errors, value, minOf(min ?: value, value), maxOf(max ?: value, value), (mean ?: 0.0) + (value - (mean ?: 0.0)) / (count + 1)
    )
}

/** Values of one cycle in the order of the series; null is a failed read. */
class Sample(val timeMs: Long, val values: List<Double?>)

/** Immutable state of a run for the UI. */
class ValueRun(
    val macroId: String, val name: String, val simulated: Boolean, val series: List<String>,
    /** 0 means until stopped. */
    val repeat: Int,
    val samples: List<Sample> = emptyList(), val stats: List<SeriesStats> = series.map { SeriesStats() }, val lastCycle: Cycle? = null
) {
    fun add(cycle: Cycle): ValueRun {
        val read = cycle.results.flatMap { it.values }
        // A cycle ended by a lost connection has fewer results
        val values = List(series.size) { read.getOrNull(it) }
        val max = minOf(MAX_SAMPLES, MAX_VALUES / maxOf(1, series.size))
        val kept = if (samples.size >= max) samples.drop(samples.size - max + 1) else samples
        return ValueRun(macroId, name, simulated, series, repeat, kept + Sample(cycle.timeMs, values), stats.zip(values) { s, v -> s.add(v) }, cycle)
    }

    companion object {
        const val MAX_SAMPLES = 5000

        /** Limits the memory of runs with many series. */
        private const val MAX_VALUES = 500_000
    }
}
