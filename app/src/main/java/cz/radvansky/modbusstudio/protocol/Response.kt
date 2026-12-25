// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/protocol/Response.kt
package cz.radvansky.modbusstudio.protocol

enum class ModbusError { NO_RESPONSE, INCOMPLETE, BAD_CRC, WRONG_SLAVE, WRONG_FUNCTION, WRONG_DATA, EXCEPTION, UNSUPPORTED_SETTINGS, DISCONNECTED }

class ModbusException(val error: ModbusError, val code: Int = 0) :
    Exception(if (error == ModbusError.EXCEPTION) "Modbus exception $code" else error.name)

/** The device itself refused the command; codes 10 and 11 are sent by a network gateway when the device is silent. */
val ModbusException.isFromDevice get() = error == ModbusError.EXCEPTION && code !in 10..11

/** What a frame says; fields that do not apply are null or empty. */
data class FrameInfo(
    val slave: Int,
    val function: Int,
    val address: Int? = null,
    val count: Int? = null,
    val values: List<Int> = emptyList(),
    val exception: Int? = null,
    val crcOk: Boolean = false
)

private fun ByteArray.u8(i: Int) = this[i].toInt() and 0xFF
private fun ByteArray.u16(i: Int) = (u8(i) shl 8) or u8(i + 1)

fun describe(frame: ByteArray, isRequest: Boolean): FrameInfo? {
    if (frame.size < 4) return null
    val info = FrameInfo(frame.u8(0), frame.u8(1) and 0x7F, crcOk = ModbusCodec.verifyCrc(frame))
    val function = frame.u8(1)
    if (!info.crcOk || frame.size < 5) return info
    return when {
        function and 0x80 != 0 -> info.copy(exception = frame.u8(2))
        !isRequest && function in 0x01..0x04 -> {
            val data = frame.copyOfRange(3, frame.size - 2)
            info.copy(values = if (function <= 0x02) bits(data) else words(data))
        }
        frame.size < 8 -> info
        function in 0x01..0x04 || function == 0x0F || function == 0x10 -> info.copy(address = frame.u16(2), count = frame.u16(4))
        function == 0x05 || function == 0x06 -> info.copy(address = frame.u16(2), values = listOf(frame.u16(4)))
        else -> info
    }
}

fun bits(data: ByteArray): List<Int> = data.flatMap { b -> (0..7).map { (b.toInt() ushr it) and 1 } }

private fun words(data: ByteArray): List<Int> = (0 until data.size - 1 step 2).map { data.u16(it) }

/** Throws unless [response] is a valid answer to [request]. */
fun checkResponse(request: ByteArray, response: ByteArray) {
    fun fail(error: ModbusError, code: Int = 0): Nothing = throw ModbusException(error, code)
    if (response.isEmpty()) fail(ModbusError.NO_RESPONSE)
    val expected = expectedLength(response)
    if (response.size < 5 || (expected != null && response.size < expected)) fail(ModbusError.INCOMPLETE)
    if (!ModbusCodec.verifyCrc(response)) fail(ModbusError.BAD_CRC)
    if (response[0] != request[0] && request.u8(0) != ANY_ADDRESS) fail(ModbusError.WRONG_SLAVE)
    val function = request.u8(1)
    if (response.u8(1) == function or 0x80) fail(ModbusError.EXCEPTION, response.u8(2))
    if (response.u8(1) != function) fail(ModbusError.WRONG_FUNCTION)
    val ok = when (function) {
        0x01, 0x02 -> response.size == expected && response.u8(2) == (request.u16(4) + 7) / 8
        0x03, 0x04 -> response.size == expected && response.u8(2) == request.u16(4) * 2
        0x05, 0x06, 0x0F, 0x10 -> response.size == 8 && (2..5).all { response[it] == request[it] }
        else -> true
    }
    if (!ok) fail(ModbusError.WRONG_DATA)
}

private fun expectedLength(rx: ByteArray): Int? {
    if (rx.size < 3) return null
    val function = rx.u8(1)
    return when {
        function and 0x80 != 0 -> 5
        function in 0x01..0x04 -> 5 + rx.u8(2)
        function == 0x05 || function == 0x06 || function == 0x0F || function == 0x10 -> 8
        else -> null
    }
}

/** Collects received bytes; decides when the answer is complete and removes the echo of the request. */
class FrameAssembler(private val tx: ByteArray, private val ignoreEcho: Boolean, private val exact: Boolean) {
    private var rx = ByteArray(0)

    fun add(data: ByteArray) { rx += data }

    val size get() = rx.size

    /** Only a hint to finish early: unknown functions always wait for silence on the line. */
    val isComplete: Boolean
        get() {
            if (exact || (ignoreEcho && rx.size < tx.size)) return false
            val body = result()
            return body.size == expectedLength(body) && ModbusCodec.verifyCrc(body)
        }

    fun result(): ByteArray =
        if (ignoreEcho && rx.size >= tx.size && rx.copyOf(tx.size).contentEquals(tx)) rx.copyOfRange(tx.size, rx.size) else rx
}
