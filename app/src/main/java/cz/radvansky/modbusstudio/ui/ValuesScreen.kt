// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/ValuesScreen.kt
package cz.radvansky.modbusstudio.ui

import android.app.Activity
import android.graphics.Bitmap
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.macro.Cycle
import cz.radvansky.modbusstudio.macro.ModbusCommand
import cz.radvansky.modbusstudio.macro.ScriptException
import cz.radvansky.modbusstudio.macro.Sample
import cz.radvansky.modbusstudio.macro.ValueRun
import cz.radvansky.modbusstudio.macro.number
import cz.radvansky.modbusstudio.macro.parseScript
import cz.radvansky.modbusstudio.model.MacroDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.math.BigDecimal
import java.math.MathContext
import java.time.ZoneId

private const val LAST_SAMPLES = 100
private const val TABLE_CYCLES = 50
// shortcut: wider tables would slow the screen down, all values are in the CSV file; make the tables lazy if more is needed
private const val TABLE_COLUMNS = 20
private const val STATS_ROWS = 125

@Composable
fun ValuesScreen(vm: StudioViewModel) {
    val run = vm.run ?: return Section(stringResource(R.string.nav_values)) { Text(stringResource(R.string.values_none)) }
    // Kept here, because the chart moves between the narrow and the wide layout
    val all = rememberSaveable { mutableStateOf(false) }
    val hidden = rememberSaveable(run.macroId, run.series) { mutableStateOf(emptyList<Int>()) }
    val selected = rememberSaveable(run.macroId, run.series) { mutableStateOf<Long?>(null) }
    val picture = rememberGraphicsLayer()
    val hasChart = run.series.isNotEmpty() && run.samples.size >= 2

    BoxWithConstraints {
        val wide = maxWidth >= 840.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            HeaderSection(vm, run)
            if (hasChart && wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ChartSection(run, all, hidden, selected, picture, Modifier.weight(2f))
                    run.lastCycle?.let { LastCycleSection(vm, it, Modifier.weight(1f)) }
                }
            } else {
                run.lastCycle?.let { LastCycleSection(vm, it) }
                if (hasChart) ChartSection(run, all, hidden, selected, picture)
            }
            if (run.series.isNotEmpty() && run.samples.isNotEmpty()) {
                StatsSection(run)
                CyclesSection(run)
            }
            ShareSection(vm, run, picture.takeIf { hasChart })
        }
    }
}

private fun time(ms: Long, pattern: String = EXACT_TIME) = formatTime(ms, pattern, ZoneId.systemDefault())

/** A failed read is a word, never a zero. */
@Composable
private fun valueText(value: Double?): String = if (value == null) stringResource(R.string.values_missing) else number(value)

@Composable
private fun HeaderSection(vm: StudioViewModel, run: ValueRun) = Section(run.name) {
    var confirm by remember { mutableStateOf<MacroDefinition?>(null) }
    val number = run.lastCycle?.number ?: 0
    val state = stringResource(
        when {
            run.repeat > 0 && number >= run.repeat -> R.string.values_finished
            vm.macroRunning -> R.string.values_running
            else -> R.string.values_stopped
        }
    )
    val progress = if (run.repeat > 0) stringResource(R.string.values_progress_of, number, run.repeat, state) else stringResource(R.string.values_progress, number, state)
    val macro = vm.macros.find { it.id == run.macroId && (it.deviceId == null || it.deviceId == vm.selectedDeviceId) }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text((if (run.simulated) stringResource(R.string.values_simulated) + "\n" else "") + progress, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        BigButton(stringResource(R.string.values_again), { if (macro != null) { if (writes(macro)) confirm = macro else vm.runMacro(macro) } }, enabled = macro != null && vm.isConnected && !vm.busy)
    }
    confirm?.let { m ->
        ConfirmDialog(stringResource(R.string.confirm_write_title), stringResource(R.string.confirm_macro_text, m.name), stringResource(R.string.macro_run), { vm.runMacro(m) }, { confirm = null })
    }
}

private fun writes(macro: MacroDefinition): Boolean = try {
    parseScript(macro.script).any { it is ModbusCommand && !it.form.isRead }
} catch (_: ScriptException) {
    // Nothing is sent, runMacro shows the mistake
    false
}

