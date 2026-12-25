// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/macro/MacroScript.kt
package cz.radvansky.modbusstudio.macro

import cz.radvansky.modbusstudio.model.ValueType
import cz.radvansky.modbusstudio.model.WordOrder
import cz.radvansky.modbusstudio.protocol.CommandForm
import cz.radvansky.modbusstudio.protocol.CountUnit
import cz.radvansky.modbusstudio.protocol.InputError
import cz.radvansky.modbusstudio.protocol.InputException
import cz.radvansky.modbusstudio.protocol.SLAVE_IDS
import cz.radvansky.modbusstudio.protocol.ValueConverter
import cz.radvansky.modbusstudio.protocol.byteSize
import cz.radvansky.modbusstudio.protocol.isWrite
import cz.radvansky.modbusstudio.protocol.prepareRaw

/** [line] is counted from 1. */
class ScriptException(val line: Int, val error: InputError) : Exception("Line $line: $error")

sealed interface MacroCommand {
    /** The line as the user wrote it. */
    val text: String
}

class DelayCommand(override val text: String, val ms: Long) : MacroCommand

/** Bytes typed by the user, the device address is one of them. [exact] sends them without a CRC and does not check the answer. */
class RawMacroCommand(override val text: String, val frame: ByteArray, val exact: Boolean) : MacroCommand

/**
 * [slave] null means the address of the selected device. [usedBytes] limits the data of a register read.
 * The value of [form] may be "$last", which is replaced before sending.
 */
class ModbusCommand(
    override val text: String, val slave: Int?, val form: CommandForm, val usedBytes: Int? = null, val calc: String? = null
) : MacroCommand {
    /** Names of the values this command reads, for example "HR 100"; empty for a write or a text. */
    val seriesNames: List<String> = form.takeIf { it.isRead }?.build(1, WordOrder.ABCD)?.range?.let { range ->
        val prefix = when (form.function) { 1 -> "C"; 2 -> "DI"; 3 -> "HR"; else -> "IR" }
        when {
            form.isBits -> List(range.quantity) { "$prefix ${range.address + it}" }
            form.type.byteSize == 1 -> emptyList()
            else -> List((usedBytes ?: range.usedBytes) / form.type.byteSize) { "$prefix ${range.address + it * form.type.byteSize / 2}" }
        }
    } ?: emptyList()
}

/** Checks the whole script first, so a mistake on the last line is found before anything is sent. */
fun parseScript(script: String): List<MacroCommand> {
    val commands = script.lines().mapIndexedNotNull { index, raw ->
        val text = raw.trim()
        if (text.isEmpty() || text.startsWith("#")) null
        else try {
            parseLine(text)
        } catch (e: InputException) {
            throw ScriptException(index + 1, e.error)
        }
    }
    if (commands.isEmpty()) throw ScriptException(1, InputError.EMPTY_SCRIPT)
    return commands
}

/** False also for a script with a mistake, which cannot run. */
fun writes(script: String): Boolean = try {
    parseScript(script).any { (it is ModbusCommand && !it.form.isRead) || (it is RawMacroCommand && isWrite(it.frame)) }
} catch (e: ScriptException) {
    false
}

private fun fail(error: InputError): Nothing = throw InputException(error)

private fun parseLine(text: String): MacroCommand {
    val calcAt = Regex("\\sCALC(\\s|$)", RegexOption.IGNORE_CASE).find(text)
    val parts = (if (calcAt == null) text else text.take(calcAt.range.first)).split(Regex("\\s+"))
    val calc = calcAt?.let { text.drop(it.range.last + 1).trim() }
    fun arg(i: Int) = parts.getOrNull(i) ?: fail(InputError.MISSING_PARAMETER)
    val name = parts[0].uppercase()
    if (name == "DELAY") {
        val ms = arg(1).toLongOrNull()?.takeIf { it in 0..MAX_DELAY_MS && parts.size == 2 } ?: fail(InputError.BAD_VALUE)
        return DelayCommand(text, ms)
    }
    if (name == "SEND_HEX" || name == "SEND_EXACT") {
        val exact = name == "SEND_EXACT"
        arg(1)
        return RawMacroCommand(text, prepareRaw(text.drop(name.length), exact).frame, exact)
    }
    val function = when (name) {
        "READ_COIL" -> 1
        "READ_DI" -> 2
        "READ_HR" -> 3
        "READ_IR" -> 4
        "WRITE_COIL" -> 5
        "WRITE_REG_VAL" -> 6
        "WRITE_COILS" -> 15
        "WRITE_REGS" -> 16
        else -> fail(InputError.UNKNOWN_COMMAND)
    }
    val slave = arg(1).let { if (it == "@") null else it.toIntOrNull()?.takeIf { n -> n in SLAVE_IDS } ?: fail(InputError.BAD_SLAVE) }
    val base = CommandForm(function, arg(2))
    val command = when (function) {
        1, 2 -> {
            if (parts.size > 4 || calc != null) fail(InputError.TOO_MANY_PARAMETERS)
            ModbusCommand(text, slave, base.copy(count = arg(3)))
        }
        3, 4 -> registerRead(text, slave, base.copy(count = arg(3)), parts.drop(4), calc)
        else -> write(text, slave, base, parts, calc)
    }
    // Finds every mistake in addresses, counts and values; $last is only known during the run
    val value = command.form.value
    val misused = LAST in value && (function == 15 || command.form.type.byteSize == 1 || value.split(Regex("[\\s;]+")).any { LAST in it && it != LAST })
    if (misused) fail(InputError.BAD_VALUE)
    command.form.copy(value = value.replace(LAST, "0")).build(slave ?: 1, WordOrder.ABCD)
    return command
}

