// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/CommunicationScreen.kt
package cz.radvansky.modbusstudio.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.macro.scriptLine
import cz.radvansky.modbusstudio.macro.writes
import cz.radvansky.modbusstudio.model.MacroDefinition
import cz.radvansky.modbusstudio.protocol.*
import cz.radvansky.modbusstudio.session.Direction
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

/** [script] is the same command as a line of a macro. */
private class Prepared(val frame: ByteArray, val explanation: String, val exact: Boolean, val format: ReadFormat?, val script: String?)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommunicationScreen(vm: StudioViewModel) {
    var lineTab by rememberSaveable { mutableStateOf(false) }
    var hexMode by rememberSaveable { mutableStateOf(false) }
    var hex by rememberSaveable { mutableStateOf("") }
    var addCrc by rememberSaveable { mutableStateOf(true) }
    var form by rememberSaveable(stateSaver = CommandFormSaver) { mutableStateOf(CommandForm()) }
    var paused by remember { mutableStateOf<List<CommLine>?>(null) }
    var errorsOnly by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Prepared?>(null) }
    var macroId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmMacro by remember { mutableStateOf<MacroDefinition?>(null) }
    var newMacro by rememberSaveable { mutableStateOf<String?>(null) }

    val prepared: Result<Prepared> = if (hexMode) prepareHex(hex, !addCrc, vm.usesNetwork) else prepareForm(form, !addCrc, vm)

    val command: @Composable () -> Unit = {
        Panel {
            FlowFields {
                Choice("", listOf(false to stringResource(R.string.mode_form), true to stringResource(R.string.mode_hex)), hexMode, { hexMode = it })
                BigSwitch(stringResource(R.string.crc_switch), addCrc, { addCrc = it })
            }
            if (hexMode) BigField(stringResource(R.string.hex_label), hex, { hex = it }, singleLine = false, minLines = 2)
            else CommandFields(form) { form = it }
        }
    }
    val sending: @Composable () -> Unit = {
        // Otherwise the keyboard comes back after a dialog and covers the buttons
        val focus = LocalFocusManager.current
        Panel {
            prepared.fold({
                Text(shownFrame(it.frame, vm.usesNetwork), fontFamily = FontFamily.Monospace, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
                Text(it.explanation, style = MaterialTheme.typography.bodySmall)
            }, { Text(stringResource(inputErrorText((it as InputException).error)), color = MaterialTheme.colorScheme.error) })
            FlowFields {
                BigButton(stringResource(R.string.send), {
                    focus.clearFocus()
                    prepared.getOrNull()?.let { if (isWrite(it.frame)) confirm = it else vm.send(it.frame, it.exact, it.format) }
                }, Modifier.weight(1f), enabled = prepared.isSuccess && vm.isConnected && !vm.busy)
                BigOutlinedButton(stringResource(R.string.save_as_macro), { focus.clearFocus(); newMacro = prepared.getOrNull()?.script }, enabled = prepared.getOrNull()?.script != null)
            }
            vm.lastResult?.let { Text(stringResource(R.string.result_label) + ": " + it, style = MaterialTheme.typography.titleMedium) }
            val macros = vm.usableMacros
            (macros.find { it.id == macroId } ?: macros.firstOrNull())?.let { macro ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                    Dropdown(stringResource(R.string.macro_choose), macros.map { it.id to if (it.deviceId == null) it.name + " (" + stringResource(R.string.macro_global) + ")" else it.name }, macro.id, { macroId = it }, Modifier.weight(1f))
                    BigButton(stringResource(R.string.macro_run), { if (writes(macro.script)) confirmMacro = macro else vm.runMacro(macro) }, enabled = vm.isConnected && !vm.busy)
                }
            }
            if (!vm.isConnected) Text(stringResource(R.string.error_not_connected), style = MaterialTheme.typography.bodySmall)
        }
    }
    val controls: @Composable () -> Unit = {
        val context = LocalContext.current
        Section(stringResource(R.string.log_title)) {
            BigSwitch(stringResource(R.string.log_record), vm.settings.recordToFile, { vm.updateSettings(vm.settings.copy(recordToFile = it)) })
            BigSwitch(stringResource(R.string.log_errors_only), errorsOnly, { errorsOnly = it })
            FlowFields {
                BigOutlinedButton(stringResource(if (paused == null) R.string.log_pause else R.string.log_resume), { paused = if (paused == null) vm.lines.toList() else null })
                BigOutlinedButton(stringResource(R.string.log_clear), { vm.clearLines(); if (paused != null) paused = emptyList() })
                BigOutlinedButton(stringResource(R.string.log_copy), {
                    val text = (paused ?: vm.lines).asReversed().joinToString("\n") { "${timeFormat().format(it.time)} ${it.event.direction} ${it.event.bytes.toHex()} ${it.event.error?.message ?: ""}".trim() }
                    // The clipboard passes through a transaction limited to 1 MB
                    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Modbus", text.takeLast(200_000)))
                    vm.message = UiText(R.string.log_copied)
                })
            }
        }
    }
    val shown = (paused ?: vm.lines).let { all -> if (errorsOnly) all.filter { it.event.direction == Direction.ERR } else all }
    val log: @Composable (Modifier) -> Unit = { modifier -> LogPanel(shown, paused != null, errorsOnly, vm, modifier) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight
        val left: @Composable (Modifier) -> Unit = { modifier ->
            // The send button stays in view, unless the keyboard leaves too little room
            val pinned = height >= 560.dp && maxWidth >= 840.dp
            Column(modifier, Arrangement.spacedBy(8.dp)) {
                TabRow(if (lineTab) 1 else 0) {
                    Tab(!lineTab, { lineTab = false }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.command_title), style = MaterialTheme.typography.labelLarge) }
                    Tab(lineTab, { lineTab = true }, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.line_title), style = MaterialTheme.typography.labelLarge) }
                }
                // Each tab keeps its own scroll position
                key(lineTab) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                        if (lineTab) controls() else command()
                        if (!lineTab && !pinned) sending()
                    }
                }
                if (!lineTab && pinned) Box(Modifier.heightIn(max = height / 2).verticalScroll(rememberScrollState())) { sending() }
            }
        }
        if (maxWidth >= 840.dp) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            left(Modifier.weight(1.1f))
            log(Modifier.weight(1f).fillMaxHeight())
        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            left(Modifier.weight(1.4f))
            log(Modifier.weight(1f).fillMaxWidth())
        }
    }

    confirm?.let { p ->
        ConfirmDialog(
            stringResource(R.string.confirm_write_title),
            stringResource(R.string.confirm_write_text, p.explanation, shownFrame(p.frame, vm.usesNetwork)),
            stringResource(R.string.confirm_write_yes),
            { vm.send(p.frame, p.exact, p.format) }, { confirm = null }
        )
    }
    confirmMacro?.let { m -> ConfirmMacro(m, { vm.runMacro(m) }, { confirmMacro = null }) }
    newMacro?.let { script ->
        SaveMacroDialog(vm, script, { name, deviceId -> macroId = vm.saveMacro(null, name, deviceId, script, 1, 1000) }, { newMacro = null })
    }
}

