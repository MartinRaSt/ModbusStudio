// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/CommunicationScreen.kt
package cz.radvansky.modbusstudio.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.model.ValueType
import cz.radvansky.modbusstudio.protocol.*
import cz.radvansky.modbusstudio.session.Direction
import java.text.SimpleDateFormat
import java.util.Locale

private class Prepared(val frame: ByteArray, val explanation: String, val exact: Boolean, val format: ReadFormat?)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommunicationScreen(vm: StudioViewModel) {
    var hexMode by rememberSaveable { mutableStateOf(false) }
    var hex by rememberSaveable { mutableStateOf("") }
    var exact by rememberSaveable { mutableStateOf(false) }
    var function by rememberSaveable { mutableIntStateOf(3) }
    var address by rememberSaveable { mutableStateOf("0") }
    var documentation by rememberSaveable { mutableStateOf(false) }
    var count by rememberSaveable { mutableStateOf("1") }
    var unit by rememberSaveable { mutableStateOf(CountUnit.WORDS) }
    var type by rememberSaveable { mutableStateOf(ValueType.UINT16) }
    var value by rememberSaveable { mutableStateOf("") }
    var on by rememberSaveable { mutableStateOf(true) }
    var paused by remember { mutableStateOf<List<CommLine>?>(null) }
    var errorsOnly by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Prepared?>(null) }

    val form = CommandForm(function, address, documentation, count, unit, type, value, on)
    val prepared: Result<Prepared> = if (hexMode) prepareHex(hex, exact) else prepareForm(form, vm)

    val command: @Composable () -> Unit = {
        Section(stringResource(R.string.command_title)) {
            Choice(
                stringResource(R.string.command_mode),
                listOf(false to stringResource(R.string.mode_form), true to stringResource(R.string.mode_hex)), hexMode, { hexMode = it }
            )
            if (hexMode) {
                BigField(stringResource(R.string.hex_label), hex, { hex = it }, singleLine = false)
                BigSwitch(stringResource(R.string.hex_exact), exact, { exact = it })
            } else {
                Dropdown(stringResource(R.string.function_label), FUNCTIONS.map { it to stringResource(functionName(it)) }, function, {
                    function = it
                    if (it == 6 && type !in ONE_REGISTER) type = ValueType.UINT16
                })
                FlowFields {
                    BigField(stringResource(if (form.isRead) R.string.address_start else R.string.address_write), address, { address = it }, Modifier.width(230.dp))
                    if (form.isRead) BigField(stringResource(if (form.isBits) R.string.count_bits else R.string.count_label), count, { count = it }, Modifier.width(230.dp), numeric = true)
                }
                BigSwitch(stringResource(R.string.address_documentation), documentation, { documentation = it })
                if (form.isRead && !form.isBits) Choice(
                    stringResource(R.string.unit_label),
                    listOf(
                        CountUnit.WORDS to stringResource(R.string.unit_words), CountUnit.BYTES to stringResource(R.string.unit_bytes),
                        CountUnit.VALUES to stringResource(R.string.unit_values)
                    ), unit, { unit = it }
                )
                if (!form.isBits && function != 5 && function != 15) {
                    val types = if (function == 6) ONE_REGISTER else ValueType.entries
                    Dropdown(stringResource(R.string.type_label), types.map { it to stringResource(typeName(it)) }, type, { type = it })
                }
                when (function) {
                    5 -> Choice(stringResource(R.string.coil_state), listOf(true to stringResource(R.string.coil_on), false to stringResource(R.string.coil_off)), on, { on = it })
                    15 -> BigField(stringResource(R.string.value_bits), value, { value = it })
                    6 -> BigField(stringResource(R.string.value_one), value, { value = it })
                    16 -> BigField(stringResource(R.string.value_many), value, { value = it })
                }
            }
        }
    }
    val sending: @Composable () -> Unit = {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
                prepared.fold({
                    Text(stringResource(R.string.will_send), style = MaterialTheme.typography.labelLarge)
                    Text(it.frame.toHex(), fontFamily = FontFamily.Monospace, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
                    Text(it.explanation)
                }, { Text(stringResource(inputErrorText((it as InputException).error)), color = MaterialTheme.colorScheme.error) })
                BigButton(stringResource(R.string.send), {
                    prepared.getOrNull()?.let { if (isWrite(it.frame)) confirm = it else vm.send(it.frame, it.exact, it.format) }
                }, Modifier.fillMaxWidth(), enabled = prepared.isSuccess && vm.isConnected && !vm.busy)
                if (!vm.isConnected) Text(stringResource(R.string.error_not_connected))
                vm.lastResult?.let {
                    Text(stringResource(R.string.result_label), style = MaterialTheme.typography.labelLarge)
                    Text(it, fontSize = 28.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold)
                }
            }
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
            if (vm.lines.isEmpty()) Text(stringResource(R.string.log_empty))
        }
    }
    val shown = (paused ?: vm.lines).let { all -> if (errorsOnly) all.filter { it.event.direction == Direction.ERR } else all }
    val listState = rememberLazyListState()
    // Keep showing the newest line unless the user has scrolled away
    LaunchedEffect(shown.firstOrNull()?.id) { if (listState.firstVisibleItemIndex <= 2) listState.scrollToItem(0) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 840.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // The send button stays in view, unless the keyboard leaves too little room
                val pinned = this@BoxWithConstraints.maxHeight >= 560.dp
                Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                        command()
                        if (!pinned) sending()
                    }
                    if (pinned) Box(Modifier.heightIn(max = this@BoxWithConstraints.maxHeight / 2).verticalScroll(rememberScrollState())) { sending() }
                }
                LazyColumn(Modifier.weight(1f), listState, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item { controls() }
                    items(shown, key = { it.id }) { LogLine(it, vm) }
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { command() }
                item { sending() }
                item { controls() }
                items(shown, key = { it.id }) { LogLine(it, vm) }
            }
        }
    }

    confirm?.let { p ->
        ConfirmDialog(
            stringResource(R.string.confirm_write_title),
            stringResource(R.string.confirm_write_text, p.explanation, p.frame.toHex()),
            stringResource(R.string.confirm_write_yes),
            { vm.send(p.frame, p.exact, p.format) }, { confirm = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowFields(content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

@Composable
private fun prepareHex(text: String, exact: Boolean): Result<Prepared> {
    val raw = catchInput { prepareRaw(text, exact) }.getOrElse { return Result.failure(it) }
    val crc = stringResource(
        when (raw.crc) {
            CrcState.PRESENT -> R.string.crc_present
            CrcState.ADDED -> R.string.crc_added
            CrcState.EXACT -> R.string.crc_exact
        }
    )
    return Result.success(Prepared(raw.frame, crc, exact, null))
}

@Composable
private fun prepareForm(form: CommandForm, vm: StudioViewModel): Result<Prepared> {
    val device = vm.selectedDevice ?: return Result.failure(InputException(InputError.BAD_SLAVE))
    val built = catchInput { form.build(device.slaveId, device.wordOrder) }.getOrElse { return Result.failure(it) }
    val range = built.range
    val text = when {
        range == null -> stringResource(R.string.explain_write, stringResource(functionName(form.function)), device.name)
        form.isBits -> stringResource(R.string.explain_bits, range.quantity, range.address, range.lastAddress)
        else -> stringResource(R.string.explain_registers, range.quantity, range.address, range.lastAddress, range.usedBytes)
    }
    val format = range?.let { ReadFormat(form.type, it.usedBytes, if (form.isBits) it.quantity else null) }
    return Result.success(Prepared(built.frame, text + "\n" + stringResource(R.string.crc_added), false, format))
}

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
        if (event.bytes.isNotEmpty()) Text(event.bytes.toHex(), fontFamily = FontFamily.Monospace, fontSize = 22.sp, lineHeight = 30.sp)
        event.error?.let { Text(vm.errorText(it), color = color) }
        if (event.error == null) event.info?.let { Text(explain(it)) }
        HorizontalDivider(Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun explain(info: FrameInfo): String = listOfNotNull(
    if (info.function in FUNCTIONS) stringResource(functionName(info.function)) else stringResource(R.string.function_other, info.function),
    stringResource(R.string.info_slave, info.slave),
    info.address?.let { stringResource(R.string.info_address, it) },
    info.count?.let { stringResource(R.string.info_count, it) },
    info.values.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.info_values, it.joinToString(" ")) },
    stringResource(if (info.crcOk) R.string.info_crc_ok else R.string.info_crc_bad)
).joinToString(", ")

private val FUNCTIONS = listOf(1, 2, 3, 4, 5, 6, 15, 16)
private val ONE_REGISTER = listOf(ValueType.UINT16, ValueType.INT16)

private fun functionName(function: Int): Int = when (function) {
    1 -> R.string.function_1
    2 -> R.string.function_2
    3 -> R.string.function_3
    4 -> R.string.function_4
    5 -> R.string.function_5
    6 -> R.string.function_6
    15 -> R.string.function_15
    else -> R.string.function_16
}

private fun typeName(type: ValueType): Int = when (type) {
    ValueType.HEX -> R.string.type_hex
    ValueType.ASCII -> R.string.type_ascii
    ValueType.UINT16 -> R.string.type_uint16
    ValueType.INT16 -> R.string.type_int16
    ValueType.UINT32 -> R.string.type_uint32
    ValueType.INT32 -> R.string.type_int32
    ValueType.FLOAT32 -> R.string.type_float32
    ValueType.FLOAT64 -> R.string.type_float64
}

fun inputErrorText(error: InputError): Int = when (error) {
    InputError.EMPTY -> R.string.input_empty
    InputError.BAD_HEX -> R.string.input_bad_hex
    InputError.FRAME_TOO_SHORT -> R.string.input_too_short
    InputError.FRAME_TOO_LONG -> R.string.input_too_long
    InputError.CRC_MISMATCH -> R.string.input_crc
    InputError.BAD_SLAVE -> R.string.input_slave
    InputError.BAD_ADDRESS -> R.string.input_address
    InputError.BAD_NOTATION -> R.string.input_notation
    InputError.BAD_COUNT -> R.string.input_count
    InputError.TOO_MANY -> R.string.input_too_many
    InputError.PAST_END -> R.string.input_past_end
    InputError.BAD_VALUE -> R.string.input_value
    InputError.EMPTY_SCRIPT -> R.string.script_empty
    InputError.UNKNOWN_COMMAND -> R.string.script_unknown
    InputError.MISSING_PARAMETER -> R.string.script_missing
    InputError.TOO_MANY_PARAMETERS -> R.string.script_extra
    InputError.BAD_TYPE -> R.string.script_type
    InputError.BAD_EXPRESSION -> R.string.script_expression
}
