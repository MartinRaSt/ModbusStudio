// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/StudioRepository.kt
package cz.radvansky.modbusstudio.storage

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.macro.Sample
import cz.radvansky.modbusstudio.macro.ValueRun
import cz.radvansky.modbusstudio.model.*
import cz.radvansky.modbusstudio.protocol.toHex
import cz.radvansky.modbusstudio.session.CommEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StudioRepository(private val context: Context) {
    private val devicesFile = File(context.filesDir, "devices.json")
    private val macrosFile = File(context.filesDir, "macros.json")
    private val smtpFile = File(context.filesDir, "smtp.json")
    val logsDir = writableDir(context.getExternalFilesDir(null), "logs")
    val valuesDir = writableDir(context.getExternalFilesDir(null), "values")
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
        return devicesFromJson(JSONArray(AtomicFile(devicesFile).readFully().decodeToString()))
    }

    fun saveDevices(items: List<DeviceProfile>) = replaceTexts(devicesFile to devicesToJson(items).toString(2))

    fun loadMacros(): List<MacroDefinition> {
        if (!macrosFile.exists()) {
            val defaults = listOf(
                MacroDefinition("m-registers", context.getString(R.string.example_macro_registers), null, "READ_HR @ 100 2 INT16", 0, 1000),
                MacroDefinition("m-bytes", context.getString(R.string.example_macro_bytes), null, "READ_HR @ 100 3 HEX BYTES 5")
            )
            saveMacros(defaults)
            return defaults
        }
        return macrosFromJson(JSONArray(AtomicFile(macrosFile).readFully().decodeToString()))
    }

    fun saveMacros(items: List<MacroDefinition>) = replaceTexts(macrosFile to macrosToJson(items).toString(2))

    /** Replaces both files, or none of them when the write fails. */
    fun restore(backup: Backup) =
        replaceTexts(devicesFile to devicesToJson(backup.devices).toString(2), macrosFile to macrosToJson(backup.macros).toString(2))

    /** True when the saved password could not be read and the user has to enter it again. */
    var smtpPasswordLost = false
        private set

    fun loadSmtp(): SmtpConfig {
        if (!smtpFile.exists()) return SmtpConfig()
        val o = JSONObject(AtomicFile(smtpFile).readFully().decodeToString())
        val encrypted = o.optString("passwordEncrypted", "")
        val cfg = SmtpConfig(
            host = o.optString("host", ""),
            port = o.optInt("port", 587),
            username = o.optString("username", ""),
            password = if (encrypted.isEmpty()) o.optString("password", "") else decryptPassword(encrypted),
            fromAddress = o.optString("fromAddress", ""),
            toAddress = o.optString("toAddress", ""),
            useStartTls = o.optBoolean("useStartTls", true)
        )
        // Older versions stored the password as plain text
        if (o.has("password")) try {
            saveSmtp(cfg)
        } catch (e: IOException) {
            Log.w("StudioRepository", "The password was not encrypted, the next start tries it again", e)
        }
        return cfg
    }

    private fun decryptPassword(encrypted: String): String = try {
        PasswordCipher.decrypt(encrypted)
    } catch (e: Exception) {
        // Android Keystore fails with many kinds of exceptions, none of them may stop the app
        Log.w("StudioRepository", "The password cannot be decrypted", e)
        smtpPasswordLost = true
        ""
    }

    fun saveSmtp(cfg: SmtpConfig) {
        val encrypted = try {
            if (cfg.password.isEmpty()) "" else PasswordCipher.encrypt(cfg.password)
        } catch (e: Exception) {
            throw IOException("The password cannot be encrypted", e)
        }
        replaceTexts(smtpFile to JSONObject().apply {
            put("host", cfg.host); put("port", cfg.port); put("username", cfg.username)
            put("passwordEncrypted", encrypted); put("fromAddress", cfg.fromAddress)
            put("toAddress", cfg.toAddress); put("useStartTls", cfg.useStartTls)
        }.toString(2))
        smtpPasswordLost = false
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
        ?: csvFiles(logsDir).maxByOrNull { it.lastModified() }?.also { activeLogFile = it }
        ?: startNewLog()

    fun csvFiles(dir: File): List<File> = dir.listFiles { f -> f.extension == "csv" }?.sortedBy { it.name } ?: emptyList()

    /** Files that can be deleted now, see [oldRecordings]. */
    @Synchronized
    fun oldRecordings(shownValues: File?, busy: Boolean): List<File> =
        oldRecordings(csvFiles(logsDir), csvFiles(valuesDir), activeLogFile?.takeIf { it.exists() }, shownValues, busy)

    /** An interrupted write keeps the old content of all files. */
    private fun replaceTexts(vararg texts: Pair<File, String>) {
        val started = mutableListOf<Pair<AtomicFile, FileOutputStream>>()
        try {
            for ((file, text) in texts) {
                val atomic = AtomicFile(file)
                val out = atomic.startWrite()
                started += atomic to out
                out.write(text.toByteArray())
                // finishWrite() only logs a failed sync
                out.fd.sync()
            }
        } catch (e: IOException) {
            started.forEach { (atomic, out) -> atomic.failWrite(out) }
            throw e
        }
        started.forEach { (atomic, out) -> atomic.finishWrite(out) }
    }

    @Synchronized
    fun appendLog(event: CommEvent) {
        val info = event.info
        val mode = (if (event.simulated) "SIM " else if (event.network) "TCP " else "") + (info?.let { "FC%02X".format(Locale.US, it.function) } ?: "RAW")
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

/** A folder left by an earlier installation can belong to it and refuse access; then a numbered one is used. */
internal fun writableDir(parent: File?, name: String, usable: (File) -> Boolean = { it.canRead() && it.canWrite() }): File {
    val dirs = (1..9).map { File(parent, if (it == 1) name else "${name}_$it") }
    return dirs.firstOrNull { it.mkdirs(); usable(it) } ?: dirs.first()
}
