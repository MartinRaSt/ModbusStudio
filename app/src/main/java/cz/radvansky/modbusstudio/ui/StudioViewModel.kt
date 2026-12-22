// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/StudioViewModel.kt
package cz.radvansky.modbusstudio.ui

import android.app.Activity
import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cz.radvansky.modbusstudio.mail.MailExporter
import cz.radvansky.modbusstudio.model.*
import cz.radvansky.modbusstudio.storage.StudioRepository
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

class StudioViewModel(app: Application) : AndroidViewModel(app) {
    val repo = StudioRepository(app)

    var devices by mutableStateOf(repo.loadDevices())
        private set
    var selectedDeviceId by mutableStateOf(devices.firstOrNull()?.id ?: "")
    var macros by mutableStateOf(repo.loadMacros())
        private set
    var smtp by mutableStateOf(repo.loadSmtp())
        private set
    var status by mutableStateOf("Ready")
        private set
    val entries = mutableStateListOf<LogEntry>()

    val selectedDevice: DeviceProfile?
        get() = devices.find { it.id == selectedDeviceId }

    fun addDevice(name: String, slaveId: Int, baud: Int, order: WordOrder) {
        val d = DeviceProfile(UUID.randomUUID().toString(), slaveId, name, baud, 0, 1, order)
        devices = listOf(d) + devices
        selectedDeviceId = d.id
        repo.saveDevices(devices)
    }

    fun saveMacro(id: String?, name: String, deviceScoped: Boolean, script: String, verified: Boolean) {
        val devId = if (deviceScoped) selectedDeviceId.ifBlank { null } else null
        val item = MacroDefinition(id ?: UUID.randomUUID().toString(), name, devId, script, verified)
        macros = if (id == null) listOf(item) + macros else macros.map { if (it.id == id) item else it }
        repo.saveMacros(macros)
    }

    fun updateSmtp(cfg: SmtpConfig) {
        smtp = cfg
        repo.saveSmtp(cfg)
    }

    fun appendEntry(dir: String, mode: String, payload: String, detail: String = "") {
        entries.add(0, repo.appendLog(dir, mode, payload, detail))
    }

    fun sendFile(activity: Activity, file: File, useSmtp: Boolean, subject: String) {
        viewModelScope.launch {
            if (!useSmtp) {
                MailExporter.shareWithClient(activity, file, subject, "RS485 Modbus Studio attachment", smtp.toAddress)
                status = "Opened mail client (${file.name})"
            } else {
                status = "Sending via SMTP..."
                val res = MailExporter.sendViaSmtp(smtp, file, subject, "Attachment: ${file.name}")
                status = if (res.isSuccess) "SMTP sent (${file.name})" else "SMTP error: ${res.exceptionOrNull()?.message}"
            }
        }
    }
}