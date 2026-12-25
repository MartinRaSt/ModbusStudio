// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/protocol/Command.kt
package cz.radvansky.modbusstudio.protocol

import cz.radvansky.modbusstudio.model.ValueType
import cz.radvansky.modbusstudio.model.WordOrder

enum class InputError {
    EMPTY, BAD_HEX, FRAME_TOO_SHORT, FRAME_TOO_LONG, CRC_MISMATCH,
    BAD_SLAVE, BROADCAST_READ, BAD_ADDRESS, BAD_NOTATION, BAD_COUNT, TOO_MANY, PAST_END, BAD_VALUE, ODD_BYTES,
    EMPTY_SCRIPT, UNKNOWN_COMMAND, MISSING_PARAMETER, TOO_MANY_PARAMETERS, BAD_TYPE, BAD_EXPRESSION
}

class InputException(val error: InputError) : IllegalArgumentException(error.name)

private fun fail(error: InputError): Nothing = throw InputException(error)

const val MAX_FRAME = 256
/** All devices carry out the command and none answers. */
const val BROADCAST = 0
/** Not in the standard: with some manufacturers a device answers here whatever its own address is. */
const val ANY_ADDRESS = 254
/** The standard reserves 248 to 255, but some devices use them. */
val SLAVE_IDS = 0..255
val WRITE_FUNCTIONS = setOf(0x05, 0x06, 0x0F, 0x10, 0x16, 0x17)

fun isWrite(frame: ByteArray): Boolean = frame.size > 1 && (frame[1].toInt() and 0xFF) in WRITE_FUNCTIONS

/** Accepts "01 03", "0103", "0x01,0x03" and single digits when separated. */
fun parseHex(text: String): ByteArray {
    val tokens = text.split(Regex("[\\s,;:-]+")).filter { it.isNotEmpty() }
    if (tokens.isEmpty()) fail(InputError.EMPTY)
    return tokens.flatMap { raw ->
        val token = if (raw.startsWith("0x", ignoreCase = true)) raw.drop(2) else raw
        if (token.isEmpty() || !token.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) fail(InputError.BAD_HEX)
        if (token.length > 1 && token.length % 2 != 0) fail(InputError.BAD_HEX)
        token.chunked(2).map { it.toInt(16).toByte() }
    }.toByteArray()
}

enum class CrcState { PRESENT, ADDED, EXACT }

class RawCommand(val frame: ByteArray, val crc: CrcState)

fun prepareRaw(text: String, exact: Boolean): RawCommand {
    val bytes = parseHex(text)
    if (bytes.size > MAX_FRAME) fail(InputError.FRAME_TOO_LONG)
    if (exact) return RawCommand(bytes, CrcState.EXACT)
    if (bytes.size < 2) fail(InputError.FRAME_TOO_SHORT)
    if (ModbusCodec.verifyCrc(bytes)) return RawCommand(bytes, CrcState.PRESENT)
    // A complete frame with a wrong CRC is a typing error, not a frame without CRC
    if (bytes.size == requestLength(bytes)?.plus(2)) fail(InputError.CRC_MISMATCH)
    if (bytes.size > MAX_FRAME - 2) fail(InputError.FRAME_TOO_LONG)
    return RawCommand(ModbusCodec.withCrc(bytes), CrcState.ADDED)
}

/** Length of a standard request without CRC, or null when it is not known. */
private fun requestLength(frame: ByteArray): Int? = when (frame[1].toInt()) {
    in 0x01..0x06 -> 6
    0x0F, 0x10 -> if (frame.size > 6) 7 + (frame[6].toInt() and 0xFF) else null
    else -> null
}

enum class CountUnit { WORDS, BYTES, VALUES }

/** [quantity] is what Modbus sends (bits or registers), [usedBytes] how much of the data the user wants. */
data class ReadRange(val address: Int, val quantity: Int, val usedBytes: Int) {
    val lastAddress get() = address + quantity - 1
}

class BuiltCommand(val frame: ByteArray, val range: ReadRange?)

