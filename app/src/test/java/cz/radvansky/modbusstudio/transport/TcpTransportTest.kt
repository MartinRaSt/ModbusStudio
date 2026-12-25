// File: ModbusStudio/app/src/test/java/cz/radvansky/modbusstudio/transport/TcpTransportTest.kt
package cz.radvansky.modbusstudio.transport

import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.protocol.*
import cz.radvansky.modbusstudio.session.CommEvent
import cz.radvansky.modbusstudio.session.ModbusSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** The real transport against a server on this computer. */
class TcpTransportTest {
    private val device = DeviceProfile("d", 205, "Test", timeoutMs = 200, retries = 0)
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val requests = LinkedBlockingQueue<ByteArray>()
    private val lost = AtomicInteger()
    private var onRequest: (Socket, ByteArray) -> Unit = { _, _ -> }

    init {
        thread(isDaemon = true) {
            runCatching {
                val client = server.accept()
                val input = DataInputStream(client.getInputStream())
                while (true) {
                    val head = ByteArray(6).also { input.readFully(it) }
                    val request = head + ByteArray(head[5].toInt() and 0xFF).also { input.readFully(it) }
                    requests.put(request)
                    onRequest(client, request)
                }
            }
        }
    }

    private val transport = runBlocking { TcpTransport.open("127.0.0.1", server.localPort) { lost.incrementAndGet() } }

    @After
    fun close() { transport.close(); server.close() }

    private fun read(address: Int) = ModbusCodec.buildFc03Holding(205, address, 1)

    /** The register address is the value. */
    private fun answer(tx: ByteArray) = byteArrayOf(tx[0], tx[1], 0, 0, 0, 5, tx[6], 3, 2, tx[8], tx[9])

    @Test
    fun writeIsSentWithHeaderAndLoggedAsSent() = runBlocking {
        onRequest = { s, tx -> s.getOutputStream().write(tx) }
        val events = mutableListOf<CommEvent>()
        val session = ModbusSession { events += it }.apply { this.transport = this@TcpTransportTest.transport }
        session.exchange(ModbusCodec.buildFc06WriteReg(205, 0, 5), device)
        val sent = "00 01 00 00 00 06 CD 06 00 00 00 05"
        assertEquals(sent, requests.take().toHex())
        assertEquals(listOf(sent, sent), events.map { it.bytes.toHex() })
        assertEquals(listOf(5), events.last().info!!.values)
    }

    @Test
    fun splitAnswerIsJoined() = runBlocking {
        onRequest = { s, tx -> answer(tx).let { s.getOutputStream().write(it, 0, 4); Thread.sleep(30); s.getOutputStream().write(it, 4, it.size - 4) } }
        checkResponse(read(7), transport.transceive(read(7), device, false))
    }

    @Test
    fun lateAnswerIsNotTakenForAnotherAddress() = runBlocking {
        onRequest = { s, tx -> Thread.sleep(if (tx[9].toInt() == 1) 260 else 0); s.getOutputStream().write(answer(tx)) }
        assertEquals(0, transport.transceive(read(1), device, false).size)
        assertEquals("CD 03 02 00 02", ModbusCodec.withoutCrc(transport.transceive(read(2), device, false)).toHex())
    }

    @Test
    fun closedByTheOtherSideIsReportedOnce() = runBlocking {
        onRequest = { s, _ -> s.close() }
        val error = assertThrows(ModbusException::class.java) { runBlocking { transport.transceive(read(1), device, false) } }.error
        assertEquals(ModbusError.DISCONNECTED, error)
        transport.close()
        delay(100)
        assertEquals(1, lost.get())
    }

    @Test
    fun deliberateCloseIsNotALoss() = runBlocking {
        transport.close()
        delay(100)
        assertEquals(0, lost.get())
    }

    @Test
    fun gatewayAnswerDoesNotMeanTheDeviceIsThere() {
        assertEquals(listOf(true, false, false), listOf(2, 10, 11).map { ModbusException(ModbusError.EXCEPTION, it).isFromDevice })
        assertEquals(false, ModbusException(ModbusError.NO_RESPONSE).isFromDevice)
    }
}
