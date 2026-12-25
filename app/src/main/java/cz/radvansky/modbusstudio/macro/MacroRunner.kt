// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/macro/MacroRunner.kt
package cz.radvansky.modbusstudio.macro

import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.protocol.InputException
import cz.radvansky.modbusstudio.protocol.ModbusCodec
import cz.radvansky.modbusstudio.protocol.ModbusError
import cz.radvansky.modbusstudio.protocol.ModbusException
import cz.radvansky.modbusstudio.protocol.ValueConverter
import cz.radvansky.modbusstudio.protocol.bits
import cz.radvansky.modbusstudio.protocol.toHex
import cz.radvansky.modbusstudio.session.ModbusSession
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.abs

/** Result of one command. [values] has one item per series name; null is a value that was not read. */
class CommandResult(val command: MacroCommand, val values: List<Double?>, val text: String, val error: Exception?)

/** One pass through the script, [number] is counted from 1. */
class Cycle(val number: Int, val timeMs: Long, val results: List<CommandResult>)

class MacroRunner(private val session: ModbusSession, private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private var last: Double? = null

    /**
     * [repeat] 0 means until stopped. Cycles start [intervalMs] apart and never overlap; a late one starts at once.
     * A failed command does not end the run, a lost connection does.
     */
    suspend fun run(commands: List<MacroCommand>, device: DeviceProfile, repeat: Int, intervalMs: Long, onCycle: suspend (Cycle) -> Unit) {
        var number = 0
        var start = clock()
        while (true) {
            number++
            last = null
            val time = System.currentTimeMillis()
            val results = mutableListOf<CommandResult>()
            for (command in commands) {
                when (command) {
                    is DelayCommand -> delay(command.ms)
                    is ModbusCommand -> results += execute(command, device)
                    is RawMacroCommand -> results += execute(command, device)
                }
                // Keep what was read before the connection was lost
                if ((results.lastOrNull()?.error as? ModbusException)?.error == ModbusError.DISCONNECTED) break
            }
            onCycle(Cycle(number, time, results))
            (results.lastOrNull()?.error as? ModbusException)?.takeIf { it.error == ModbusError.DISCONNECTED }?.let { throw it }
            if (number == repeat) return
            start = maxOf(start + intervalMs, clock())
            delay(start - clock())
        }
    }

    private suspend fun execute(command: RawMacroCommand, device: DeviceProfile): CommandResult = try {
        CommandResult(command, emptyList(), session.exchange(command.frame, device, command.exact).toHex().ifEmpty { "OK" }, null)
    } catch (e: ModbusException) {
        CommandResult(command, emptyList(), "", e)
    }

    private suspend fun execute(command: ModbusCommand, device: DeviceProfile): CommandResult = try {
        val form = if (LAST in command.form.value) command.form.copy(value = command.form.value.replace(LAST, number(last ?: throw NoValueException()))) else command.form
        val rx = session.exchange(form.build(command.slave ?: device.slaveId, device.wordOrder).frame, device)
        when {
            !form.isRead -> CommandResult(command, emptyList(), "OK", null)
            form.isBits -> bits(ModbusCodec.extractPayload(rx)).take(command.seriesNames.size).let { read ->
                CommandResult(command, read.map { it.toDouble() }, read.joinToString(" "), null)
            }
            else -> readRegisters(command, ModbusCodec.extractPayload(rx), device)
        }
    } catch (e: Exception) {
        if (e !is ModbusException && e !is InputException && e !is NoValueException) throw e
        // A write after a failed read must not use an older value
        if (command.form.isRead) last = null
        CommandResult(command, command.seriesNames.map { null }, "", e)
    }

    private fun readRegisters(command: ModbusCommand, payload: ByteArray, device: DeviceProfile): CommandResult {
        val data = payload.copyOf(command.usedBytes ?: payload.size)
        val decoded = ValueConverter.decodeAll(data, command.form.type, device.wordOrder)
        if (command.seriesNames.isEmpty()) return CommandResult(command, emptyList(), decoded.single(), null)
        val values = decoded.map { text ->
            text.toDouble().takeIf { it.isFinite() }?.let { if (command.calc != null) ValueConverter.evalExpression(command.calc, it) else it }?.takeIf { it.isFinite() }
        }
        last = values.last()
        return CommandResult(command, values, values.joinToString("   ") { if (it == null) "NaN" else number(it) }, null)
    }
}

/** \$last was used, but no value has been read. */
class NoValueException : Exception("No value has been read")

/** Whole numbers without ".0", so they can be written to integer registers; very large and small ones with an exponent. */
fun number(value: Double): String {
    val size = abs(value)
    if (value == 0.0) return "0"
    if (size >= 1e15 || size < 1e-6) return value.toString()
    return BigDecimal(value).round(MathContext(15)).stripTrailingZeros().toPlainString()
}

/** Series names of a script, unique even when an address is read twice. */
fun seriesNames(commands: List<MacroCommand>): List<String> {
    val used = mutableMapOf<String, Int>()
    return commands.filterIsInstance<ModbusCommand>().flatMap { it.seriesNames }.map { name ->
        val n = used.merge(name, 1, Int::plus)!!
        if (n == 1) name else "$name ($n)"
    }
}
