// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/transport/UsbTransport.kt
package cz.radvansky.modbusstudio.transport

import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.util.Log
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.util.SerialInputOutputManager
import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.protocol.FrameAssembler
import cz.radvansky.modbusstudio.protocol.ModbusError
import cz.radvansky.modbusstudio.protocol.ModbusException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A background reader collects all data: short read timeouts of the USB library can lose bytes.
 */
class UsbTransport private constructor(
    private val port: UsbSerialPort,
    private val connection: UsbDeviceConnection,
    private val onLost: () -> Unit
) : ModbusTransport {
    override val isSimulated = false
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private var active: List<Int>? = null

    // The library is not safe against close() during a write or a control transfer
    private val portLock = Any()
    private val ended = AtomicBoolean(false)

    @Volatile private var lastRxNs = System.nanoTime()
    @Volatile private var nextRequestNs = System.nanoTime()

    private val reader = SerialInputOutputManager(port, object : SerialInputOutputManager.Listener {
        override fun onNewData(data: ByteArray) {
            lastRxNs = System.nanoTime()
            incoming.trySend(data)
        }

        // The library calls this after a deliberate close() too
        override fun onRunError(e: Exception) = lost()
    })

    override suspend fun transceive(tx: ByteArray, device: DeviceProfile, exact: Boolean): ByteArray = withContext(Dispatchers.IO) {
        awaitQuietLine(device)
        val deadline = synchronized(portLock) {
            if (ended.get()) throw ModbusException(ModbusError.DISCONNECTED)
            configure(device)
            // Counted from before the write, which may last until the request has left the line
            val start = System.nanoTime()
            try {
                port.write(tx, writeTimeoutMs(tx.size, device.baudRate))
            } catch (e: IOException) {
                lost()
                throw ModbusException(ModbusError.DISCONNECTED)
            }
            // The timeout covers the wait for the first byte, after the request has left the line
            maxOf(System.nanoTime(), start + lineTimeMs(tx.size, device.baudRate) * NS_PER_MS) + device.timeoutMs * NS_PER_MS
        }
        // Stays in force after a cancellation: the late answer must not be taken for the next one
        nextRequestNs = deadline
        val answer = FrameAssembler(tx, device.ignoreEcho, exact)
        while (!answer.isComplete) {
            val waiting = answer.result().isEmpty()
            val wait = if (waiting) msUntil(deadline) else silenceMs(device.baudRate)
            if (wait <= 0) break
            answer.add(withTimeoutOrNull(wait) { incoming.receive() } ?: break)
        }
        nextRequestNs = System.nanoTime() + frameGapMs(device.baudRate) * NS_PER_MS
        answer.result()
    }

    /** Waits for the end of the previous exchange and drops leftovers of an earlier answer. */
    private suspend fun awaitQuietLine(device: DeviceProfile) {
        val gap = frameGapMs(device.baudRate)
        delay(msUntil(nextRequestNs))
        // Limited, because a disturbed line may never be quiet
        withTimeoutOrNull(gap + device.timeoutMs) {
            while (true) {
                val wait = msUntil(lastRxNs + gap * NS_PER_MS)
                if (wait <= 0) break
                delay(wait)
            }
        }
        while (incoming.tryReceive().isSuccess) { /* drop */ }
    }

    private fun configure(d: DeviceProfile) {
        val wanted = listOf(d.baudRate, d.parity, d.stopBits)
        if (wanted == active) return
        val parity = when (d.parity) {
            0 -> UsbSerialPort.PARITY_NONE
            1 -> UsbSerialPort.PARITY_ODD
            2 -> UsbSerialPort.PARITY_EVEN
            else -> throw IllegalArgumentException("Invalid parity: ${d.parity}")
        }
        val stopBits = when (d.stopBits) {
            1 -> UsbSerialPort.STOPBITS_1
            2 -> UsbSerialPort.STOPBITS_2
            else -> throw IllegalArgumentException("Invalid stop bits: ${d.stopBits}")
        }
        active = null
        try {
            port.setParameters(d.baudRate, UsbSerialPort.DATABITS_8, stopBits, parity)
        } catch (e: UnsupportedOperationException) {
            throw unsupported(d, e)
        } catch (e: IOException) {
            // CP21xx and CDC converters refuse a bad value with the same exception as a lost link
            throw if (isAlive()) unsupported(d, e) else ModbusException(ModbusError.DISCONNECTED)
        }
        active = wanted
    }

    private fun unsupported(d: DeviceProfile, cause: Exception) = IllegalArgumentException(
        "The converter does not support ${d.baudRate} baud, parity ${d.parity}, stop bits ${d.stopBits}: ${cause.message}", cause
    )

    /** The standard GET_STATUS request, the library tests the connection the same way. */
    private fun isAlive() = connection.controlTransfer(0x80, 0, 0, 0, ByteArray(2), 2, 200) >= 0

    /** Same line state as a serial port opened on a PC; CDC devices often stay silent without DTR. */
    private fun raiseControlLines() {
        try {
            port.setDTR(true)
            port.setRTS(true)
        } catch (e: UnsupportedOperationException) {
            Log.w(TAG, "No control lines", e)
        } catch (e: IOException) {
            // Optional for CDC devices; a lost link is found by the next request
            Log.w(TAG, "Control lines not set", e)
        }
    }

    private fun lost() {
        if (!ended.compareAndSet(false, true)) return
        incoming.close(ModbusException(ModbusError.DISCONNECTED))
        onLost()
    }

    override fun close() {
        ended.set(true)
        incoming.close(ModbusException(ModbusError.DISCONNECTED))
        reader.stop()
        // Also closes the UsbDeviceConnection and wakes the reader; throws when already closed
        synchronized(portLock) { runCatching { port.close() } }
    }

    companion object {
        private const val TAG = "UsbTransport"
        private const val NS_PER_MS = 1_000_000L

        private fun msUntil(timeNs: Long) = (timeNs - System.nanoTime() + NS_PER_MS - 1) / NS_PER_MS

        /** Blocking. The USB permission must be granted. */
        fun open(manager: UsbManager, driver: UsbSerialDriver, device: DeviceProfile, onLost: () -> Unit): UsbTransport {
            try {
                val connection = manager.openDevice(driver.device) ?: throw IOException("Cannot open USB device")
                val port = driver.ports.first()
                port.open(connection) // closes the connection when it fails
                val transport = UsbTransport(port, connection, onLost)
                try {
                    transport.raiseControlLines()
                    transport.configure(device)
                    transport.reader.start()
                } catch (e: Exception) {
                    transport.close()
                    throw e
                }
                return transport
            } catch (e: IOException) {
                throw if (driver.device in manager.deviceList.values) e else ModbusException(ModbusError.DISCONNECTED)
            }
        }
    }
}
