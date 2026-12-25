// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/StudioViewModel.kt
package cz.radvansky.modbusstudio.ui

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import cz.radvansky.modbusstudio.protocol.ANY_ADDRESS
import cz.radvansky.modbusstudio.protocol.BROADCAST
import cz.radvansky.modbusstudio.protocol.InputException
import cz.radvansky.modbusstudio.protocol.ModbusCodec
import cz.radvansky.modbusstudio.protocol.ModbusError
import cz.radvansky.modbusstudio.protocol.ModbusException
import cz.radvansky.modbusstudio.protocol.ValueConverter
import cz.radvansky.modbusstudio.protocol.bits
import cz.radvansky.modbusstudio.protocol.isFromDevice
import cz.radvansky.modbusstudio.protocol.toHex
import cz.radvansky.modbusstudio.session.CommEvent
import cz.radvansky.modbusstudio.session.ModbusSession
import cz.radvansky.modbusstudio.storage.AppSettings
import cz.radvansky.modbusstudio.storage.Backup
import cz.radvansky.modbusstudio.storage.LogInfo
import cz.radvansky.modbusstudio.storage.SettingsStore
import cz.radvansky.modbusstudio.storage.StudioRepository
import cz.radvansky.modbusstudio.transport.NoConverterException
import cz.radvansky.modbusstudio.transport.PermissionDeniedException
import cz.radvansky.modbusstudio.transport.SimulatedTransport
import cz.radvansky.modbusstudio.transport.TcpTransport
import cz.radvansky.modbusstudio.transport.UsbConnector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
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
    var macroRunning by mutableStateOf(false)
        private set
    var run by mutableStateOf<ValueRun?>(null)
        private set
    var valuesFile by mutableStateOf<File?>(null)
        private set

    /** Newest first. */
    var logs by mutableStateOf<List<LogInfo>>(emptyList())
        private set

    /** The address being tried, null when no scan is running. */
    var scanAddress by mutableStateOf<Int?>(null)
        private set
    val scanFound = mutableStateListOf<Int>()

    /** Newest first. */
    val lines = mutableStateListOf<CommLine>()

    val selectedDevice: DeviceProfile? get() = devices.find { it.id == selectedDeviceId }
    /** Macros for all devices and for the selected one. */
    val deviceMacros get() = macros.filter { it.deviceId == selectedDeviceId }
    val globalMacros get() = macros.filter { it.deviceId == null }
    val usableMacros get() = deviceMacros + globalMacros
    val isConnected get() = connection == Connection.CONNECTED || connection == Connection.SIMULATED

    /** Commands go, or would go after connecting, over the network. */
    val usesNetwork get() = settings.network && connection != Connection.SIMULATED

    fun connect(simulated: Boolean) {
        val device = selectedDevice ?: return showError(R.string.error_no_device)
        if (connection != Connection.DISCONNECTED) return
        val target = settings
        val network = target.network && !simulated
        if (network && (target.networkHost.isBlank() || target.networkPort == 0)) return showError(R.string.error_network_missing)
        connection = Connection.CONNECTING
        message = null
        viewModelScope.launch {
            try {
                closing?.join()
                val lost = AtomicBoolean()
                val onLost = { lost.set(true); onLinkLost(network) }
                session.transport = when {
                    simulated -> SimulatedTransport()
                    network -> TcpTransport.open(target.networkHost, target.networkPort, onLost)
                    else -> usb.open(device, onLost)
                }
                connection = if (simulated) Connection.SIMULATED else Connection.CONNECTED
                // The cable may be pulled out before this line runs
                if (lost.get()) onLinkLost(network)
            } catch (e: Exception) {
                connection = Connection.DISCONNECTED
                if (e is CancellationException) throw e
                message = if (network && e is IOException) UiText(R.string.error_network_connect, target.networkHost, target.networkPort, isError = true) else when (e) {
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

    /** Called from the reader thread of the transport. */
    private fun onLinkLost(network: Boolean) {
        viewModelScope.launch {
            disconnect()
            // The ending job would replace the message
            job?.join()
            showError(if (network) R.string.error_network_lost else R.string.error_link_lost)
        }
    }

    fun stop() {
        job?.cancel()
    }

    /** Any valid answer means the device is there, also a refusal of the command. */
    private suspend fun answers(address: Int, device: DeviceProfile): Boolean = try {
        session.exchange(ModbusCodec.buildFc03Holding(address, 0, 1), device)
        true
    } catch (e: ModbusException) {
        if (e.error == ModbusError.DISCONNECTED || e.error == ModbusError.UNSUPPORTED_SETTINGS) throw e
        e.isFromDevice
    }

    fun testDevice() = runJob { device ->
        if (device.slaveId == BROADCAST) {
            showError(R.string.input_broadcast_read)
            return@runJob
        }
        try {
            session.exchange(ModbusCodec.buildFc03Holding(device.slaveId, 0, 1), device)
        } catch (e: ModbusException) {
            if (!e.isFromDevice) throw e
        }
        // The last line of the log is the answer, also when it was a refusal
        val own = lines.firstOrNull()?.event?.info?.slave
        message = if (device.slaveId == ANY_ADDRESS && own != null && own != ANY_ADDRESS) UiText(R.string.test_ok_any, own) else UiText(R.string.test_ok, device.name)
    }

    /** Tries all addresses with the serial settings of the selected device. */
    fun scan() = runJob { device ->
        scanFound.clear()
        // A network adds a delay of its own, so the time set for the device is needed
        val timeout = if (usesNetwork) device.timeoutMs else SCAN_TIMEOUT_MS
        try {
            for (address in 1..247) {
                scanAddress = address
                if (answers(address, device.copy(timeoutMs = timeout, retries = 0))) scanFound += address
            }
            message = UiText(R.string.scan_done, scanFound.size)
        } finally {
            scanAddress = null
        }
    }

    fun send(frame: ByteArray, exact: Boolean, format: ReadFormat?) = runJob { device ->
        lastResult = null
        val rx = session.exchange(frame, device, exact)
        lastResult = when {
            exact || rx.isEmpty() -> rx.toHex()
            format != null -> formatPayload(ModbusCodec.extractPayload(rx), format, device)
            else -> null
        }
        if (lastResult.isNullOrEmpty()) message = UiText(if (rx.isEmpty()) R.string.message_broadcast else R.string.message_done)
    }

    private fun formatPayload(payload: ByteArray, format: ReadFormat, device: DeviceProfile): String =
        if (format.bitCount != null) bits(payload).take(format.bitCount).joinToString("  ")
        else ValueConverter.decodeAll(payload.copyOf(format.usedBytes), format.type, device.wordOrder).joinToString("   ")

    /** Results are in [run], written also to [valuesFile] when the script reads numbers. Returns whether it started. */
    fun runMacro(macro: MacroDefinition): Boolean {
        val commands = try {
            parseScript(macro.script)
        } catch (e: ScriptException) {
            message = UiText(R.string.script_error, e.line, getApplication<Application>().getString(inputErrorText(e.error)), isError = true)
            return false
        }
        return runJob { device ->
            var state = ValueRun(macro.id, macro.name, connection == Connection.SIMULATED, seriesNames(commands), macro.repeat)
            run = state
            valuesFile = null
            macroRunning = true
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

    private fun runJob(block: suspend (DeviceProfile) -> Unit): Boolean {
        val device = selectedDevice
        if (device == null || !isConnected) {
            showError(if (device == null) R.string.error_no_device else R.string.error_not_connected)
            return false
        }
        if (busy) return false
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
                macroRunning = false
            }
        }
        return true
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
        val device = selectedDevice
        if (!settings.recordToFile || device == null) return@withContext
        try {
            if (withContext(Dispatchers.IO) { repo.appendLog(event, device) }) refreshLogs()
        } catch (e: java.io.IOException) {
            // A full disk must not stop the communication, but the user has to know the log is off
            updateSettings(settings.copy(recordToFile = false))
            showError(R.string.error_log_write)
        }
    }

    /** Grows with every restored backup, so that forms read their values again. */
    var restores by mutableIntStateOf(0)
        private set

    init {
        refreshLogs()
        viewModelScope.launch(Dispatchers.IO) { repo.attachments.deleteUnused(repo.loadDevices().flatMap { it.attachments }.map { it.file }.toSet()) }
    }

    /** Replaces devices, macros and settings. Throws IOException and changes nothing when the devices cannot be saved. */
    fun restore(backup: Backup) {
        repo.restore(backup)
        // The connection belongs to the old settings
        if (connection != Connection.DISCONNECTED) disconnect()
        backup.settings?.let { updateSettings(it.copy(exportFolder = settings.exportFolder)) }
        // The password is not in the backup; the present one is kept for the same account
        backup.smtp?.let { updateSmtp(it.copy(password = if (it.host == smtp.host && it.username == smtp.username) smtp.password else "")) }
        restores++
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
        persist { repo.save(devices, macros) }
    }

    /** Returns the id of the macro. */
    fun saveMacro(id: String?, name: String, deviceId: String?, script: String, repeat: Int, intervalMs: Long): String {
        val item = MacroDefinition(id ?: UUID.randomUUID().toString(), name, deviceId, script, repeat, intervalMs)
        macros = if (id == null) macros + item else macros.map { if (it.id == id) item else it }
        // It is not in the list of the selected device, so tell where it went
        if (deviceId != null && deviceId != selectedDeviceId) devices.find { it.id == deviceId }?.let { message = UiText(R.string.macro_saved_other, it.name) }
        persist { repo.saveMacros(macros) }
        return item.id
    }

    fun deleteMacro(id: String) {
        macros = macros.filter { it.id != id }
        persist { repo.saveMacros(macros) }
    }

    fun updateSmtp(cfg: SmtpConfig) {
        smtp = cfg
        persist { repo.saveSmtp(cfg) }
    }

    fun refreshLogs() {
        viewModelScope.launch { logs = withContext(Dispatchers.IO) { repo.logs() } }
    }

    fun startNewLog() {
        repo.endLog()
        message = UiText(R.string.logs_started)
    }

    fun updateSettings(s: AppSettings) {
        // Turning the recording on starts a new log
        if (s.recordToFile && !settings.recordToFile) repo.endLog()
        settings = s
        settingsStore.save(s)
    }

    fun shareFile(activity: Activity, file: File, subject: String) = MailExporter.share(activity, file, subject, file.name, smtp.toAddress)

    /** In the way chosen in the settings. */
    fun mailFile(activity: Activity, file: File, subject: String) {
        if (!smtp.direct) return try {
            MailExporter.openMailApp(activity, file, subject, file.name, smtp.toAddress)
        } catch (_: ActivityNotFoundException) {
            showError(R.string.mail_no_app)
        }
        if (smtp.host.isBlank() || smtp.toAddress.isBlank()) return showError(R.string.values_mail_missing)
        if (repo.smtpPasswordLost) return showError(R.string.settings_mail_password_lost)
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
        const val SCAN_TIMEOUT_MS = 300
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
    10 -> R.string.exception_10
    11 -> R.string.exception_11
    else -> R.string.exception_other
}
