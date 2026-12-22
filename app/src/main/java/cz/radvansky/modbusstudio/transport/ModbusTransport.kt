// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/transport/ModbusTransport.kt
package cz.radvansky.modbusstudio.transport

import cz.radvansky.modbusstudio.model.DeviceProfile

interface ModbusTransport {
    val isSimulated: Boolean

    /** Returns whatever arrived, empty after a timeout. Throws ModbusException when the connection is lost. */
    suspend fun transceive(tx: ByteArray, device: DeviceProfile, exact: Boolean): ByteArray

    fun close()
}