@Composable
private fun LastCycleSection(vm: StudioViewModel, cycle: Cycle, modifier: Modifier = Modifier) = Section(stringResource(R.string.values_last), modifier) {
    Text(stringResource(R.string.values_read_at, time(cycle.timeMs)))
    for (result in cycle.results) Column {
        Text(result.command.text, style = MaterialTheme.typography.bodySmall)
        val error = result.error
        if (error != null) {
            Text(stringResource(R.string.values_error, vm.commandErrorText(error)), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium)
        } else {
            val text = if (null in result.values) result.values.map { valueText(it) }.joinToString("   ") else result.text
            Text(text, style = MaterialTheme.typography.headlineMedium)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartSection(
    run: ValueRun, all: MutableState<Boolean>, hidden: MutableState<List<Int>>, selected: MutableState<Long?>, picture: GraphicsLayer, modifier: Modifier = Modifier
) = Card(modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
    val samples = remember(run, all.value) { if (all.value) run.samples else run.samples.takeLast(LAST_SAMPLES) }
    val drawn = run.series.take(MAX_SERIES)
    // A line without any value has nothing to draw
    val visible = remember(samples, hidden.value) { drawn.indices.filter { i -> i !in hidden.value && samples.any { it.values[i] != null } } }
    val ranges = remember(samples, visible) { visible.map { i -> samples.mapNotNull { it.values[i] }.let { it.min() to it.max() } } }
    val index = samples.indexOfLast { it.timeMs == selected.value }.takeIf { it >= 0 }

    val background = MaterialTheme.colorScheme.surfaceVariant
    Column(
        Modifier.drawWithContent {
            picture.record {
                drawRect(background)
                this@drawWithContent.drawContent()
            }
            drawLayer(picture)
        }.padding(vertical = 8.dp),
        Arrangement.spacedBy(8.dp)
    ) {
        Text(run.name + if (run.simulated) " – " + stringResource(R.string.values_simulated) else "", style = MaterialTheme.typography.titleMedium)
        if (visible.isEmpty()) Text(stringResource(R.string.values_nothing))
        else ValueChart(samples, visible, index, { selected.value = samples[it].timeMs }, chartDescription(run, samples, visible, ranges), Modifier.fillMaxWidth().height(380.dp))
        if (index != null) {
            Text(stringResource(R.string.values_read_at, time(samples[index].timeMs)))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                drawn.forEachIndexed { i, name -> Text("$name: ${valueText(samples[index].values[i])}", fontWeight = FontWeight.Bold) }
            }
        }
        drawn.forEachIndexed { i, name ->
            val shown = i !in hidden.value
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(shown, role = Role.Checkbox) { hidden.value = if (it) hidden.value - i else hidden.value + i },
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically
            ) {
                Checkbox(shown, null)
                LineSample(i)
                Text(name, Modifier.weight(1f))
                Text(valueText(run.stats[i].last), fontWeight = FontWeight.Bold)
            }
        }
    }
    Choice(
        stringResource(R.string.values_range),
        listOf(false to stringResource(R.string.values_range_last, LAST_SAMPLES), true to stringResource(R.string.values_range_all)), all.value, { all.value = it }
    )
    if (run.series.size > MAX_SERIES) Text(stringResource(R.string.values_chart_limit, MAX_SERIES, run.series.size))
    Text(stringResource(R.string.values_touch))
} }

@Composable
private fun chartDescription(run: ValueRun, samples: List<Sample>, visible: List<Int>, ranges: List<Pair<Double, Double>>): String =
    stringResource(R.string.values_chart_description, run.name, time(samples.first().timeMs, "HH:mm:ss"), time(samples.last().timeMs, "HH:mm:ss")) + " " +
        visible.zip(ranges).map { (i, range) ->
            stringResource(R.string.values_line_description, run.series[i], number(range.first), number(range.second), valueText(samples.last().values[i]))
        }.joinToString(" ")

