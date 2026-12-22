// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/StudioViewModel.kt
package cz.radvansky.modbusstudio.ui

import android.app.Activity
import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.macro.MacroRunner
import cz.radvansky.modbusstudio.macro.NoValueException
import cz.radvansky.modbusstudio.macro.ScriptException
import cz.radvansky.modbusstudio.macro.ValueRun
import cz.radvansky.modbusstudio.macro.parseScript
import cz.radvansky.modbusstudio.macro.seriesNames
import cz.radvansky.modbusstudio.mail.MailExporter
import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.model.MacroDefinition
import cz.radvansky.modbusstudio.model.SmtpConfig
import cz.radvansky.modbusstudio.model.ValueType
import cz.radvansky.modbusstudio.protocol.InputException
import cz.radvansky.modbusstudio.protocol.ModbusCodec
import cz.radvansky.modbusstudio.protocol.ModbusError
import cz.radvansky.modbusstudio.protocol.ModbusException
import cz.radvansky.modbusstudio.protocol.ValueConverter
import cz.radvansky.modbusstudio.protocol.bits
import cz.radvansky.modbusstudio.protocol.toHex
import cz.radvansky.modbusstudio.session.CommEvent
import cz.radvansky.modbusstudio.session.ModbusSession
import cz.radvansky.modbusstudio.storage.AppSettings
import cz.radvansky.modbusstudio.storage.SettingsStore
import cz.radvansky.modbusstudio.storage.StudioRepository
import cz.radvansky.modbusstudio.transport.NoConverterException
import cz.radvansky.modbusstudio.transport.PermissionDeniedException
import cz.radvansky.modbusstudio.transport.SimulatedTransport
import cz.radvansky.modbusstudio.transport.UsbConnector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class Connection { DISCONNECTED, CONNECTING, CONNECTED, SIMULATED }

/** A message for the user, translated when it is shown. */
class UiText(@param:StringRes val id: Int, vararg val args: Any, val isError: Boolean = false)

class CommLine(val id: Long, val time: Date, val event: CommEvent)

/** How to show the data of a read; [usedBytes] of the answer are used. */
class ReadFormat(val type: ValueType, val usedBytes: Int, val bitCount: Int?)

class StudioViewModel(app: Application) : AndroidViewModel(app) {
    val repo = StudioRepository(app)
    private val settingsStore = SettingsStore(app)
    private val usb = UsbConnector(app)
    private val session = ModbusSession(::record)
    private var job: Job? = null
    private var closing: Job? = null
    private var lineId = 0L

    var devices by mutableStateOf(repo.loadDevices())
        private set
    var selectedDeviceId by mutableStateOf(devices.firstOrNull()?.id ?: "")
        private set
    var macros by mutableStateOf(repo.loadMacros())
        private set
    var smtp by mutableStateOf(repo.loadSmtp())
        private set
    var settings by mutableStateOf(settingsStore.load())
        private set
    var connection by mutableStateOf(Connection.DISCONNECTED)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<UiText?>(null)
    var lastResult by mutableStateOf<String?>(null)
        private set
    var run by mutableStateOf<ValueRun?>(null)
        private set
    var valuesFile by mutableStateOf<File?>(null)
        private set

    /** Newest first. */
    val lines = mutableStateListOf<CommLine>()

    val selectedDevice: DeviceProfile? get() = devices.find { it.id == selectedDeviceId }
    val isConnected get() = connection == Connection.CONNECTED || connection == Connection.SIMULATED

    fun connect(simulated: Boolean) {
        val device = selectedDevice ?: return showError(R.string.error_no_device)
        if (connection != Connection.DISCONNECTED) return
        connection = Connection.CONNECTING
        message = null
        viewModelScope.launch {
            try {
                closing?.join()
                val lost = AtomicBoolean()
                session.transport = if (simulated) SimulatedTransport() else usb.open(device) { lost.set(true); onLinkLost() }
                connection = if (simulated) Connection.SIMULATED else Connection.CONNECTED
                // The cable may be pulled out before this line runs
                if (lost.get()) onLinkLost()
            } catch (e: Exception) {
                connection = Connection.DISCONNECTED
                if (e is CancellationException) throw e
                message = when (e) {
                    is NoConverterException -> UiText(R.string.error_no_converter, isError = true)
                    is IllegalArgumentException -> UiText(R.string.modbus_unsupported, isError = true)
                    is PermissionDeniedException -> UiText(R.string.error_usb_permission, isError = true)
                    else -> UiText(R.string.error_connect, e.message ?: e.javaClass.simpleName, isError = true)
                }
            }
        }
    }