data class CommandForm(
    val function: Int = 0x03,
    val address: String = "0",
    val documentationAddress: Boolean = false,
    val count: String = "1",
    val unit: CountUnit = CountUnit.WORDS,
    val type: ValueType = ValueType.UINT16,
    val value: String = "",
    val on: Boolean = true
) {
    val isBits get() = function == 0x01 || function == 0x02
    val isRead get() = function in 0x01..0x04

    fun build(slaveId: Int, order: WordOrder): BuiltCommand {
        if (slaveId !in SLAVE_IDS) fail(InputError.BAD_SLAVE)
        if (slaveId == BROADCAST && isRead) fail(InputError.BROADCAST_READ)
        val addr = startAddress()
        if (isRead) {
            val range = readRange(addr)
            val frame = when (function) {
                0x01 -> ModbusCodec.buildFc01Coils(slaveId, addr, range.quantity)
                0x02 -> ModbusCodec.buildFc02Discrete(slaveId, addr, range.quantity)
                0x03 -> ModbusCodec.buildFc03Holding(slaveId, addr, range.quantity)
                else -> ModbusCodec.buildFc04Input(slaveId, addr, range.quantity)
            }
            return BuiltCommand(frame, range)
        }
        return BuiltCommand(
            when (function) {
                0x05 -> ModbusCodec.buildFc05WriteCoil(slaveId, addr, on)
                0x06 -> ModbusCodec.buildFc06WriteReg(slaveId, addr, registers(order).singleOrNull() ?: fail(InputError.BAD_VALUE))
                0x0F -> {
                    val bits = value.filterNot { it.isWhitespace() || it in ",;" }
                    if (bits.isEmpty() || bits.any { it !in "01" }) fail(InputError.BAD_VALUE)
                    checkRange(addr, bits.length, 1968)
                    ModbusCodec.buildFc0FWriteCoils(slaveId, addr, bits.map { it == '1' })
                }
                0x10 -> {
                    val regs = registers(order)
                    checkRange(addr, regs.size, 123)
                    ModbusCodec.buildFc10WriteRegs(slaveId, addr, regs)
                }
                else -> error("Unsupported function $function")
            },
            null
        )
    }

    private fun registers(order: WordOrder): List<Int> {
        val items = if (type.byteSize == 1) listOf(value) else value.split(Regex("[\\s;]+")).filter { it.isNotEmpty() }
        if (items.isEmpty() || items.first().isEmpty()) fail(InputError.BAD_VALUE)
        return try {
            items.flatMap {
                if (type == ValueType.HEX) hexRegisters(it) else ValueConverter.encodeRegisters(it, type, order)
            }
        } catch (e: IllegalArgumentException) {
            fail((e as? InputException)?.error?.takeIf { it == InputError.ODD_BYTES } ?: InputError.BAD_VALUE)
        }
    }

    private fun hexRegisters(text: String): List<Int> {
        val bytes = parseHex(text)
        // Filling up the register would change the byte next to it without the user knowing
        if (bytes.size % 2 != 0) fail(InputError.ODD_BYTES)
        return bytes.toList().chunked(2).map { (hi, lo) -> ((hi.toInt() and 0xFF) shl 8) or (lo.toInt() and 0xFF) }
    }

    /** The address as it is sent. */
    fun startAddress(): Int {
        val text = address.trim()
        if (documentationAddress) return fromDocumentation(text.toIntOrNull() ?: fail(InputError.BAD_ADDRESS))
        val n = if (text.startsWith("0x", ignoreCase = true)) text.drop(2).toIntOrNull(16) else text.toIntOrNull()
        if (n == null || n !in 0..0xFFFF) fail(InputError.BAD_ADDRESS)
        return n
    }

    /** 1-based notation: a plain number from 1, or 10001 discrete inputs, 30001 input and 40001 holding registers. */
    private fun fromDocumentation(n: Int): Int {
        val prefix = when (function) {
            0x01, 0x05, 0x0F -> 0
            0x02 -> 1
            0x04 -> 3
            else -> 4
        }
        val short = n - prefix * 10_000
        val long = n - prefix * 100_000
        return when {
            prefix == 0 && n in 1..65_536 -> n - 1
            n in 1..9_999 -> n - 1
            prefix != 0 && short in 1..9_999 -> short - 1
            prefix != 0 && long in 1..65_536 -> long - 1
            else -> fail(InputError.BAD_NOTATION)
        }
    }

    private fun readRange(addr: Int): ReadRange {
        val n = count.trim().toIntOrNull() ?: fail(InputError.BAD_COUNT)
        if (n < 1) fail(InputError.BAD_COUNT)
        if (n > 2000) fail(InputError.TOO_MANY)
        if (isBits) {
            checkRange(addr, n, 2000)
            return ReadRange(addr, n, (n + 7) / 8)
        }
        val bytes = when (unit) {
            CountUnit.WORDS -> n * 2
            CountUnit.BYTES -> n
            CountUnit.VALUES -> n * type.byteSize
        }
        if (bytes < type.byteSize) fail(InputError.BAD_COUNT)
        val regs = (bytes + 1) / 2
        checkRange(addr, regs, 125)
        return ReadRange(addr, regs, bytes)
    }

    private fun checkRange(addr: Int, quantity: Int, max: Int) {
        if (quantity > max) fail(InputError.TOO_MANY)
        if (addr + quantity > 0x10000) fail(InputError.PAST_END)
    }
}

/** Bytes per value; HEX and ASCII count single bytes. */
val ValueType.byteSize: Int
    get() = when (this) {
        ValueType.HEX, ValueType.ASCII -> 1
        ValueType.UINT16, ValueType.INT16 -> 2
        ValueType.UINT32, ValueType.INT32, ValueType.FLOAT32 -> 4
        ValueType.FLOAT64 -> 8
    }