private fun registerRead(text: String, slave: Int?, form: CommandForm, options: List<String>, calc: String?): ModbusCommand {
    val rest = options.toMutableList()
    val type = if (rest.isNotEmpty() && !rest[0].equals("BYTES", ignoreCase = true)) parseType(rest.removeAt(0)) else ValueType.UINT16
    var used: Int? = null
    if (rest.isNotEmpty() && rest[0].equals("BYTES", ignoreCase = true)) {
        used = rest.getOrNull(1)?.toIntOrNull() ?: fail(InputError.BAD_COUNT)
        repeat(2) { rest.removeAt(0) }
    }
    if (rest.isNotEmpty()) fail(InputError.TOO_MANY_PARAMETERS)
    val available = form.build(1, WordOrder.ABCD).range!!.usedBytes
    if ((used ?: available) !in type.byteSize..available) fail(InputError.BAD_COUNT)
    if (calc != null) {
        if (type.byteSize == 1) fail(InputError.BAD_EXPRESSION)
        try {
            ValueConverter.evalExpression(calc.ifEmpty { fail(InputError.BAD_EXPRESSION) }, 1.0)
        } catch (e: InputException) {
            throw e
        } catch (e: RuntimeException) {
            fail(InputError.BAD_EXPRESSION)
        }
    }
    return ModbusCommand(text, slave, form.copy(type = type), used, calc)
}

private fun write(text: String, slave: Int?, base: CommandForm, parts: List<String>, calc: String?): ModbusCommand {
    if (calc != null) fail(InputError.TOO_MANY_PARAMETERS)
    if (parts.size < 4) fail(InputError.MISSING_PARAMETER)
    val form = when (base.function) {
        5 -> base.copy(on = when (parts[3].uppercase()) { "ON", "1" -> true; "OFF", "0" -> false; else -> fail(InputError.BAD_VALUE) })
            .also { if (parts.size > 4) fail(InputError.TOO_MANY_PARAMETERS) }
        15 -> base.copy(value = parts.drop(3).joinToString(" "))
        else -> {
            val type = parseType(parts[3])
            // A text may contain spaces, so it is taken from the original line
            val value = text.split(Regex("\\s+"), limit = 5).getOrNull(4) ?: fail(InputError.MISSING_PARAMETER)
            val single = base.function == 6 && type.byteSize == 2 && parts.size == 5
            base.copy(function = if (single) 6 else 16, type = type, value = value)
        }
    }
    return ModbusCommand(text, slave, form)
}

private fun parseType(text: String): ValueType = ValueType.entries.find { it.name.equals(text, ignoreCase = true) } ?: fail(InputError.BAD_TYPE)

/** The script line for a form; throws InputException when the form is not valid. */
fun scriptLine(form: CommandForm, calc: String = ""): String {
    val range = form.build(1, WordOrder.ABCD).range
    val address = range?.address ?: form.startAddress()
    val line = when (form.function) {
        1 -> "READ_COIL @ $address ${range!!.quantity}"
        2 -> "READ_DI @ $address ${range!!.quantity}"
        3, 4 -> (if (form.function == 3) "READ_HR" else "READ_IR") + " @ $address ${range!!.quantity} ${form.type}" +
            (if (range.usedBytes != range.quantity * 2) " BYTES ${range.usedBytes}" else "") +
            (if (calc.isNotBlank()) " CALC ${calc.trim()}" else "")
        5 -> "WRITE_COIL @ $address ${if (form.on) "ON" else "OFF"}"
        6 -> "WRITE_REG_VAL @ $address ${form.type} ${form.value.trim()}"
        15 -> "WRITE_COILS @ $address ${form.value.trim()}"
        else -> "WRITE_REGS @ $address ${form.type} ${form.value.trim()}"
    }
    try {
        parseScript(line)
    } catch (e: ScriptException) {
        fail(e.error)
    }
    return line
}

/** The form and expression for a script the form can represent, otherwise null. */
fun formOf(script: String): Pair<CommandForm, String>? {
    val command = try {
        parseScript(script).singleOrNull() as? ModbusCommand
    } catch (e: ScriptException) {
        null
    } ?: return null
    if (command.slave != null || LAST in command.form.value || script.trim().contains('#')) return null
    val form = if (command.usedBytes != null) command.form.copy(count = "${command.usedBytes}", unit = CountUnit.BYTES) else command.form
    val calc = command.calc ?: ""
    return (form to calc).takeIf { scriptLine(form, calc).let { line -> formEquivalent(line, command) } }
}

private fun formEquivalent(line: String, command: ModbusCommand): Boolean {
    val other = parseScript(line).single() as ModbusCommand
    return other.form == command.form.copy(address = other.form.address) && (other.usedBytes ?: 0) == (command.usedBytes ?: 0) && other.calc == command.calc
}

const val LAST = "\$last"
private const val MAX_DELAY_MS = 86_400_000L