    fun disconnect() {
        stop()
        val old = session.transport
        session.transport = null
        connection = Connection.DISCONNECTED
        // Closing waits for a running USB transfer, which would freeze the screen
        if (old != null) closing = viewModelScope.launch(Dispatchers.IO + NonCancellable) { old.close() }
    }

    /** Called from the USB reader thread. */
    private fun onLinkLost() {
        viewModelScope.launch {
            disconnect()
            showError(R.string.error_link_lost)
        }
    }

    fun stop() {
        job?.cancel()
    }

    fun send(frame: ByteArray, exact: Boolean, format: ReadFormat?) = runJob { device ->
        lastResult = null
        val rx = session.exchange(frame, device, exact)
        lastResult = when {
            exact || rx.isEmpty() -> rx.toHex()
            format != null -> formatPayload(ModbusCodec.extractPayload(rx), format, device)
            else -> null
        }
        if (lastResult.isNullOrEmpty()) message = UiText(R.string.message_done)
    }

    private fun formatPayload(payload: ByteArray, format: ReadFormat, device: DeviceProfile): String =
        if (format.bitCount != null) bits(payload).take(format.bitCount).joinToString("  ")
        else ValueConverter.decodeAll(payload.copyOf(format.usedBytes), format.type, device.wordOrder).joinToString("   ")

    /** Results are in [run], written also to [valuesFile] when the script reads numbers. */
    fun runMacro(macro: MacroDefinition) {
        val commands = try {
            parseScript(macro.script)
        } catch (e: ScriptException) {
            message = UiText(R.string.script_error, e.line, getApplication<Application>().getString(inputErrorText(e.error)), isError = true)
            return
        }
        runJob { device ->
            var state = ValueRun(macro.id, macro.name, connection == Connection.SIMULATED, seriesNames(commands), macro.repeat)
            run = state
            valuesFile = null
            withContext(Dispatchers.Default) {
                val file = if (state.series.isEmpty()) null else withContext(Dispatchers.IO) { repo.startValues(state) }
                withContext(Dispatchers.Main) { valuesFile = file }
                MacroRunner(session).run(commands, device, macro.repeat, macro.intervalMs) { cycle ->
                    state = state.add(cycle)
                    if (file != null) withContext(Dispatchers.IO) { repo.appendValues(file, state.samples.last()) }
                    withContext(Dispatchers.Main) { run = state }
                }
            }
        }
    }

    /** Text for an error of a single command. */
    fun commandErrorText(e: Exception): String = when (e) {
        is ModbusException -> errorText(e)
        is InputException -> getApplication<Application>().getString(inputErrorText(e.error))
        is NoValueException -> getApplication<Application>().getString(R.string.error_no_value)
        else -> e.message ?: e.javaClass.simpleName
    }

    private fun runJob(block: suspend (DeviceProfile) -> Unit) {
        val device = selectedDevice ?: return showError(R.string.error_no_device)
        if (!isConnected) return showError(R.string.error_not_connected)
        if (busy) return
        busy = true
        message = null
        job = viewModelScope.launch {
            try {
                block(device)
            } catch (e: CancellationException) {
                message = UiText(R.string.message_stopped)
                throw e
            } catch (e: ModbusException) {
                message = UiText(R.string.plain_text, errorText(e), isError = true)
            } catch (e: Exception) {
                message = UiText(R.string.error_general, e.message ?: e.javaClass.simpleName, isError = true)
            } finally {
                busy = false
            }
        }
    }

