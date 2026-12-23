// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/ValueChart.kt
package cz.radvansky.modbusstudio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cz.radvansky.modbusstudio.macro.Sample
import java.time.ZoneId

/** More lines could not be told apart. */
const val MAX_SERIES = 8
private const val MAX_TICKS = 6
private val LABEL_GAP = 8.dp
private val DOT = 10.dp

// Paul Tol colours (vibrant, bright, muted and medium contrast schemes), chosen and ordered so that neighbours differ
// also for colour-blind people; checked for the card colours #EDF1F5 and #232A30
private val LightLines = listOf(0xFF0077BB, 0xFF882255, 0xFFEE3377, 0xFF228833, 0xFFAA4499, 0xFFCC3311, 0xFF009988, 0xFF994455).map { Color(it) }
private val DarkLines = listOf(0xFF999933, 0xFF0077BB, 0xFFEE3377, 0xFF228833, 0xFFEE6677, 0xFF997700, 0xFF009988, 0xFFEE7733).map { Color(it) }

/** Drawn and empty lengths in dp; the first line is solid. */
private val Dashes = listOf(
    null, floatArrayOf(14f, 7f), floatArrayOf(4f, 5f), floatArrayOf(18f, 6f, 4f, 6f),
    floatArrayOf(28f, 8f), floatArrayOf(18f, 5f, 4f, 5f, 4f, 5f), floatArrayOf(10f, 4f, 10f, 14f), floatArrayOf(4f, 4f, 4f, 12f)
)

@Composable
private fun lineColors(): List<Color> = if (MaterialTheme.colorScheme.surfaceVariant.luminance() < 0.5f) DarkLines else LightLines

private fun Density.lineStroke(line: Int) = Stroke(
    3.5.dp.toPx(), join = StrokeJoin.Round,
    pathEffect = Dashes[line]?.let { dash -> PathEffect.dashPathEffect(FloatArray(dash.size) { dash[it].dp.toPx() }) }
)

/** Sample of a line for the legend. */
@Composable
fun LineSample(line: Int) {
    val color = lineColors()[line]
    Canvas(Modifier.size(80.dp, 24.dp)) {
        val path = Path().apply { moveTo(0f, center.y); lineTo(size.width, center.y) }
        drawPath(path, color, style = lineStroke(line))
    }
}

private class Label(val at: Float, val text: TextLayoutResult)
private class Line(val index: Int, val path: Path, val dots: List<Offset>)

/** The chart reduced to pixels, computed once for new data. */
private class Plot(
    val left: Float, val top: Float, val right: Float, val bottom: Float, val from: Long, val to: Long, val yFrom: Double, val yTo: Double,
    val xLabels: List<Label>, val yLabels: List<Label>, val lines: List<Line>
) {
    fun x(time: Long): Float = left + ((time - from).toDouble() / (to - from) * (right - left)).toFloat()
    fun y(value: Double): Float = bottom - (fraction(value, yFrom, yTo) * (bottom - top)).toFloat()
    fun time(x: Float): Long = from + ((x - left).toDouble() / (right - left) * (to - from)).toLong()
}

