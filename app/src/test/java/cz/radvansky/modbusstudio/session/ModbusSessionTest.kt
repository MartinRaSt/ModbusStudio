// File: ModbusStudio/app/src/test/java/cz/radvansky/modbusstudio/session/ModbusSessionTest.kt
package cz.radvansky.modbusstudio.session

import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.protocol.*
import cz.radvansky.modbusstudio.transport.ModbusTransport
import cz.radvansky.modbusstudio.transport.SimulatedTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModbusSessionTest {
    private val device = DeviceProfile("d", 1, "Test", retries = 2)
    private val events = mutableListOf<CommEvent>()
    private val session = ModbusSession { events += it }
    private val read = ModbusCodec.buildFc03Holding(1, 0, 1)
    private val answer = ModbusCodec.withCrc(byteArrayOf(1, 3, 2, 0, 7))

    private class Scripted(vararg answers: ByteArray) : ModbusTransport {
        private val queue = ArrayDeque(answers.toList())
        override val isSimulated = false
        override suspend fun transceive(tx: ByteArray, device: DeviceProfile, exact: Boolean) = queue.removeFirst()
        override fun close() = Unit
    }

    private fun failure(tx: ByteArray) =
        assertThrows(ModbusException::class.java) { runBlocking { session.exchange(tx, device) } }.error

    @Test
    fun readIsRepeatedAndEverythingIsRecorded() = runBlocking {
        session.transport = Scripted(ByteArray(0), answer)
        assertEquals(answer.toHex(), session.exchange(read, device).toHex())
        assertEquals(listOf(Direction.TX, Direction.ERR, Direction.TX, Direction.RX), events.map { it.direction })
        assertEquals(listOf(7), events.last().info!!.values)
    }

    @Test
    fun writeIsNeverRepeated() {
        session.transport = Scripted(ByteArray(0), ByteArray(0))
        assertEquals(ModbusError.NO_RESPONSE, failure(ModbusCodec.buildFc06WriteReg(1, 0, 5)))
        assertEquals(1, events.count { it.direction == Direction.TX })
    }

    @Test
    fun wrongAnswersAreRefused() {
        fun error(rx: ByteArray): ModbusError = assertThrows(ModbusException::class.java) { checkResponse(read, rx) }.error
        assertEquals(ModbusError.INCOMPLETE, error(answer.copyOf(6)))
        assertEquals(ModbusError.BAD_CRC, error(answer.copyOf().also { it[4] = 9 }))
        assertEquals(ModbusError.WRONG_SLAVE, error(ModbusCodec.withCrc(byteArrayOf(2, 3, 2, 0, 7))))
        assertEquals(ModbusError.WRONG_FUNCTION, error(ModbusCodec.withCrc(byteArrayOf(1, 4, 2, 0, 7))))
        assertEquals(ModbusError.WRONG_DATA, error(ModbusCodec.withCrc(byteArrayOf(1, 3, 4, 0, 7, 0, 7))))
        assertEquals(ModbusError.EXCEPTION, error(ModbusCodec.withCrc(byteArrayOf(1, 0x83.toByte(), 2))))
    }

    @Test
    fun echoIsRemovedEvenForWritesThatAnswerWithTheSameBytes() {
        val write = ModbusCodec.buildFc06WriteReg(1, 0, 5)
        val a = FrameAssembler(write, ignoreEcho = true, exact = false)
        a.add(write)
        assertFalse(a.isComplete)
        a.add(write)
        assertTrue(a.isComplete)
        assertEquals(write.toHex(), a.result().toHex())
        val r = FrameAssembler(read, ignoreEcho = true, exact = false)
        r.add(read + answer.copyOf(3))
        assertFalse(r.isComplete)
        r.add(answer.copyOfRange(3, answer.size))
        assertEquals(answer.toHex(), r.result().toHex())
    }

    @Test
    fun shortFrameWithValidCrcIsIncompleteAndDoesNotCrash() {
        session.transport = Scripted(*Array(3) { ModbusCodec.withCrc(byteArrayOf(1, 3)) })
        assertEquals(ModbusError.INCOMPLETE, failure(read))
    }

    @Test
    fun universalAddressIsAnsweredWithTheOwnOne() = runBlocking {
        session.transport = SimulatedTransport()
        val own = device.copy(slaveId = 5)
        assertEquals(5, session.exchange(ModbusCodec.buildFc06WriteReg(ANY_ADDRESS, 3, 42), own)[0].toInt())
        assertEquals(5, session.exchange(ModbusCodec.buildFc03Holding(ANY_ADDRESS, 3, 1), own)[0].toInt())
        assertEquals(listOf(42), events.last().info!!.values)
    }

    @Test
    fun broadcastIsCarriedOutWithoutAnAnswer() = runBlocking {
        session.transport = SimulatedTransport()
        assertEquals(0, session.exchange(ModbusCodec.buildFc06WriteReg(BROADCAST, 3, 42), device).size)
        assertEquals(listOf(Direction.TX), events.map { it.direction })
        session.exchange(ModbusCodec.buildFc03Holding(1, 3, 1), device)
        assertEquals(listOf(42), events.last().info!!.values)
    }

    @Test
    fun missingConnectionIsReported() {
        assertEquals(ModbusError.DISCONNECTED, failure(read))
    }

    @Test
    fun simulatedDeviceAnswersEveryFunction() = runBlocking {
        session.transport = SimulatedTransport()
        session.exchange(ModbusCodec.buildFc10WriteRegs(1, 5, listOf(11, 12)), device)
        session.exchange(ModbusCodec.buildFc03Holding(1, 5, 2), device)
        assertEquals(listOf(11, 12), events.last().info!!.values)
        session.exchange(ModbusCodec.buildFc0FWriteCoils(1, 0, listOf(true, false, true)), device)
        session.exchange(ModbusCodec.buildFc01Coils(1, 0, 3), device)
        assertEquals(listOf(1, 0, 1), events.last().info!!.values.take(3))
        session.exchange(ModbusCodec.buildFc05WriteCoil(1, 1, true), device)
        session.exchange(ModbusCodec.buildFc02Discrete(1, 0, 3), device)
        assertEquals(listOf(1, 1, 1), events.last().info!!.values.take(3))
        session.exchange(ModbusCodec.buildFc04Input(1, 100, 125), device)
        assertEquals(125, events.last().info!!.values.size)
        assertTrue(events.all { it.simulated })
    }
}
