// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/MacrosScreen.kt
package cz.radvansky.modbusstudio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.macro.ScriptException
import cz.radvansky.modbusstudio.macro.formOf
import cz.radvansky.modbusstudio.macro.number
import cz.radvansky.modbusstudio.macro.parseScript
import cz.radvansky.modbusstudio.macro.scriptLine
import cz.radvansky.modbusstudio.macro.writes
import cz.radvansky.modbusstudio.model.MacroDefinition
import cz.radvansky.modbusstudio.protocol.CommandForm
import cz.radvansky.modbusstudio.protocol.InputException
import kotlin.math.roundToLong

private const val MAX_REPEAT = 1_000_000
private const val MAX_INTERVAL_S = 86_400.0

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MacrosScreen(vm: StudioViewModel, onStarted: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var newForDevice by rememberSaveable { mutableStateOf(true) }
    var confirmRun by remember { mutableStateOf<MacroDefinition?>(null) }
    var confirmDelete by remember { mutableStateOf<MacroDefinition?>(null) }

    if (editing) return MacroEditor(vm, vm.macros.find { it.id == editId }, newForDevice) { editing = false }

    fun start(m: MacroDefinition) { if (vm.runMacro(m)) onStarted() }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (vm.devices.size > 1) Dropdown(stringResource(R.string.macro_show_device), vm.devices.map { it.id to it.name }, vm.selectedDeviceId, { vm.selectDevice(it) })
                if (!vm.isConnected) Text(stringResource(R.string.error_not_connected))
            }
        }
        fun group(title: @Composable () -> String, macros: List<MacroDefinition>, forDevice: Boolean) {
            item {
                Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Text(title(), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    BigButton(stringResource(R.string.macro_add), { editId = null; newForDevice = forDevice; editing = true })
                }
                if (macros.isEmpty()) Text(stringResource(R.string.macro_none))
            }
            items(macros, key = { it.id }) { m -> MacroCard(vm, m, { if (writes(m.script)) confirmRun = m else start(m) }, { editId = m.id; editing = true }, { confirmDelete = m }) }
        }
        vm.selectedDevice?.let { d -> group({ stringResource(R.string.macro_device_only, d.name) }, vm.deviceMacros, true) }
        group({ stringResource(R.string.macro_global) }, vm.globalMacros, false)
    }
    confirmRun?.let { m ->
        ConfirmMacro(m, { start(m) }, { confirmRun = null })
    }
    confirmDelete?.let { m ->
        ConfirmDialog(stringResource(R.string.macro_delete_title), m.name, stringResource(R.string.delete), { vm.deleteMacro(m.id) }, { confirmDelete = null })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MacroCard(vm: StudioViewModel, m: MacroDefinition, onRun: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) = Section(m.name) {
    Text(repeatText(m))
    Text(m.script, fontFamily = FontFamily.Monospace)
    FlowFields {
        BigButton(stringResource(R.string.macro_run), onRun, enabled = vm.isConnected && !vm.busy)
        BigOutlinedButton(stringResource(R.string.edit), onEdit, enabled = !vm.busy)
        BigOutlinedButton(stringResource(R.string.delete), onDelete, enabled = !vm.busy)
    }
}

/** The device a macro belongs to, null for all of them. */
@Composable
fun MacroOwner(vm: StudioViewModel, deviceId: String?, onChange: (String?) -> Unit) {
    val all: Pair<String?, String> = null to stringResource(R.string.macro_global)
    Dropdown(stringResource(R.string.macro_owner), listOf(all) + vm.devices.map { it.id to it.name }, deviceId, onChange)
}

/** Asked before a macro that writes. */
@Composable
fun ConfirmMacro(m: MacroDefinition, onConfirm: () -> Unit, onDismiss: () -> Unit) = ConfirmDialog(
    stringResource(R.string.confirm_write_title), stringResource(R.string.confirm_macro_text, m.name) + "\n\n" + m.script + "\n\n" + repeatText(m),
    stringResource(R.string.macro_run), onConfirm, onDismiss
)

@Composable
private fun repeatText(m: MacroDefinition): String {
    val seconds = number(m.intervalMs / 1000.0)
    return when (m.repeat) {
        1 -> stringResource(R.string.repeat_once_text)
        0 -> stringResource(R.string.repeat_forever_text, seconds)
        else -> stringResource(R.string.repeat_count_text, m.repeat, seconds)
    }
}

private enum class Repeat { ONCE, COUNT, FOREVER }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MacroEditor(vm: StudioViewModel, macro: MacroDefinition?, newForDevice: Boolean, onClose: () -> Unit) {
    val initial = remember { macro?.let { formOf(it.script) } }
    var name by rememberSaveable { mutableStateOf(macro?.name ?: "") }
    var formMode by rememberSaveable { mutableStateOf(macro == null || initial != null) }
    var form by rememberSaveable(stateSaver = CommandFormSaver) { mutableStateOf(initial?.first ?: CommandForm()) }
    var calc by rememberSaveable { mutableStateOf(initial?.second ?: "") }
    var script by rememberSaveable { mutableStateOf(macro?.script ?: "") }
    var tooComplex by rememberSaveable { mutableStateOf(false) }
    var deviceId by rememberSaveable { mutableStateOf(if (macro != null) macro.deviceId else if (newForDevice) vm.selectedDevice?.id else null) }
    var repeat by rememberSaveable { mutableStateOf(when (macro?.repeat ?: 1) { 1 -> Repeat.ONCE; 0 -> Repeat.FOREVER; else -> Repeat.COUNT }) }
    var count by rememberSaveable { mutableStateOf((macro?.repeat?.takeIf { it > 1 } ?: 10).toString()) }
    var seconds by rememberSaveable { mutableStateOf(number((macro?.intervalMs ?: 1000) / 1000.0)) }
    BackHandler(onBack = onClose)

    val result: Result<String> = try {
        Result.success(if (formMode) scriptLine(form, calc) else script.also { parseScript(it) })
    } catch (e: InputException) {
        Result.failure(e)
    } catch (e: ScriptException) {
        Result.failure(e)
    }
    val times = when (repeat) { Repeat.ONCE -> 1; Repeat.FOREVER -> 0; Repeat.COUNT -> count.trim().toIntOrNull()?.takeIf { it in 2..MAX_REPEAT } }
    val interval = seconds.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..MAX_INTERVAL_S }?.let { (it * 1000).roundToLong() }

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        Section(stringResource(if (macro == null) R.string.macro_add else R.string.macro_edit)) {
            BigField(stringResource(R.string.macro_name), name, { name = it }, error = if (name.isBlank()) stringResource(R.string.macro_name_missing) else null)
            MacroOwner(vm, deviceId) { deviceId = it }
            Choice(
                stringResource(R.string.command_mode), listOf(true to stringResource(R.string.mode_form), false to stringResource(R.string.macro_mode_text)), formMode, { toForm ->
                    if (!toForm) {
                        result.getOrNull()?.let { script = it }
                        formMode = false
                    } else if (script.isBlank()) formMode = true
                    else formOf(script).let { parsed ->
                        tooComplex = parsed == null
                        if (parsed != null) { form = parsed.first; calc = parsed.second; formMode = true }
                    }
                }
            )
            if (formMode) {
                CommandFields(form) { form = it }
                if (form.isRead && !form.isBits) BigField(stringResource(R.string.macro_calc), calc, { calc = it })
            } else {
                if (tooComplex) Text(stringResource(R.string.macro_too_complex))
                BigField(stringResource(R.string.macro_script), script, { script = it; tooComplex = false }, singleLine = false)
                Text(stringResource(R.string.macro_help))
            }
            result.fold({ if (formMode) Text(it, fontFamily = FontFamily.Monospace) }, { e ->
                val text = if (e is ScriptException) stringResource(R.string.script_error, e.line, stringResource(inputErrorText(e.error))) else stringResource(inputErrorText((e as InputException).error))
                Text(text, color = MaterialTheme.colorScheme.error)
            })
        }
        Section(stringResource(R.string.repeat_title)) {
            Choice(
                stringResource(R.string.repeat_label),
                listOf(Repeat.ONCE to stringResource(R.string.repeat_once), Repeat.COUNT to stringResource(R.string.repeat_count), Repeat.FOREVER to stringResource(R.string.repeat_forever)), repeat, { repeat = it }
            )
            FlowFields {
                if (repeat == Repeat.COUNT) BigField(stringResource(R.string.repeat_times), count, { count = it }, Modifier.width(260.dp), numeric = true, error = if (times == null) stringResource(R.string.repeat_times_error) else null)
                if (repeat != Repeat.ONCE) BigField(stringResource(R.string.repeat_interval), seconds, { seconds = it }, Modifier.width(260.dp), error = if (interval == null) stringResource(R.string.repeat_interval_error) else null)
            }
        }
        FlowFields {
            BigButton(stringResource(R.string.save), { vm.saveMacro(macro?.id, name.trim(), deviceId, result.getOrThrow(), times!!, interval!!); onClose() }, enabled = name.isNotBlank() && result.isSuccess && times != null && interval != null)
            BigOutlinedButton(stringResource(R.string.cancel), onClose)
        }
    }
}