@Composable
private fun StatsSection(run: ValueRun) = Section(stringResource(R.string.values_stats)) {
    if (run.series.size > STATS_ROWS) Text(stringResource(R.string.values_table_limit, STATS_ROWS, run.series.size))
    val header = listOf(R.string.values_name, R.string.values_stat_last, R.string.values_min, R.string.values_max, R.string.values_mean, R.string.values_errors).map { stringResource(it) }
    Table(listOf(header) + run.series.zip(run.stats).take(STATS_ROWS).map { (name, s) ->
        listOf(name, valueText(s.last), s.min?.let(::number) ?: "–", s.max?.let(::number) ?: "–", s.mean?.let { number(BigDecimal(it).round(MathContext(8)).toDouble()) } ?: "–", s.errors.toString())
    })
}

@Composable
private fun CyclesSection(run: ValueRun) = Section(stringResource(R.string.values_cycles, TABLE_CYCLES)) {
    if (run.series.size > TABLE_COLUMNS) Text(stringResource(R.string.values_table_limit, TABLE_COLUMNS, run.series.size))
    val missing = stringResource(R.string.values_missing)
    val rows = remember(run, missing) {
        run.samples.takeLast(TABLE_CYCLES).asReversed().map { s -> listOf(time(s.timeMs)) + s.values.take(TABLE_COLUMNS).map { it?.let(::number) ?: missing } }
    }
    Table(listOf(listOf(stringResource(R.string.values_time)) + run.series.take(TABLE_COLUMNS)) + rows)
}

/** The first row is the header. One text per row in a fixed-width font is much faster than a text per cell. */
@Composable
private fun Table(rows: List<List<String>>) {
    val widths = rows.first().indices.map { c -> rows.maxOf { it[c].length } }
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        rows.forEachIndexed { r, row ->
            // A new row moves the others down without measuring them again
            key(row.first()) {
                Text(
                    row.mapIndexed { c, text -> if (c == 0) text.padEnd(widths[c]) else text.padStart(widths[c]) }.joinToString("   "),
                    Modifier.padding(vertical = 4.dp), fontFamily = FontFamily.Monospace, softWrap = false, maxLines = 1,
                    fontWeight = if (r == 0) FontWeight.Bold else null
                )
            }
        }
    }
}

/** [picture] is null when there is no chart. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareSection(vm: StudioViewModel, run: ValueRun, picture: GraphicsLayer?) = Section(stringResource(R.string.values_share_title)) {
    val activity = LocalContext.current as? Activity
    val scope = rememberCoroutineScope()
    val subject = stringResource(R.string.values_subject, run.name)
    val file = vm.valuesFile

    fun send(file: File, useSmtp: Boolean) {
        if (activity != null) vm.sendFile(activity, file, useSmtp, subject)
    }

    fun sharePicture(layer: GraphicsLayer) {
        scope.launch {
            try {
                val bitmap = layer.toImageBitmap().asAndroidBitmap()
                val name = (if (run.simulated) "simulation_" else "") + "chart_" + time(System.currentTimeMillis(), "yyyyMMdd_HHmmss") + ".png"
                send(withContext(Dispatchers.IO) { savePicture(bitmap, File(vm.repo.shotsDir, name)) }, false)
            } catch (e: IOException) {
                vm.message = UiText(R.string.values_picture_error, e.message ?: e.javaClass.simpleName, isError = true)
            }
        }
    }

    if (run.series.isEmpty()) Text(stringResource(R.string.values_no_file))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        BigOutlinedButton(stringResource(R.string.values_share), { file?.let { send(it, false) } }, enabled = file != null)
        BigOutlinedButton(stringResource(R.string.values_mail), {
            if (vm.smtp.host.isBlank() || vm.smtp.toAddress.isBlank()) vm.message = UiText(R.string.values_mail_missing, isError = true)
            else if (vm.repo.smtpPasswordLost) vm.message = UiText(R.string.settings_mail_password_lost, isError = true)
            else file?.let { send(it, true) }
        }, enabled = file != null && vm.message?.id != R.string.message_sending)
        BigOutlinedButton(stringResource(R.string.values_picture), { picture?.let(::sharePicture) }, enabled = picture != null)
    }
}

private fun savePicture(bitmap: Bitmap, file: File): File {
    // Android may have deleted the cache folder
    file.parentFile?.mkdirs()
    file.outputStream().use { if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("PNG") }
    return file
}