@Composable
private fun SaveMacroDialog(vm: StudioViewModel, script: String, onSave: (name: String, deviceId: String?) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var deviceId by rememberSaveable { mutableStateOf(vm.selectedDevice?.id) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_as_macro)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BigField(stringResource(R.string.macro_name), name, { name = it })
                MacroOwner(vm, deviceId) { deviceId = it }
                Text(script, fontFamily = FontFamily.Monospace)
                Text(stringResource(R.string.save_as_macro_help))
            }
        },
        confirmButton = { BigButton(stringResource(R.string.save), { onSave(name.trim(), deviceId); onDismiss() }, enabled = name.isNotBlank()) },
        dismissButton = { BigOutlinedButton(stringResource(R.string.cancel), onDismiss) }
    )
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) = Card(Modifier.fillMaxWidth()) {
    Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp), content = content)
}

/** Oldest line at the top, newest at the bottom, like in a terminal. [lines] start with the newest. */
@Composable
private fun LogPanel(lines: List<CommLine>, paused: Boolean, errorsOnly: Boolean, vm: StudioViewModel, modifier: Modifier) = Card(modifier) {
    val state = rememberLazyListState()
    // Keep showing the newest line unless the user has scrolled away
    LaunchedEffect(lines.firstOrNull()?.id) { if (state.firstVisibleItemIndex <= 2) state.scrollToItem(0) }
    if (paused) Text(stringResource(R.string.log_paused), Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelLarge)
    if (lines.isEmpty()) Text(stringResource(if (errorsOnly) R.string.log_no_errors else R.string.log_empty), Modifier.padding(12.dp))
    else Row(Modifier.weight(1f)) {
        LazyColumn(Modifier.weight(1f).padding(start = 12.dp), state, reverseLayout = true, verticalArrangement = Arrangement.Top) {
            items(lines, key = { it.id }) { LogLine(it, vm) }
        }
        LogScrollbar(state, lines.size)
    }
}

