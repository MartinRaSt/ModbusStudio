// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/StudioRepository.kt
package cz.radvansky.modbusstudio.storage

import android.content.Context
import android.util.AtomicFile
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.macro.Sample
import cz.radvansky.modbusstudio.macro.ValueRun
import cz.radvansky.modbusstudio.model.*
import cz.radvansky.modbusstudio.protocol.toHex
import cz.radvansky.modbusstudio.session.CommEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StudioRepository(private val context: Context) {
    private val devicesFile = File(context.filesDir, "devices.json")
    private val macrosFile = File(context.filesDir, "macros.json")
    private val smtpFile = File(context.filesDir, "smtp.json")
    val logsDir = File(context.getExternalFilesDir(null), "logs").apply { mkdirs() }
    val valuesDir = File(context.getExternalFilesDir(null), "values").apply { mkdirs() }
    val shotsDir = File(context.cacheDir, "shots").apply { mkdirs() }

    private var activeLogFile: File? = null
    private val tsFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    fun loadDevices(): List<DeviceProfile> {
        if (!devicesFile.exists()) {
            val defaults = listOf(
                DeviceProfile("dev-1", 1, context.getString(R.string.example_device))
            )
            saveDevices(defaults)
            return defaults
        }
        val arr = JSONArray(AtomicFile(devicesFile).readFully().decodeToString())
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
                note = o.optString("note", ""),
                timeoutMs = o.optInt("timeoutMs", 1000),
                retries = o.optInt("retries", 1),
                ignoreEcho = o.optBoolean("ignoreEcho", false)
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
                put("timeoutMs", d.timeoutMs); put("retries", d.retries); put("ignoreEcho", d.ignoreEcho)
            })
        }
        devicesFile.replaceText(arr.toString(2))
    }

    fun loadMacros(): List<MacroDefinition> {
        if (!macrosFile.exists()) {
            val defaults = listOf(
                MacroDefinition("m-registers", context.getString(R.string.example_macro_registers), null, "READ_HR @ 100 2 INT16", 0, 1000),
                MacroDefinition("m-bytes", context.getString(R.string.example_macro_bytes), null, "READ_HR @ 100 3 HEX BYTES 5")
            )
            saveMacros(defaults)
            return defaults
        }
        val arr = JSONArray(AtomicFile(macrosFile).readFully().decodeToString())
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            MacroDefinition(
                id = o.getString("id"),
                name = o.getString("name"),
                deviceId = if (o.isNull("deviceId")) null else o.getString("deviceId"),
                script = o.getString("script"),
                repeat = o.optInt("repeat", 1),
                intervalMs = o.optLong("intervalMs", 1000)
            )
        }
    }

    fun saveMacros(items: List<MacroDefinition>) {
        val arr = JSONArray()
        items.forEach { m ->
            arr.put(JSONObject().apply {
                put("id", m.id); put("name", m.name)
                put("deviceId", m.deviceId ?: JSONObject.NULL)
                put("script", m.script); put("repeat", m.repeat); put("intervalMs", m.intervalMs)
            })
        }
        macrosFile.replaceText(arr.toString(2))
    }

    fun loadSmtp(): SmtpConfig {
        if (!smtpFile.exists()) return SmtpConfig()
        val o = JSONObject(AtomicFile(smtpFile).readFully().decodeToString())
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
        smtpFile.replaceText(JSONObject().apply {
            put("host", cfg.host); put("port", cfg.port); put("username", cfg.username)
            put("password", cfg.password); put("fromAddress", cfg.fromAddress)
            put("toAddress", cfg.toAddress); put("useStartTls", cfg.useStartTls)
        }.toString(2))
    }

    @Synchronized
    fun startNewLog(): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val f = unusedFile(logsDir, "modbus_$stamp")
        f.writeText("timestamp;direction;mode;payload;detail\n")
        activeLogFile = f
        return f
    }

    private fun unusedFile(dir: File, name: String): File =
        generateSequence(0) { it + 1 }.map { File(dir, name + (if (it == 0) "" else "_$it") + ".csv") }.first { !it.exists() }

    /** A file with one column per series; an empty cell is a failed read. */
    fun startValues(run: ValueRun): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return unusedFile(valuesDir, (if (run.simulated) "simulation_" else "values_") + stamp)
            .apply { writeText((listOf("timestamp") + run.series).joinToString(";", postfix = "\n")) }
    }

    fun appendValues(file: File, sample: Sample) {
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(sample.timeMs))
        file.appendText((listOf(time) + sample.values.map { it?.toString() ?: "" }).joinToString(";", postfix = "\n"))
    }

    /** After a restart continues in the newest log. */
    @Synchronized
    fun currentLogFile(): File = activeLogFile?.takeIf { it.exists() }
        ?: logsDir.listFiles { f -> f.extension == "csv" }?.maxByOrNull { it.lastModified() }?.also { activeLogFile = it }
        ?: startNewLog()

    /** An interrupted write keeps the old content. */
    private fun File.replaceText(text: String) {
        val atomic = AtomicFile(this)
        val out = atomic.startWrite()
        try {
            out.write(text.toByteArray())
            atomic.finishWrite(out)
        } catch (e: IOException) {
            atomic.failWrite(out)
            throw e
        }
    }

    @Synchronized
    fun appendLog(event: CommEvent) {
        val info = event.info
        val mode = (if (event.simulated) "SIM " else "") + (info?.let { "FC%02X".format(Locale.US, it.function) } ?: "RAW")
        val detail = listOfNotNull(
            event.error?.message,
            info?.let { "slave=${it.slave}" },
            info?.address?.let { "address=$it" },
            info?.count?.let { "count=$it" },
            info?.values?.takeIf { it.isNotEmpty() }?.joinToString(" ", "values=")
        ).joinToString(" ")
        currentLogFile().appendText("${tsFmt.format(Date())};${event.direction};$mode;${event.bytes.toHex()};$detail\n")
    }
}
