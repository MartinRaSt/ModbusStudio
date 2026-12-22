// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/transport/SerialTiming.kt
package cz.radvansky.modbusstudio.transport

private const val BITS_PER_CHAR = 11
// Covers the 16 ms latency timer of FTDI converters and scheduling delays of USB and Android
private const val USB_DELAY_MS = 60L
// A converter may hand over data only in full USB packets while bytes keep coming
private const val USB_PACKET_CHARS = 64
private const val USB_WRITE_MS = 1000L

private fun halfCharsToMs(halfChars: Long, baudRate: Int): Long {
    require(baudRate > 0) { "Invalid baud rate: $baudRate" }
    val divisor = 2L * baudRate
    return (halfChars * BITS_PER_CHAR * 1000 + divisor - 1) / divisor
}

/** Time the bytes spend on the line. */
fun lineTimeMs(bytes: Int, baudRate: Int): Long = halfCharsToMs(2L * bytes, baudRate)

/** Pause between frames: 3.5 characters, fixed at 1.75 ms above 19200 baud, rounded up to whole ms. */
fun frameGapMs(baudRate: Int): Long = maxOf(2L, halfCharsToMs(7, baudRate))

/** Pause between two received blocks that means the end of the answer. */
fun silenceMs(baudRate: Int): Long = USB_DELAY_MS + lineTimeMs(USB_PACKET_CHARS, baudRate)

/** A long request does not fit into the converter, so the write lasts until most of it has left the line. */
fun writeTimeoutMs(bytes: Int, baudRate: Int): Int = (USB_WRITE_MS + lineTimeMs(bytes, baudRate)).toInt()
