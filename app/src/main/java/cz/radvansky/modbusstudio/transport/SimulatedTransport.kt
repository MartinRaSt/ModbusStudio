// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/transport/SimulatedTransport.kt
package cz.radvansky.modbusstudio.transport

import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.protocol.ANY_ADDRESS
import cz.radvansky.modbusstudio.protocol.BROADCAST
import cz.radvansky.modbusstudio.protocol.ModbusCodec
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sin

/** Practice device: answers at the address of the selected device, registers change slowly until they are written. */
class SimulatedTransport : ModbusTransport {
    override val isSimulated = true
    private val registers = mutableMapOf<Int, Int>()
    private val coils = mutableMapOf<Int, Boolean>()
    private var step = 0

    override suspend fun transceive(tx: ByteArray, device: DeviceProfile, exact: Boolean): ByteArray {
        delay(60)
        if (tx.size < 8 || !ModbusCodec.verifyCrc(tx)) return ByteArray(0)
        return when (tx[0].toInt() and 0xFF) {
            BROADCAST -> { answer(tx); ByteArray(0) }
            // Answers with its own address, as real devices do
            ANY_ADDRESS -> {
                val own = if (device.slaveId in 1..247) device.slaveId else 1
                answer(ModbusCodec.withCrc(byteArrayOf(own.toByte()) + tx.copyOfRange(1, tx.size - 2)))
            }
            device.slaveId -> answer(tx)
            else -> ByteArray(0)
        }
    }

    private fun answer(tx: ByteArray): ByteArray {
        step++
        val address = u16(tx, 2)
        val arg = u16(tx, 4)
        return when (tx[1].toInt()) {
            0x01, 0x02 -> {
                val data = ByteArray((arg + 7) / 8)
                repeat(arg) { i ->
                    if (coils[address + i] ?: ((address + i) % 3 == 0)) data[i / 8] = (data[i / 8].toInt() or (1 shl (i % 8))).toByte()
                }
                reply(tx, byteArrayOf(data.size.toByte()) + data)
            }
            0x03, 0x04 -> {
                val data = (0 until arg).flatMap { i ->
                    val v = registers[address + i] ?: (1000 + 500 * sin(step / 8.0 + i)).roundToInt()
                    listOf((v ushr 8).toByte(), v.toByte())
                }.toByteArray()
                reply(tx, byteArrayOf(data.size.toByte()) + data)
            }
            0x05 -> { coils[address] = arg == 0xFF00; tx }
            0x06 -> { registers[address] = arg; tx }
            0x0F -> { repeat(arg) { i -> coils[address + i] = (tx[7 + i / 8].toInt() ushr (i % 8)) and 1 == 1 }; reply(tx, tx.copyOfRange(2, 6)) }
            0x10 -> { repeat(arg) { i -> registers[address + i] = u16(tx, 7 + 2 * i) }; reply(tx, tx.copyOfRange(2, 6)) }
            else -> ModbusCodec.withCrc(byteArrayOf(tx[0], (tx[1].toInt() or 0x80).toByte(), 1))
        }
    }

    override fun close() = Unit

    private fun reply(tx: ByteArray, body: ByteArray) = ModbusCodec.withCrc(tx.copyOf(2) + body)
    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
}