/** Position by the number of lines, not by their height, which is not known for lines out of view. */
@Composable
private fun LogScrollbar(state: LazyListState, count: Int) {
    val scope = rememberCoroutineScope()
    val color = MaterialTheme.colorScheme.outline
    Spacer(
        Modifier.width(32.dp).fillMaxHeight()
            .pointerInput(count) {
                detectVerticalDragGestures { change, _ ->
                    val fromBottom = (1 - change.position.y / size.height).coerceIn(0f, 1f)
                    scope.launch { state.scrollToItem((fromBottom * (count - 1)).roundToInt()) }
                }
            }
            .drawBehind {
                val visible = state.layoutInfo.visibleItemsInfo.size
                if (!state.canScrollForward && !state.canScrollBackward) return@drawBehind
                val thumb = maxOf(size.height * visible / count, 48.dp.toPx())
                val position = when {
                    !state.canScrollForward -> 1f
                    else -> state.firstVisibleItemIndex.toFloat() / maxOf(1, count - visible)
                }.coerceIn(0f, 1f)
                val width = 12.dp.toPx()
                drawRoundRect(color, Offset((size.width - width) / 2, (1 - position) * (size.height - thumb)), Size(width, thumb), CornerRadius(width / 2))
            }
    )
}

/** The number in the network header is not known before sending, so only the command itself is shown. */
private fun shownFrame(frame: ByteArray, network: Boolean) = (if (network) ModbusCodec.withoutCrc(frame) else frame).toHex()

@Composable
private fun prepareHex(text: String, exact: Boolean, network: Boolean): Result<Prepared> {
    val raw = catchInput { prepareRaw(text, exact) }.getOrElse { return Result.failure(it) }
    val crc = stringResource(
        if (network) R.string.crc_network else when (raw.crc) {
            CrcState.PRESENT -> R.string.crc_present
            CrcState.ADDED -> R.string.crc_added
            CrcState.EXACT -> R.string.crc_exact
        }
    )
    return Result.success(Prepared(raw.frame, crc, exact, null, rawLine(raw.frame, exact)))
}

@Composable
private fun prepareForm(form: CommandForm, exact: Boolean, vm: StudioViewModel): Result<Prepared> {
    val device = vm.selectedDevice ?: return Result.failure(InputException(InputError.BAD_SLAVE))
    val built = catchInput { form.build(device.slaveId, device.wordOrder) }.getOrElse { return Result.failure(it) }
    val range = built.range
    val text = when {
        range == null -> stringResource(R.string.explain_write, stringResource(functionName(form.function)), device.name)
        form.isBits -> stringResource(R.string.explain_bits, range.quantity, range.address, range.lastAddress)
        else -> stringResource(R.string.explain_registers, range.quantity, range.address, range.lastAddress, range.usedBytes)
    }
    val format = range?.let { ReadFormat(form.type, it.usedBytes, if (form.isBits) it.quantity else null) }
    val crc = stringResource(if (vm.usesNetwork) R.string.crc_network else if (exact) R.string.crc_exact else R.string.crc_added)
    val frame = if (exact) ModbusCodec.withoutCrc(built.frame) else built.frame
    // Some values can be sent once but not written as a line of a script
    val script = if (exact) rawLine(frame, true) else catchInput { scriptLine(form) }.getOrNull()
    return Result.success(Prepared(frame, text + ". " + crc, exact, if (exact) null else format, script))
}

