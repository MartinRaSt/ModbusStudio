// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/transport/UsbConnector.kt
package cz.radvansky.modbusstudio.transport

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialProber
import cz.radvansky.modbusstudio.model.DeviceProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Nothing is plugged in. */
class NoConverterException : Exception()

/** The user refused the access. */
class PermissionDeniedException : Exception()

class UsbConnector(private val context: Context) {
    private val manager = context.getSystemService(UsbManager::class.java)

    fun drivers(): List<UsbSerialDriver> = UsbSerialProber.getDefaultProber().findAllDrivers(manager)

    /** Opens the first converter found. */
    suspend fun open(device: DeviceProfile, onLost: () -> Unit): UsbTransport {
        val driver = drivers().firstOrNull() ?: throw NoConverterException()
        if (!manager.hasPermission(driver.device)) requestPermission(driver.device)
        var transport: UsbTransport? = null
        try {
            return withContext(Dispatchers.IO) {
                UsbTransport.open(manager, driver, device, onLost).also { transport = it }
            }
        } catch (e: Throwable) {
            // A cancellation during the opening throws the finished result away
            transport?.close()
            throw e
        }
    }

    private suspend fun requestPermission(device: UsbDevice) {
        val answered = CompletableDeferred<Unit>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { answered.complete(Unit) }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION_PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            // Immutable is enough on every version: the result is read from hasPermission(), not from the extras
            val intent = Intent(ACTION_PERMISSION).setPackage(context.packageName)
            manager.requestPermission(device, PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE))
            answered.await()
        } finally {
            context.unregisterReceiver(receiver)
        }
        if (device !in manager.deviceList.values) throw NoConverterException()
        if (!manager.hasPermission(device)) throw PermissionDeniedException()
    }

    private companion object {
        const val ACTION_PERMISSION = "cz.radvansky.modbusstudio.USB_PERMISSION"
    }
}
