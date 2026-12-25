// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/StudioRepository.kt
package cz.radvansky.modbusstudio.storage

import android.content.Context
import android.database.SQLException
import android.database.sqlite.SQLiteDatabase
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
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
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

    private var activeLog: LogInfo? = null
    private val tsFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    val attachments = Attachments(context)
    private val restoreDir = File(context.cacheDir, "restore")
    private val database = StudioDatabase(context) { db ->
        // Versions before 1.5 kept both in these files. They stay in place as a copy.
        db.replaceDevices(readOld(devicesFile)?.let { devicesFromJson(it) } ?: listOf(DeviceProfile("dev-1", 1, context.getString(R.string.example_device))))
        db.replaceMacros(
            readOld(macrosFile)?.let { macrosFromJson(it) } ?: listOf(
                MacroDefinition("m-registers", context.getString(R.string.example_macro_registers), null, "READ_HR @ 100 2 INT16", 0, 1000),
                MacroDefinition("m-bytes", context.getString(R.string.example_macro_bytes), null, "READ_HR @ 100 3 HEX BYTES 5")
            )
        )
    }

    private fun readOld(file: File) = if (file.exists()) JSONArray(AtomicFile(file).readFully().decodeToString()) else null

    val databasePath: String get() = database.readableDatabase.path
    /** Read from the file, so it is the version really in use. */
    val databaseVersion: Int get() = database.readableDatabase.version

    fun loadDevices(): List<DeviceProfile> = database.readableDatabase.devices()
    fun loadMacros(): List<MacroDefinition> = database.readableDatabase.macros()

    fun saveDevices(items: List<DeviceProfile>) = write { it.replaceDevices(items) }
    fun saveMacros(items: List<MacroDefinition>) = write { it.replaceMacros(items) }

    /** Saves both, or nothing. */
    fun save(devices: List<DeviceProfile>, macros: List<MacroDefinition>) = write { it.replaceDevices(devices); it.replaceMacros(macros) }

    private fun write(block: (SQLiteDatabase) -> Unit) {
        try {
            val db = database.writableDatabase
            db.beginTransaction()
            try {
                block(db)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } catch (e: SQLException) {
            throw IOException(e)
        }
    }

    /** Everything except the mail password and the folder for exports, which are valid only in this tablet. */
    fun writeBackup(output: OutputStream, backup: Backup) {
        val text = backupText(backup, logs())
        val used = backup.devices.flatMap { it.attachments }.map { it.file }.distinct().map { "attachments" to attachments.file(it) }
        writeArchive(output, text, used + csvFiles(logsDir).map { "logs" to it } + csvFiles(valuesDir).map { "values" to it })
    }

    /** Unpacks and checks a backup; nothing is replaced yet. */
    fun openBackup(input: InputStream): Backup {
        restoreDir.deleteRecursively()
        restoreDir.mkdirs()
        return parseBackup(readArchive(input, restoreDir), restoreDir)
    }

    /** Replaces devices and macros with their files, or nothing when it fails. */
    fun restore(backup: Backup) {
        for ((name) in backup.devices.flatMap { it.attachments }) {
            val target = attachments.file(name)
            // The content belongs to the name, so an existing file is the same one
            if (!target.exists() && !File(backup.dir, "attachments/$name").renameTo(target)) throw IOException(name)
        }
        save(backup.devices, backup.macros)
    }

    /** Adds recordings from the backup to those in the tablet, never overwrites one. */
    fun restoreRecordings(backup: Backup) {
        val names = HashMap<String, String>()
        for ((folder, dir) in listOf("logs" to logsDir, "values" to valuesDir)) for (file in csvFiles(File(backup.dir, folder))) {
            val same = File(dir, file.name)
            if (dir == logsDir) names[file.name] = file.name
            if (same.exists() && same.length() == file.length()) continue
            val target = unusedFile(dir, file.nameWithoutExtension)
            try {
                file.copyTo(target)
            } catch (e: IOException) {
                target.delete()
                throw e
            }
            if (dir == logsDir) names[file.name] = target.name
            target.setLastModified(file.lastModified())
        }
        write { db -> for (log in backup.logs) names[log.file]?.let { db.saveLog(log.copy(file = it)) } }
        restoreDir.deleteRecursively()
    }

    /** True when the saved password could not be read and the user has to enter it again. */
    var smtpPasswordLost = false
        private set

    fun loadSmtp(): SmtpConfig {
        if (!smtpFile.exists()) return SmtpConfig()
        val o = JSONObject(AtomicFile(smtpFile).readFully().decodeToString())
        val encrypted = o.optString("passwordEncrypted", "")
        val cfg = smtpFromJson(o, if (encrypted.isEmpty()) o.optString("password", "") else decryptPassword(encrypted))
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
        replaceText(smtpFile, smtpToJson(cfg).put("passwordEncrypted", encrypted).toString(2))
        smtpPasswordLost = false
    }

    /** The next message starts a new log. */
    @Synchronized
    fun endLog() { activeLog = null }

    private fun startLog(device: DeviceProfile): LogInfo {
        val now = Date()
        val file = unusedFile(logsDir, "modbus_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(now))
        file.writeText("timestamp;direction;mode;payload;detail\n")
        return LogInfo(file.name, device.id, device.name, now.time).also { log -> write { it.saveLog(log) } }
    }

    fun logFile(log: LogInfo) = File(logsDir, log.file)

    /** Newest first. Files are what counts: those unknown to the database are listed too, records without a file are not. */
    fun logs(): List<LogInfo> {
        val known = database.readableDatabase.logs().associateBy { it.file }
        return csvFiles(logsDir).map { (known[it.name] ?: LogInfo(it.name, null, "", it.lastModified())).copy(size = it.length()) }.sortedByDescending { it.started }
    }

    @Synchronized
    fun deleteLog(log: LogInfo) {
        if (activeLog?.file == log.file) activeLog = null
        val file = logFile(log)
        if (!file.delete() && file.exists()) throw IOException(log.file)
        write { it.delete("logs", "file = ?", arrayOf(log.file)) }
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

    fun csvFiles(dir: File): List<File> = dir.listFiles { f -> f.extension == "csv" }?.sortedBy { it.name } ?: emptyList()

    /** Files that can be deleted now, see [oldRecordings]. */
    @Synchronized
    fun oldRecordings(shownValues: File?, busy: Boolean): List<File> =
        oldRecordings(csvFiles(logsDir), csvFiles(valuesDir), activeLog?.let(::logFile)?.takeIf { it.exists() }, shownValues, busy)

    /** An interrupted write keeps the old content. */
    private fun replaceText(file: File, text: String) {
        val atomic = AtomicFile(file)
        val out = atomic.startWrite()
        try {
            out.write(text.toByteArray())
            // finishWrite() only logs a failed sync
            out.fd.sync()
        } catch (e: IOException) {
            atomic.failWrite(out)
            throw e
        }
        atomic.finishWrite(out)
    }

    /** Every log belongs to one device. Returns whether a new one was started. */
    @Synchronized
    fun appendLog(event: CommEvent, device: DeviceProfile): Boolean {
        val current = activeLog?.takeIf { it.deviceId == device.id && logFile(it).exists() }
        val log = current ?: startLog(device).also { activeLog = it }
        val info = event.info
        val mode = (if (event.simulated) "SIM " else if (event.network) "TCP " else "") + (info?.let { "FC%02X".format(Locale.US, it.function) } ?: "RAW")
        val detail = listOfNotNull(
            event.error?.message,
            info?.let { "slave=${it.slave}" },
            info?.address?.let { "address=$it" },
            info?.count?.let { "count=$it" },
            info?.values?.takeIf { it.isNotEmpty() }?.joinToString(" ", "values=")
        ).joinToString(" ")
        logFile(log).appendText("${tsFmt.format(Date())};${event.direction};$mode;${event.bytes.toHex()};$detail\n")
        return current == null
    }
}

/** A folder left by an earlier installation can belong to it and refuse access; then a numbered one is used. */
internal fun writableDir(parent: File?, name: String, usable: (File) -> Boolean = { it.canRead() && it.canWrite() }): File {
    val dirs = (1..9).map { File(parent, if (it == 1) name else "${name}_$it") }
    return dirs.firstOrNull { it.mkdirs(); usable(it) } ?: dirs.first()
}
