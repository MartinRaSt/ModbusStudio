// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/Backup.kt
package cz.radvansky.modbusstudio.storage

import androidx.annotation.StringRes
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.model.MacroDefinition
import cz.radvansky.modbusstudio.model.SmtpConfig
import cz.radvansky.modbusstudio.protocol.SLAVE_IDS
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/** 1 had only devices and macros, 2 is an archive with everything, 3 has any number of attachments. */
private const val FORMAT = 3
private const val MAX_BYTES = 5 * 1024 * 1024

/** [settings] and [smtp] are null in old backups. [dir] has the unpacked files. */
class Backup(
    val devices: List<DeviceProfile>, val macros: List<MacroDefinition>,
    val settings: AppSettings? = null, val smtp: SmtpConfig? = null, val dir: File? = null,
    val logs: List<LogInfo> = emptyList()
)

private val ATTACHMENT_NAME = Regex("[A-Za-z0-9-]+\\.(jpg|pdf|txt)")

/** [text] explains the problem to the user and may show [item]. */
class BackupException(@param:StringRes val text: Int, val item: String = "") : Exception(item)

/** The mail settings are left out on purpose: a backup must never contain the password. */
fun backupText(backup: Backup, logs: List<LogInfo> = emptyList()): String {
    // A backup that could not be restored would be found out too late
    invalidItem(backup)?.let { throw BackupException(R.string.settings_backup_invalid, it) }
    return JSONObject().put("format", FORMAT)
        .put("devices", devicesToJson(backup.devices)).put("macros", macrosToJson(backup.macros)).put("logs", logsToJson(logs))
        .put("settings", backup.settings?.let(::settingsToJson)).put("smtp", backup.smtp?.let(::smtpToJson)).toString(2)
}

/** [dir] is where [readArchive] put the files. */
fun parseBackup(text: String, dir: File): Backup {
    val backup = try {
        val o = JSONObject(text)
        if (o.getInt("format") !in 1..FORMAT) throw BackupException(R.string.settings_restore_format)
        Backup(devicesFromJson(o.getJSONArray("devices"), strict = true), macrosFromJson(o.getJSONArray("macros"), strict = true),
            o.optJSONObject("settings")?.let(::settingsFromJson), o.optJSONObject("smtp")?.let { smtpFromJson(it) }, dir, logsFromJson(o.optJSONArray("logs") ?: JSONArray()))
    } catch (_: JSONException) {
        throw BackupException(R.string.settings_restore_damaged)
    } catch (_: IllegalArgumentException) {
        throw BackupException(R.string.settings_restore_damaged)
    } catch (_: StackOverflowError) {
        // The parser is recursive and the file may be anything
        throw BackupException(R.string.settings_restore_damaged)
    }
    invalidItem(backup)?.let { throw BackupException(R.string.settings_restore_invalid, it) }
    if (backup.devices.any { d -> d.attachments.any { !File(dir, "attachments/${it.file}").isFile } }) throw BackupException(R.string.settings_restore_damaged)
    return backup
}

/** The name of the first device or macro with a value out of range, a repeated id or an unknown device; null when all is right. */
fun invalidItem(backup: Backup): String? {
    val deviceIds = HashSet<String>()
    val macroIds = HashSet<String>()
    return backup.devices.find { d ->
        d.id.isBlank() || !deviceIds.add(d.id) || d.slaveId !in SLAVE_IDS || d.baudRate !in 300..1_000_000 || d.parity !in 0..2 ||
            d.stopBits !in 1..2 || d.timeoutMs !in 50..60_000 || d.retries !in 0..10 ||
            // The names become paths
            d.attachments.any { !ATTACHMENT_NAME.matches(it.file) }
    }?.name ?: backup.macros.find { m ->
        m.id.isBlank() || !macroIds.add(m.id) || m.repeat !in 0..1_000_000 || m.intervalMs !in 0..86_400_000 ||
            (m.deviceId != null && m.deviceId !in deviceIds)
    }?.name
}

/** Stops at the size limit, whatever the size reported by the source. */
fun readBackup(input: InputStream): String {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val n = input.read(buffer)
        if (n < 0) return out.toByteArray().decodeToString()
        out.write(buffer, 0, n)
        if (out.size() > MAX_BYTES) throw BackupException(R.string.settings_restore_too_big)
    }
}
