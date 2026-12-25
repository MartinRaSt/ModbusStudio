// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/session/ModbusSession.kt
package cz.radvansky.modbusstudio.session

import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.protocol.*
import cz.radvansky.modbusstudio.transport.ModbusTransport
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class Direction { TX, RX, ERR }

/** [bytes] are those that really travelled, on a network with its header and without CRC. */
class CommEvent(
    val direction: Direction, val bytes: ByteArray, val info: FrameInfo?, val error: ModbusException?, val simulated: Boolean, val network: Boolean
)

private val FINAL_ERRORS = setOf(ModbusError.EXCEPTION, ModbusError.UNSUPPORTED_SETTINGS, ModbusError.DISCONNECTED)

// Time for the devices to carry out a broadcast, 100 to 200 ms in the standard
private const val BROADCAST_PAUSE_MS = 200

/** The only owner of the connection: one request at a time, everything is reported to [record]. */
class ModbusSession(private val record: suspend (CommEvent) -> Unit) {
    private val bus = Mutex()
    var transport: ModbusTransport? = null

    /** [exact] sends and returns bytes without checking the answer, for non-standard devices. */
    suspend fun exchange(tx: ByteArray, device: DeviceProfile, exact: Boolean = false): ByteArray = bus.withLock {
        // Only reads are repeated: a lost answer does not mean the write was not done
        var attemptsLeft = if (!exact && tx[1].toInt() in 0x01..0x04) device.retries else 0
        while (true) {
            try {
                return@withLock attempt(tx, device, exact)
            } catch (e: ModbusException) {
                if (attemptsLeft-- <= 0 || e.error in FINAL_ERRORS) throw e
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    private suspend fun attempt(tx: ByteArray, device: DeviceProfile, exact: Boolean): ByteArray {
        val link = transport ?: throw ModbusException(ModbusError.DISCONNECTED)
        suspend fun log(direction: Direction, frame: ByteArray, error: ModbusException? = null) = (direction == Direction.TX).let { request ->
            record(CommEvent(direction, link.onWire(frame, request), describe(frame, request), error, link.isSimulated, link.isNetwork))
        }
        log(Direction.TX, tx)
        var rx = ByteArray(0)
        val broadcast = tx[0].toInt() == BROADCAST
        // Reads and exact bytes are for non-standard devices, which may answer
        val noAnswer = broadcast && !exact && isWrite(tx)
        val waiting = if (noAnswer) device.copy(timeoutMs = minOf(device.timeoutMs, BROADCAST_PAUSE_MS)) else device
        try {
            rx = try {
                link.transceive(tx, waiting, exact)
            } catch (e: IllegalArgumentException) {
                throw ModbusException(ModbusError.UNSUPPORTED_SETTINGS)
            }
            if (rx.isEmpty() && broadcast) return rx
            if (exact) { if (rx.isEmpty()) throw ModbusException(ModbusError.NO_RESPONSE) } else checkResponse(tx, rx)
            log(Direction.RX, rx)
            return rx
        } catch (e: ModbusException) {
            log(Direction.ERR, rx, e)
            throw e
        }
    }
}
