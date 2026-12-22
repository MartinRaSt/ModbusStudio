// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/macro/ExtendedMacroRunner.kt
package cz.radvansky.modbusstudio.macro

import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.model.ValueType
import cz.radvansky.modbusstudio.protocol.ModbusCodec
import cz.radvansky.modbusstudio.protocol.ValueConverter
import cz.radvansky.modbusstudio.protocol.bits
import cz.radvansky.modbusstudio.session.ModbusSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

class ExtendedMacroRunner(private val session: ModbusSession) {
    private val vars = mutableMapOf<String, Double>()

    /** Runs with the serial settings and word order of [device]; the slave ID is taken from the script. */
    suspend fun run(script: String, device: DeviceProfile, onLine: (line: String, result: Result<String>) -> Unit) {
        for (line in commandLines(script)) {
            val result = try {
                Result.success(runLine(line, device))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            onLine(line, result)
        }
    }

    private suspend fun runLine(line: String, device: DeviceProfile): String {
        val parts = line.split(Regex("\\s+"))
        fun arg(i: Int) = parts.getOrNull(i) ?: throw IllegalArgumentException("Missing parameter $i")
        when (val cmd = parts[0].uppercase()) {
            "DELAY" -> {
                delay(arg(1).toLong())
                return ""
            }
            "READ_COIL" -> {
                val count = arg(3).toInt()
                val rx = session.exchange(ModbusCodec.buildFc01Coils(arg(1).toInt(), arg(2).toInt(), count), device)
                return bits(ModbusCodec.extractPayload(rx)).take(count).joinToString(" ")
            }
            "READ_HR", "READ_IR" -> {
                val id = arg(1).toInt()
                val addr = arg(2).toInt()
                val qty = arg(3).toInt()
                val type = parts.getOrNull(4)?.uppercase()?.takeIf { it != "CALC" }?.let { ValueType.valueOf(it) } ?: ValueType.UINT16
                val tx = if (cmd == "READ_HR") ModbusCodec.buildFc03Holding(id, addr, qty) else ModbusCodec.buildFc04Input(id, addr, qty)
                val decoded = ValueConverter.decode(ModbusCodec.extractPayload(session.exchange(tx, device)), type, device.wordOrder)
                val number = decoded.toDoubleOrNull() ?: return decoded
                val expr = extractCalc(line)
                val value = if (expr != null) ValueConverter.evalExpression(expr, number) else number
                vars["last"] = value
                return if (expr != null) "$decoded => $value" else decoded
            }
            "WRITE_REG_VAL" -> {
                val id = arg(1).toInt()
                val addr = arg(2).toInt()
                val raw = arg(4)
                // Writing a made-up value to a device would be dangerous, so an unset variable is an error
                val value = if (raw.startsWith("$")) (vars[raw.drop(1)] ?: throw IllegalArgumentException("Variable $raw has no value")).toString() else raw
                val regs = ValueConverter.encodeRegisters(value, ValueType.valueOf(arg(3).uppercase()), device.wordOrder)
                session.exchange(
                    if (regs.size == 1) ModbusCodec.buildFc06WriteReg(id, addr, regs.first()) else ModbusCodec.buildFc10WriteRegs(id, addr, regs),
                    device
                )
                return "$value OK"
            }
            else -> throw IllegalArgumentException("Unknown command $cmd")
        }
    }

    private fun extractCalc(line: String): String? =
        Regex("CALC\\s+(.+)$", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1)?.trim()

    companion object {
        fun commandLines(script: String) = script.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

        fun writes(script: String) = commandLines(script).any { it.startsWith("WRITE", ignoreCase = true) }
    }
}
