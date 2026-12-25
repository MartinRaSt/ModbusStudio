// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/transport/TcpTransport.kt
package cz.radvansky.modbusstudio.transport

import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.protocol.ModbusCodec
import cz.radvansky.modbusstudio.protocol.ModbusError
import cz.radvansky.modbusstudio.protocol.ModbusException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Modbus TCP. The rest of the app works with RTU frames, so the CRC is replaced by the network header here and back.
 * Every request has its own number, so a late answer is never taken for the answer to another request.
 */
class TcpTransport private constructor(private val socket: Socket, private val onLost: () -> Unit) : ModbusTransport {
    override val isSimulated = false
    override val isNetwork = true
    private val incoming = Channel<Pair<Int, ByteArray>>(64, BufferOverflow.DROP_OLDEST)
    private val ended = AtomicBoolean(false)
    private var number = 0

    private fun next() = (number + 1) and 0xFFFF

    override fun onWire(frame: ByteArray, isRequest: Boolean): ByteArray =
        if (frame.isEmpty()) frame else wrap(if (isRequest) next() else number, frame)

    override suspend fun transceive(tx: ByteArray, device: DeviceProfile, exact: Boolean): ByteArray = withContext(Dispatchers.IO) {
        if (ended.get()) throw ModbusException(ModbusError.DISCONNECTED)
        number = next()
        try {
            socket.getOutputStream().write(wrap(number, tx))
        } catch (e: IOException) {
            lost()
            throw ModbusException(ModbusError.DISCONNECTED)
        }
        withTimeoutOrNull(device.timeoutMs.toLong()) {
            var answer = incoming.receive()
            while (answer.first != number) answer = incoming.receive()
            answer.second
        } ?: ByteArray(0)
    }

    private fun readAll() {
        try {
            val input = DataInputStream(socket.getInputStream())
            while (true) {
                val answerNumber = input.readUnsignedShort()
                val protocol = input.readUnsignedShort()
                val length = input.readUnsignedShort()
                // Without a valid header the start of the next answer cannot be found
                if (protocol != 0 || length !in 2..MAX_LENGTH) throw IOException("Not a Modbus TCP answer")
                val body = ByteArray(length).also { input.readFully(it) }
                incoming.trySend(answerNumber to ModbusCodec.withCrc(body))
            }
        } catch (e: IOException) {
            lost()
        }
    }

    private fun lost() {
        if (!ended.compareAndSet(false, true)) return
        end()
        onLost()
    }

    private fun end() {
        incoming.close(ModbusException(ModbusError.DISCONNECTED))
        runCatching { socket.close() }
    }

    override fun close() {
        ended.set(true)
        end()
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 5000
        // Unit address and at most 253 bytes of the command
        private const val MAX_LENGTH = 254

        private fun wrap(number: Int, frame: ByteArray): ByteArray {
            val body = ModbusCodec.withoutCrc(frame)
            return byteArrayOf((number ushr 8).toByte(), number.toByte(), 0, 0, (body.size ushr 8).toByte(), body.size.toByte()) + body
        }

        suspend fun open(host: String, port: Int, onLost: () -> Unit): TcpTransport {
            val socket = Socket()
            try {
                withContext(Dispatchers.IO) {
                    socket.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
                    socket.tcpNoDelay = true
                }
            } catch (e: Throwable) {
                // Also a cancellation during the opening
                socket.close()
                throw e
            }
            return TcpTransport(socket, onLost).also { thread(isDaemon = true, name = "TcpTransport") { it.readAll() } }
        }
    }
}
