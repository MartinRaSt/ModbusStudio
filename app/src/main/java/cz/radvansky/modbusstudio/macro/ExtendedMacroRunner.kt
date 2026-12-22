// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/macro/ExtendedMacroRunner.kt
package cz.radvansky.modbusstudio.macro

import cz.radvansky.modbusstudio.model.ValueType
import cz.radvansky.modbusstudio.model.WordOrder
import cz.radvansky.modbusstudio.protocol.*
import cz.radvansky.modbusstudio.storage.StudioRepository
import cz.radvansky.modbusstudio.usb.UsbRs485Client
import kotlinx.coroutines.delay

class ExtendedMacroRunner(
    private val client: UsbRs485Client,
    private val repo: StudioRepository
) {
    private val vars = mutableMapOf<String, Double>()

    suspend fun run(script: String, order: WordOrder = WordOrder.ABCD, onLine: (String) -> Unit) {
        val lines = script.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        for (line in lines) {
            val parts = line.split(Regex("\\s+"))
            val cmd = parts[0].uppercase()
            try {
                when (cmd) {
                    "DELAY" -> delay(parts[1].toLong())
                    "READ_COIL" -> {
                        val tx = ModbusCodec.buildFc01Coils(parts[1].toInt(), parts[2].toInt(), parts[3].toInt())
                        val rx = client.transceive(tx)
                        repo.appendLog("TX", "FC01", tx.toHex())
                        repo.appendLog("RX", "FC01", rx.toHex())
                        onLine("COIL RX: ${rx.toHex()}")
                    }
                    "READ_HR", "READ_IR" -> {
                        val id = parts[1].toInt()
                        val addr = parts[2].toInt()
                        val qty = parts[3].toInt()
                        val type = parseType(parts, 4, ValueType.UINT16)
                        val expr = extractCalc(line)

                        val tx = if (cmd == "READ_HR") ModbusCodec.buildFc03Holding(id, addr, qty)
                        else ModbusCodec.buildFc04Input(id, addr, qty)
                        val rx = client.transceive(tx)
                        val payload = ModbusCodec.extractPayload(rx)
                        val decoded = ValueConverter.decode(payload, type, order)
                        val num = decoded.toDoubleOrNull()
                        val calcStr = if (num != null && expr != null) {
                            val res = ValueConverter.evalExpression(expr, num)
                            vars["last"] = res
                            " => CALC($expr) = $res"
                        } else {
                            num?.let { vars["last"] = it }
                            ""
                        }
                        val ascii = ValueConverter.decode(payload, ValueType.ASCII, order)
                        repo.appendLog("TX", cmd, tx.toHex(), "id=$id addr=$addr qty=$qty")
                        repo.appendLog("RX", "$cmd/$type", rx.toHex(), "ascii=$ascii decoded=$decoded$calcStr")
                        onLine("RX [$type]: $decoded$calcStr | HEX=${rx.toHex()}")
                    }
                    "WRITE_REG_VAL" -> {
                        val id = parts[1].toInt()
                        val addr = parts[2].toInt()
                        val type = ValueType.valueOf(parts[3].uppercase())
                        val rawVal = if (parts[4].startsWith("$")) (vars[parts[4].drop(1)] ?: 0.0).toString() else parts[4]
                        val regs = ValueConverter.encodeRegisters(rawVal, type, order)
                        val tx = if (regs.size == 1) ModbusCodec.buildFc06WriteReg(id, addr, regs.first())
                        else ModbusCodec.buildFc10WriteRegs(id, addr, regs)
                        val rx = client.transceive(tx)
                        repo.appendLog("TX", "WRITE_$type", tx.toHex(), "val=$rawVal")
                        repo.appendLog("RX", "WRITE_$type", rx.toHex(), "ok=${ModbusCodec.verifyCrc(rx)}")
                        onLine("WRITE $type ($rawVal) -> RX: ${rx.toHex()}")
                    }
                    else -> onLine("SKIP/UNKNOWN: $line")
                }
            } catch (e: Exception) {
                repo.appendLog("ERR", cmd, e.message ?: "error", line)
                onLine("ERR [$line]: ${e.message}")
            }
        }
    }

    private fun parseType(parts: List<String>, idx: Int, default: ValueType): ValueType =
        if (parts.size > idx && parts[idx].uppercase() != "CALC") {
            runCatching { ValueType.valueOf(parts[idx].uppercase()) }.getOrDefault(default)
        } else default

    private fun extractCalc(line: String): String? =
        Regex("CALC\\s+(.+)$", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1)?.trim()
}