    fun errorText(e: ModbusException): String = getApplication<Application>().let { app ->
        when (e.error) {
            ModbusError.NO_RESPONSE -> app.getString(R.string.modbus_no_response)
            ModbusError.INCOMPLETE -> app.getString(R.string.modbus_incomplete)
            ModbusError.BAD_CRC -> app.getString(R.string.modbus_bad_crc)
            ModbusError.WRONG_SLAVE -> app.getString(R.string.modbus_wrong_slave)
            ModbusError.WRONG_FUNCTION -> app.getString(R.string.modbus_wrong_function)
            ModbusError.WRONG_DATA -> app.getString(R.string.modbus_wrong_data)
            ModbusError.UNSUPPORTED_SETTINGS -> app.getString(R.string.modbus_unsupported)
            ModbusError.DISCONNECTED -> app.getString(R.string.error_not_connected)
            ModbusError.EXCEPTION -> app.getString(R.string.modbus_exception, e.code, app.getString(exceptionName(e.code)))
        }
    }

    private fun showError(@StringRes id: Int) { message = UiText(id, isError = true) }

    private suspend fun record(event: CommEvent) = withContext(Dispatchers.Main) {
        lines.add(0, CommLine(lineId++, Date(), event))
        if (lines.size > MAX_LINES) lines.removeAt(lines.lastIndex)
        if (!settings.recordToFile) return@withContext
        try {
            withContext(Dispatchers.IO) { repo.appendLog(event) }
        } catch (e: java.io.IOException) {
            // A full disk must not stop the communication, but the user has to know the log is off
            updateSettings(settings.copy(recordToFile = false))
            showError(R.string.error_log_write)
        }
    }

    /** Loads devices and macros again after they were restored from a backup. */
    fun reloadData() {
        devices = repo.loadDevices()
        macros = repo.loadMacros()
        if (selectedDevice == null) selectedDeviceId = devices.firstOrNull()?.id ?: ""
    }

    private fun persist(save: () -> Unit) {
        try {
            save()
        } catch (e: java.io.IOException) {
            message = UiText(R.string.error_save, isError = true)
        }
    }

    fun clearLines() = lines.clear()

    fun selectDevice(id: String) { if (!busy) selectedDeviceId = id }

    /** Adds the device or replaces the one with the same id. */
    fun saveDevice(device: DeviceProfile) {
        devices = if (devices.any { it.id == device.id }) devices.map { if (it.id == device.id) device else it } else devices + device
        selectDevice(device.id)
        persist { repo.saveDevices(devices) }
    }

    /** Also deletes the macros that belong to the device. */
    fun deleteDevice(id: String) {
        devices = devices.filter { it.id != id }
        macros = macros.filter { it.deviceId != id }
        if (selectedDeviceId == id) selectedDeviceId = devices.firstOrNull()?.id ?: ""
        persist { repo.saveDevices(devices) }
        persist { repo.saveMacros(macros) }
    }

    fun saveMacro(id: String?, name: String, deviceScoped: Boolean, script: String, repeat: Int, intervalMs: Long) {
        val item = MacroDefinition(id ?: UUID.randomUUID().toString(), name, if (deviceScoped) selectedDeviceId.ifBlank { null } else null, script, repeat, intervalMs)
        macros = if (id == null) macros + item else macros.map { if (it.id == id) item else it }
        persist { repo.saveMacros(macros) }
    }

    fun deleteMacro(id: String) {
        macros = macros.filter { it.id != id }
        persist { repo.saveMacros(macros) }
    }

    fun updateSmtp(cfg: SmtpConfig) {
        smtp = cfg
        persist { repo.saveSmtp(cfg) }
    }

    fun updateSettings(s: AppSettings) {
        settings = s
        settingsStore.save(s)
    }

    fun sendFile(activity: Activity, file: File, useSmtp: Boolean, subject: String) {
        if (!useSmtp) return MailExporter.shareWithClient(activity, file, subject, file.name, smtp.toAddress)
        message = UiText(R.string.message_sending)
        viewModelScope.launch {
            message = MailExporter.sendViaSmtp(smtp, file, subject, file.name).fold(
                { UiText(R.string.message_sent) },
                { UiText(R.string.error_mail, it.message ?: it.javaClass.simpleName, isError = true) }
            )
        }
    }

    override fun onCleared() {
        session.transport?.close()
    }

    private companion object {
        const val MAX_LINES = 2000
    }
}

@StringRes
fun exceptionName(code: Int): Int = when (code) {
    1 -> R.string.exception_1
    2 -> R.string.exception_2
    3 -> R.string.exception_3
    4 -> R.string.exception_4
    5 -> R.string.exception_5
    6 -> R.string.exception_6
    else -> R.string.exception_other
}
