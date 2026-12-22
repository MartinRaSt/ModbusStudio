// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/StudioRepository.kt
package cz.radvansky.modbusstudio.storage

import android.content.Context
import cz.radvansky.modbusstudio.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StudioRepository(private val context: Context) {
    private val devicesFile = File(context.filesDir, "devices.json")
    private val macrosFile = File(context.filesDir, "macros.json")
    private val smtpFile = File(context.filesDir, "smtp.json")
    val logsDir = File(context.getExternalFilesDir(null), "logs").apply { mkdirs() }
    val shotsDir = File(context.cacheDir, "shots").apply { mkdirs() }

    private var activeLogFile: File? = null
    private val tsFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    fun loadDevices(): List<DeviceProfile> {
        if (!devicesFile.exists()) {
            val defaults = listOf(
                DeviceProfile("dev-5", 5, "Device ID05 (@9600)", 9600, 0, 1, WordOrder.ABCD, "Coils 4000"),
                DeviceProfile("dev-1", 1, "Controller ID01 (@9600)", 9600, 0, 1, WordOrder.CDAB, "Holding regs")
            )
            saveDevices(defaults)
            return defaults
        }
        val arr = JSONArray(devicesFile.readText())
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            DeviceProfile(
                id = o.getString("id"),
                slaveId = o.optInt("slaveId", 1),
                name = o.getString("name"),
                baudRate = o.optInt("baudRate", 9600),
                parity = o.optInt("parity", 0),
                stopBits = o.optInt("stopBits", 1),
                wordOrder = WordOrder.valueOf(o.optString("wordOrder", "ABCD")),
                note = o.optString("note", "")
            )
        }
    }

    fun saveDevices(items: List<DeviceProfile>) {
        val arr = JSONArray()
        items.forEach { d ->
            arr.put(JSONObject().apply {
                put("id", d.id); put("slaveId", d.slaveId); put("name", d.name)
                put("baudRate", d.baudRate); put("parity", d.parity); put("stopBits", d.stopBits)
                put("wordOrder", d.wordOrder.name); put("note", d.note)
            })
        }
        devicesFile.writeText(arr.toString(2))
    }

    fun loadMacros(): List<MacroDefinition> {
        if (!macrosFile.exists()) {
            val defaults = listOf(
                MacroDefinition("m-coil-4000", "ID05 Coil 4000 (16 bit = 2B)", "dev-5", "READ_COIL 5 4000 16"),
                MacroDefinition("m-neg-temp", "Signed value / 100", null, "READ_HR 5 100 1 INT16 CALC x / 100"),
                MacroDefinition("m-double", "Write double 12.345", null, "WRITE_REG_VAL 5 300 FLOAT64 12.345")
            )
            saveMacros(defaults)
            return defaults
        }
        val arr = JSONArray(macrosFile.readText())
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            MacroDefinition(
                id = o.getString("id"),
                name = o.getString("name"),
                deviceId = if (o.isNull("deviceId")) null else o.getString("deviceId"),
                script = o.getString("script"),
                verified = o.optBoolean("verified", false)
            )
        }
    }

    fun saveMacros(items: List<MacroDefinition>) {
        val arr = JSONArray()
        items.forEach { m ->
            arr.put(JSONObject().apply {
                put("id", m.id); put("name", m.name)
                put("deviceId", m.deviceId ?: JSONObject.NULL)
                put("script", m.script); put("verified", m.verified)
            })
        }
        macrosFile.writeText(arr.toString(2))
    }

    fun loadSmtp(): SmtpConfig {
        if (!smtpFile.exists()) return SmtpConfig()
        val o = JSONObject(smtpFile.readText())
        return SmtpConfig(
            host = o.optString("host", ""),
            port = o.optInt("port", 587),
            username = o.optString("username", ""),
            password = o.optString("password", ""),
            fromAddress = o.optString("fromAddress", ""),
            toAddress = o.optString("toAddress", ""),
            useStartTls = o.optBoolean("useStartTls", true)
        )
    }

    fun saveSmtp(cfg: SmtpConfig) {
        smtpFile.writeText(JSONObject().apply {
            put("host", cfg.host); put("port", cfg.port); put("username", cfg.username)
            put("password", cfg.password); put("fromAddress", cfg.fromAddress)
            put("toAddress", cfg.toAddress); put("useStartTls", cfg.useStartTls)
        }.toString(2))
    }

    fun startNewLog(): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val f = File(logsDir, "modbus_$stamp.csv")
        f.writeText("timestamp;direction;mode;payload;detail\n")
        activeLogFile = f
        return f
    }

    fun currentLogFile(): File = activeLogFile ?: startNewLog()

    @Synchronized
    fun appendLog(direction: String, mode: String, payload: String, detail: String = ""): LogEntry {
        val f = currentLogFile()
        val entry = LogEntry(tsFmt.format(Date()), direction, mode, payload, detail.replace(";", ","))
        f.appendText("${entry.timestamp};${entry.direction};${entry.mode};${entry.payload};${entry.detail}\n")
        return entry
    }
}