private fun rawLine(frame: ByteArray, exact: Boolean) =
    if (exact) "SEND_EXACT ${frame.toHex()}" else "SEND_HEX ${ModbusCodec.withoutCrc(frame).toHex()}"

private fun <T> catchInput(block: () -> T): Result<T> = try { Result.success(block()) } catch (e: InputException) { Result.failure(e) }

private fun timeFormat() = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

@Composable
private fun LogLine(line: CommLine, vm: StudioViewModel) {
    val event = line.event
    val color = when (event.direction) {
        Direction.TX -> MaterialTheme.colorScheme.primary
        Direction.RX -> MaterialTheme.colorScheme.onSurface
        Direction.ERR -> MaterialTheme.colorScheme.error
    }
    val word = stringResource(when (event.direction) { Direction.TX -> R.string.log_sent; Direction.RX -> R.string.log_received; Direction.ERR -> R.string.log_error })
    Column(Modifier.fillMaxWidth()) {
        Text("${timeFormat().format(line.time)}  $word" + if (event.simulated) "  " + stringResource(R.string.log_simulated) else "", color = color, style = MaterialTheme.typography.labelLarge)
        if (event.bytes.isNotEmpty()) Text(event.bytes.toHex(), fontFamily = FontFamily.Monospace, fontSize = 20.sp, lineHeight = 26.sp)
        event.error?.let { Text(vm.errorText(it), color = color) }
        if (event.error == null) event.info?.let { Text(explain(it, event.network), style = MaterialTheme.typography.bodySmall) }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
    }
}

@Composable
private fun explain(info: FrameInfo, network: Boolean): String = listOfNotNull(
    if (info.function in FUNCTIONS) stringResource(functionName(info.function)) else stringResource(R.string.function_other, info.function),
    stringResource(R.string.info_slave, info.slave),
    info.address?.let { stringResource(R.string.info_address, it) },
    info.count?.let { stringResource(R.string.info_count, it) },
    info.values.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.info_values, it.joinToString(" ")) },
    if (network) null else stringResource(if (info.crcOk) R.string.info_crc_ok else R.string.info_crc_bad)
).joinToString(", ")

fun inputErrorText(error: InputError): Int = when (error) {
    InputError.EMPTY -> R.string.input_empty
    InputError.BAD_HEX -> R.string.input_bad_hex
    InputError.FRAME_TOO_SHORT -> R.string.input_too_short
    InputError.FRAME_TOO_LONG -> R.string.input_too_long
    InputError.CRC_MISMATCH -> R.string.input_crc
    InputError.BAD_SLAVE -> R.string.input_slave
    InputError.BROADCAST_READ -> R.string.input_broadcast_read
    InputError.BAD_ADDRESS -> R.string.input_address
    InputError.BAD_NOTATION -> R.string.input_notation
    InputError.BAD_COUNT -> R.string.input_count
    InputError.TOO_MANY -> R.string.input_too_many
    InputError.PAST_END -> R.string.input_past_end
    InputError.BAD_VALUE -> R.string.input_value
    InputError.ODD_BYTES -> R.string.input_odd_bytes
    InputError.EMPTY_SCRIPT -> R.string.script_empty
    InputError.UNKNOWN_COMMAND -> R.string.script_unknown
    InputError.MISSING_PARAMETER -> R.string.script_missing
    InputError.TOO_MANY_PARAMETERS -> R.string.script_extra
    InputError.BAD_TYPE -> R.string.script_type
    InputError.BAD_EXPRESSION -> R.string.script_expression
}
