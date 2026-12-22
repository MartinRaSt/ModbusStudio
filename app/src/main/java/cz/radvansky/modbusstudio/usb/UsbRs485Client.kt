// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/usb/UsbRs485Client.kt
package cz.radvansky.modbusstudio.usb

import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import cz.radvansky.modbusstudio.model.DeviceProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

object BaudRates {
    const val MIN_BAUD = 300
    const val MAX_BAUD = 1_000_000

    fun parseOrThrow(raw: String): Int {
        val baud = raw.replace("_", "").replace(" ", "").trim().toIntOrNull()
            ?: error("Invalid baud rate: '$raw'")
        require(baud in MIN_BAUD..MAX_BAUD) { "Baud rate must be $MIN_BAUD..$MAX_BAUD" }
        return baud
    }
}

class UsbRs485Client(private val usbManager: UsbManager) {
    private var port: UsbSerialPort? = null
    private var activeBaud: Int = 9600

    fun drivers(): List<UsbSerialDriver> =
        UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)

    fun connect(driver: UsbSerialDriver, profile: DeviceProfile): Result<Int> = runCatching {
        val baud = BaudRates.parseOrThrow(profile.baudRate.toString())
        val conn = usbManager.openDevice(driver.device) ?: error("Cannot open USB device")
        val p = driver.ports.firstOrNull() ?: error("No serial port on device")

        val parity = when (profile.parity) {
            1 -> UsbSerialPort.PARITY_ODD
            2 -> UsbSerialPort.PARITY_EVEN
            else -> UsbSerialPort.PARITY_NONE
        }
        val stopBits = if (profile.stopBits == 2) UsbSerialPort.STOPBITS_2 else UsbSerialPort.STOPBITS_1

        p.open(conn)
        p.setParameters(baud, 8, stopBits, parity)

        port = p
        activeBaud = baud
        baud
    }

    fun disconnect() {
        runCatching { port?.close() }
        port = null
    }

    fun isConnected(): Boolean = port != null

    suspend fun transceive(tx: ByteArray, timeoutMs: Int = 600): ByteArray =
        withContext(Dispatchers.IO) {
            val p = port ?: error("USB RS485 not connected")
            val drain = ByteArray(1024)
            while (p.read(drain, 5) > 0) { /* flush */ }

            p.write(tx, 250)
            val silenceMs = when {
                activeBaud >= 500_000 -> 4L
                activeBaud >= 115_200 -> 10L
                else -> 35L
            }

            val out = ByteArrayOutputStream()
            val buf = ByteArray(1024)
            val deadline = System.currentTimeMillis() + timeoutMs
            var lastRx = 0L

            while (System.currentTimeMillis() < deadline) {
                val n = p.read(buf, 10)
                if (n > 0) {
                    out.write(buf, 0, n)
                    lastRx = System.currentTimeMillis()
                } else if (lastRx > 0L && (System.currentTimeMillis() - lastRx) >= silenceMs) {
                    break
                }
            }
            out.toByteArray()
        }
}