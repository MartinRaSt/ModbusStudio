// File: ModbusStudio/app/src/test/java/cz/radvansky/modbusstudio/transport/UsbTransportTest.kt
package cz.radvansky.modbusstudio.transport

import android.hardware.usb.UsbEndpoint
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.util.SerialInputOutputManager
import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.protocol.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.lang.reflect.Proxy
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** The real transport and the reader thread of the library over a fake port. */
class UsbTransportTest {
    private val device = DeviceProfile("d", 1, "Test", baudRate = 115200, timeoutMs = 200)
    private val received = LinkedBlockingQueue<ByteArray>()
    private val lost = AtomicInteger()
    private var onWrite: (ByteArray) -> Unit = {}
    private val unplugged = ByteArray(0)

    private val endpoint = Class.forName("sun.misc.Unsafe").let { c ->
        val unsafe = c.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        c.getMethod("allocateInstance", Class::class.java).invoke(unsafe, UsbEndpoint::class.java)
    }

    private val port = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(UsbSerialPort::class.java)) { _, method, args ->
        when (method.name) {
            "read" -> {
                val data = received.take()
                if (data === unplugged) throw IOException("gone")
                data.copyInto(args[0] as ByteArray)
                data.size
            }
            "write" -> { onWrite(args[0] as ByteArray); null }
            "close" -> { received.put(unplugged); null }
            "getReadEndpoint" -> endpoint
            "isOpen" -> true
            else -> null
        }
    } as UsbSerialPort

    private val transport = UsbTransport(port, { true }) { lost.incrementAndGet() }.apply {
        // The endpoint of the Android stub has size 0, from which the library takes the size of its buffer
        val reader = javaClass.getDeclaredField("reader").apply { isAccessible = true }.get(this) as SerialInputOutputManager
        reader.readBufferSize = 64
        start()
    }

    @After
    fun close() = transport.close()

    /** Answers with the register address as the value. */
    private fun answer(tx: ByteArray) = ModbusCodec.withCrc(byteArrayOf(tx[0], 3, 2, tx[2], tx[3]))
    private fun read(address: Int) = ModbusCodec.buildFc03Holding(1, address, 1)

    @Test
    fun splitAnswerIsJoined() = runBlocking {
        onWrite = { tx -> answer(tx).let { received.put(it.copyOf(3)); received.put(it.copyOfRange(3, it.size)) } }
        assertEquals(answer(read(5)).toHex(), transport.transceive(read(5), device, false).toHex())
    }

    @Test
    fun lateAnswerIsNotTakenAtTheUniversalAddress() = runBlocking {
        onWrite = { tx -> thread { Thread.sleep(260); received.put(answer(tx)) } }
        assertEquals("", transport.transceive(read(100), device, false).toHex())
        val any = ModbusCodec.buildFc03Holding(ANY_ADDRESS, 200, 1)
        val rx = transport.transceive(any, device, false)
        assertEquals(true, rx.isEmpty() || rx.contentEquals(answer(any)))
    }

    @Test
    fun lateAnswerIsNotTakenForAnotherAddress() = runBlocking {
        onWrite = { tx -> thread { Thread.sleep(260); received.put(answer(tx)) } }
        for (address in listOf(100, 200, 300)) {
            val rx = transport.transceive(read(address), device, false)
            if (rx.isNotEmpty()) assertEquals(answer(read(address)).toHex(), rx.toHex())
        }
    }

    @Test
    fun answerToACancelledRequestIsDropped() = runBlocking {
        onWrite = { tx -> thread { Thread.sleep(if (tx[3].toInt() == 1) 150 else 10); received.put(answer(tx)) } }
        val stopped = launch { transport.transceive(read(1), device, false) }
        delay(50)
        stopped.cancel()
        assertEquals(answer(read(2)).toHex(), transport.transceive(read(2), device, false).toHex())
    }

    @Test
    fun endlessNoiseDoesNotHang() = runBlocking {
        onWrite = { thread(isDaemon = true) { repeat(300) { received.put(ByteArray(8) { 0x55 }); Thread.sleep(5) } } }
        val rx = withTimeout(4000) { transport.transceive(read(1), device, false) }
        assertThrows(ModbusException::class.java) { checkResponse(read(1), rx) }
        Unit
    }

    @Test
    fun unpluggingIsReportedOnceAndClosingNever() = runBlocking {
        onWrite = { received.put(unplugged) }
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
}
