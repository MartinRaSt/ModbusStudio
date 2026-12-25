// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/CommandFields.kt
package cz.radvansky.modbusstudio.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.model.ValueType
import cz.radvansky.modbusstudio.protocol.CommandForm
import cz.radvansky.modbusstudio.protocol.CountUnit

val CommandFormSaver: Saver<CommandForm, Any> = listSaver(
    { listOf(it.function, it.address, it.documentationAddress, it.count, it.unit.name, it.type.name, it.value, it.on) },
    { CommandForm(it[0] as Int, it[1] as String, it[2] as Boolean, it[3] as String, CountUnit.valueOf(it[4] as String), ValueType.valueOf(it[5] as String), it[6] as String, it[7] as Boolean) }
)

val FUNCTIONS = listOf(1, 2, 3, 4, 5, 6, 15, 16)
private val ONE_REGISTER = listOf(ValueType.UINT16, ValueType.INT16)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlowFields(content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)

/** What to do, from which address and how much; shared by Communication and macros. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CommandFields(form: CommandForm, onChange: (CommandForm) -> Unit) {
    Dropdown(stringResource(R.string.function_label), FUNCTIONS.map { it to stringResource(functionName(it)) }, form.function, {
        onChange(form.copy(function = it, type = if (it == 6 && form.type !in ONE_REGISTER) ValueType.UINT16 else form.type))
    })
    FlowFields {
        BigField(stringResource(if (form.isRead) R.string.address_start else R.string.address_write), form.address, { onChange(form.copy(address = it)) }, Modifier.width(170.dp))
        if (form.isRead) BigField(stringResource(if (form.isBits) R.string.count_bits else R.string.count_label), form.count, { onChange(form.copy(count = it)) }, Modifier.width(120.dp), numeric = true)
        // Next to the address: lower down it would be hidden below the edge of the screen
        val wide = Modifier.weight(1f).widthIn(min = 260.dp)
        when (form.function) {
            5 -> Choice(stringResource(R.string.coil_state), listOf(true to stringResource(R.string.coil_on), false to stringResource(R.string.coil_off)), form.on, { onChange(form.copy(on = it)) }, wide)
            15 -> BigField(stringResource(R.string.value_bits), form.value, { onChange(form.copy(value = it)) }, wide)
            6 -> BigField(stringResource(R.string.value_one), form.value, { onChange(form.copy(value = it)) }, wide)
            16 -> BigField(stringResource(if (form.type == ValueType.HEX) R.string.value_hex else R.string.value_many), form.value, { onChange(form.copy(value = it)) }, wide)
        }
        if (form.isRead && !form.isBits) Dropdown(
            stringResource(R.string.unit_label),
            listOf(
                CountUnit.WORDS to stringResource(R.string.unit_words), CountUnit.BYTES to stringResource(R.string.unit_bytes),
                CountUnit.VALUES to stringResource(R.string.unit_values)
            ), form.unit, { onChange(form.copy(unit = it)) }, Modifier.width(240.dp)
        )
        if (!form.isBits && form.function != 5 && form.function != 15) {
            val types = if (form.function == 6) ONE_REGISTER else ValueType.entries
            Dropdown(stringResource(R.string.type_label), types.map { it to stringResource(typeName(it)) }, form.type, { onChange(form.copy(type = it)) }, Modifier.width(280.dp))
        }
        BigSwitch(stringResource(R.string.address_documentation), form.documentationAddress, { onChange(form.copy(documentationAddress = it)) }, Modifier.widthIn(max = 260.dp))
    }
}

fun functionName(function: Int): Int = when (function) {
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