private fun Density.plotOf(samples: List<Sample>, visible: List<Int>, width: Float, height: Float, measure: (String) -> TextLayoutResult): Plot {
    val zone = ZoneId.systemDefault()
    val from = samples.minOf { it.timeMs }
    val to = maxOf(samples.maxOf { it.timeMs }, from + 1)
    // The step for the most labels has the longest text
    val widest = measure(formatTime(from, timePattern(timeStep(to - from, MAX_TICKS), to - from), zone)).size
    val top = widest.height / 2f
    val bottom = height - widest.height - LABEL_GAP.toPx()

    val values = samples.flatMap { sample -> visible.mapNotNull { sample.values[it] } }
    val ticks = niceTicks(values.min(), values.max(), ((bottom - top) / (widest.height * 2)).toInt().coerceIn(2, MAX_TICKS))
    val yTexts = axisLabels(ticks).map(measure)
    val left = maxOf(yTexts.maxOf { it.size.width } + LABEL_GAP.toPx(), widest.width / 2f)
    val right = width - widest.width / 2f
    val step = timeStep(to - from, ((right - left) / (widest.width * 1.3f)).toInt().coerceIn(3, MAX_TICKS))

    val empty = Plot(left, top, right, bottom, from, to, ticks.first(), ticks.last(), emptyList(), emptyList(), emptyList())
    val lines = visible.map { series ->
        val path = Path()
        val dots = mutableListOf<Offset>()
        fun point(i: Int) = Offset(empty.x(samples[i].timeMs), empty.y(samples[i].values[series]!!))
        for (segment in segments(samples.size) { samples[it].values[series] == null }) {
            val points = reducePoints(segment, { empty.x(samples[it].timeMs).toInt() }, { samples[it].values[series]!! }).map(::point)
            points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
            // A segment too short to be seen as a line
            if (points.maxOf { it.x } - points.minOf { it.x } < DOT.toPx()) dots += points.first()
        }
        Line(series, path, dots)
    }
    return Plot(
        left, top, right, bottom, from, to, ticks.first(), ticks.last(),
        timeTicks(from, to, step, zone).map { Label(empty.x(it), measure(formatTime(it, timePattern(step, to - from), zone))) },
        ticks.zip(yTexts) { tick, text -> Label(empty.y(tick), text) }, lines
    )
}

/** [visible] are indices of series, at least one of them has a value in [samples]. [selected] is an index of a sample. */
@Composable
fun ValueChart(samples: List<Sample>, visible: List<Int>, selected: Int?, onSelect: (Int) -> Unit, description: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant)
    val colors = lineColors()
    val measurer = rememberTextMeasurer(32)
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val plot = remember(samples, visible, width, height, style, measurer, density) {
            density.plotOf(samples, visible, width, height) { measurer.measure(it, style) }
        }
        val pick by rememberUpdatedState { x: Float -> onSelect(nearestIndex(samples.size, plot.time(x)) { samples[it].timeMs }) }
        Canvas(
            Modifier.fillMaxSize().semantics { contentDescription = description }
                .pointerInput(Unit) { detectTapGestures { pick(it.x) } }
                .pointerInput(Unit) { detectHorizontalDragGestures({ pick(it.x) }) { change, _ -> pick(change.position.x) } }
        ) {
            val grid = scheme.outline.copy(alpha = 0.35f)
            val gap = LABEL_GAP.toPx()
            for (label in plot.yLabels) {
                drawLine(grid, Offset(plot.left, label.at), Offset(plot.right, label.at), 1.dp.toPx())
                drawText(label.text, topLeft = Offset(plot.left - gap - label.text.size.width, label.at - label.text.size.height / 2f))
            }
            var free = 0f
            for (label in plot.xLabels) {
                drawLine(grid, Offset(label.at, plot.top), Offset(label.at, plot.bottom), 1.dp.toPx())
                val start = label.at - label.text.size.width / 2f
                if (start < free) continue
                drawText(label.text, topLeft = Offset(start, plot.bottom + gap))
                free = start + label.text.size.width + gap
            }
            for (line in plot.lines) {
                drawPath(line.path, colors[line.index], style = lineStroke(line.index))
                drawPoints(line.dots, PointMode.Points, colors[line.index], DOT.toPx(), StrokeCap.Round)
            }
            samples.getOrNull(selected ?: -1)?.let { sample ->
                val x = plot.x(sample.timeMs)
                drawLine(scheme.onSurface, Offset(x, plot.top), Offset(x, plot.bottom), 2.dp.toPx())
                for (i in visible) sample.values[i]?.let {
                    drawCircle(scheme.surfaceVariant, 9.dp.toPx(), Offset(x, plot.y(it)))
                    drawCircle(colors[i], 7.dp.toPx(), Offset(x, plot.y(it)))
                }
            }
        }
    }
}
