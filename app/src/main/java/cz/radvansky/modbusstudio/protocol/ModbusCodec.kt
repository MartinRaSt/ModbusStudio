// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/protocol/ModbusCodec.kt
package cz.radvansky.modbusstudio.protocol

import cz.radvansky.modbusstudio.model.WordOrder
import java.nio.ByteBuffer
import java.nio.ByteOrder

object ModbusCodec {

    fun crc16(data: ByteArray, len: Int = data.size): Int {
        var crc = 0xFFFF
        for (i in 0 until len) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 1) != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc and 0xFFFF
    }

    fun withCrc(frame: ByteArray): ByteArray {
        val c = crc16(frame)
        return frame + byteArrayOf((c and 0xFF).toByte(), ((c ushr 8) and 0xFF).toByte())
    }

    fun verifyCrc(frame: ByteArray): Boolean {
        if (frame.size < 4) return false
        val expected = crc16(frame, frame.size - 2)
        val received = ((frame.last().toInt() and 0xFF) shl 8) or (frame[frame.size - 2].toInt() and 0xFF)
        return expected == received
    }

    fun buildFc01Coils(id: Int, addr: Int, qty: Int) = req(id, 0x01, addr, qty)
    fun buildFc02Discrete(id: Int, addr: Int, qty: Int) = req(id, 0x02, addr, qty)
    fun buildFc03Holding(id: Int, addr: Int, qty: Int) = req(id, 0x03, addr, qty)
    fun buildFc04Input(id: Int, addr: Int, qty: Int) = req(id, 0x04, addr, qty)

    fun buildFc05WriteCoil(id: Int, addr: Int, on: Boolean) =
        withCrc(byteArrayOf(id.toByte(), 0x05, hi(addr), lo(addr), if (on) 0xFF.toByte() else 0x00, 0x00))

    fun buildFc06WriteReg(id: Int, addr: Int, raw16: Int) =
        withCrc(byteArrayOf(id.toByte(), 0x06, hi(addr), lo(addr), hi(raw16), lo(raw16)))

    fun buildFc0FWriteCoils(id: Int, addr: Int, bits: List<Boolean>): ByteArray {
        val byteCount = (bits.size + 7) / 8
        val packed = ByteArray(byteCount)
        bits.forEachIndexed { idx, b ->
            if (b) packed[idx / 8] = (packed[idx / 8].toInt() or (1 shl (idx % 8))).toByte()
        }
        val head = byteArrayOf(id.toByte(), 0x0F, hi(addr), lo(addr), hi(bits.size), lo(bits.size), byteCount.toByte())
        return withCrc(head + packed)
    }

    fun buildFc10WriteRegs(id: Int, addr: Int, regs: List<Int>): ByteArray {
        val payload = ByteArray(regs.size * 2)
        regs.forEachIndexed { i, r ->
            payload[i * 2] = hi(r)
            payload[i * 2 + 1] = lo(r)
        }
        val head = byteArrayOf(id.toByte(), 0x10, hi(addr), lo(addr), hi(regs.size), lo(regs.size), payload.size.toByte())
        return withCrc(head + payload)
    }

    fun extractPayload(response: ByteArray): ByteArray {
        require(verifyCrc(response)) { "CRC error" }
        val fc = response[1].toInt() and 0xFF
        if ((fc and 0x80) != 0) {
            val code = response[2].toInt() and 0xFF
            error("Modbus exception 0x${code.toString(16).uppercase()}")
        }
        return when (fc) {
            0x01, 0x02, 0x03, 0x04 -> {
                val n = response[2].toInt() and 0xFF
                response.copyOfRange(3, 3 + n)
            }
            else -> response.copyOfRange(2, response.size - 2)
        }
    }

    private fun req(id: Int, fc: Int, addr: Int, qty: Int) =
        withCrc(byteArrayOf(id.toByte(), fc.toByte(), hi(addr), lo(addr), hi(qty), lo(qty)))

    private fun hi(v: Int) = ((v ushr 8) and 0xFF).toByte()
    private fun lo(v: Int) = (v and 0xFF).toByte()
}

fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

fun ByteBuffer.orderFor(order: WordOrder): ByteBuffer =
    order(if (order == WordOrder.DCBA) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)