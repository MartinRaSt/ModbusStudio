// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/transport/ModbusTransport.kt
package cz.radvansky.modbusstudio.transport

import cz.radvansky.modbusstudio.model.DeviceProfile

interface ModbusTransport {
    val isSimulated: Boolean

    /** Modbus TCP: frames travel without CRC. */
    val isNetwork: Boolean get() = false

    /** The bytes as they travel, for the log. Ask for a request before [transceive], for its answer after it. */
    fun onWire(frame: ByteArray, isRequest: Boolean): ByteArray = frame

    /** Returns whatever arrived, empty after a timeout. Throws ModbusException when the connection is lost. */
    suspend fun transceive(tx: ByteArray, device: DeviceProfile, exact: Boolean): ByteArray

    fun close()
}
