// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/StudioDatabase.kt
package cz.radvansky.modbusstudio.storage

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.model.MacroDefinition
import cz.radvansky.modbusstudio.model.WordOrder
import java.io.File

/**
 * Item n changes the database from version n to n + 1. Tablets already have the released items, so never edit
 * or remove one: a change of the tables is always a new item at the end, for example ALTER TABLE ... ADD COLUMN.
 */
internal val MIGRATIONS: List<List<String>> = listOf(
    listOf(
        """CREATE TABLE devices (
            id TEXT PRIMARY KEY NOT NULL, position INTEGER NOT NULL, slave_id INTEGER NOT NULL, name TEXT NOT NULL,
            baud_rate INTEGER NOT NULL, parity INTEGER NOT NULL, stop_bits INTEGER NOT NULL, word_order TEXT NOT NULL,
            note TEXT NOT NULL, timeout_ms INTEGER NOT NULL, retries INTEGER NOT NULL, ignore_echo INTEGER NOT NULL,
            photo TEXT NOT NULL, pdf TEXT NOT NULL, pdf_name TEXT NOT NULL)""",
        """CREATE TABLE macros (
            id TEXT PRIMARY KEY NOT NULL, position INTEGER NOT NULL, name TEXT NOT NULL, device_id TEXT,
            script TEXT NOT NULL, repeat_count INTEGER NOT NULL, interval_ms INTEGER NOT NULL)"""
    )
)

/** Android would delete a damaged database; keeping it leaves a chance to rescue the data. */
private val keepDamaged = DatabaseErrorHandler { Log.e("StudioDatabase", "The database is damaged: ${it.path}") }

/** [seed] fills a new database. Android runs the creation and the upgrade in a transaction, so a failure changes nothing. */
class StudioDatabase internal constructor(
    context: Context, name: String = "studio.db", private val migrations: List<List<String>> = MIGRATIONS, private val seed: (SQLiteDatabase) -> Unit
) : SQLiteOpenHelper(context, name, null, migrations.size, keepDamaged) {
    init {
        // One file without a separate journal, so the copy below is complete
        setWriteAheadLoggingEnabled(false)
        copyBeforeUpgrade(context.getDatabasePath(name))
    }

    /** The copy stays next to the database, for example studio.db.v1. */
    private fun copyBeforeUpgrade(file: File) {
        if (!file.exists()) return
        val version = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE, keepDamaged).use { it.version }
        if (version in 1 until migrations.size) file.copyTo(File("${file.path}.v$version"), overwrite = true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        onUpgrade(db, 0, migrations.size)
        seed(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        migrations.subList(oldVersion, newVersion).flatten().forEach(db::execSQL)
}

internal fun SQLiteDatabase.replaceDevices(items: List<DeviceProfile>) {
    delete("devices", null, null)
    items.forEachIndexed { i, d ->
        insertOrThrow("devices", null, ContentValues().apply {
            put("id", d.id); put("position", i); put("slave_id", d.slaveId); put("name", d.name)
            put("baud_rate", d.baudRate); put("parity", d.parity); put("stop_bits", d.stopBits); put("word_order", d.wordOrder.name)
            put("note", d.note); put("timeout_ms", d.timeoutMs); put("retries", d.retries); put("ignore_echo", d.ignoreEcho)
            put("photo", d.photo); put("pdf", d.pdf); put("pdf_name", d.pdfName)
        })
    }
}

internal fun SQLiteDatabase.replaceMacros(items: List<MacroDefinition>) {
    delete("macros", null, null)
    items.forEachIndexed { i, m ->
        insertOrThrow("macros", null, ContentValues().apply {
            put("id", m.id); put("position", i); put("name", m.name); put("device_id", m.deviceId)
            put("script", m.script); put("repeat_count", m.repeat); put("interval_ms", m.intervalMs)
        })
    }
}

internal fun SQLiteDatabase.devices(): List<DeviceProfile> = all("devices") {
    DeviceProfile(
        id = text("id"), slaveId = int("slave_id"), name = text("name"), baudRate = int("baud_rate"), parity = int("parity"),
        stopBits = int("stop_bits"), wordOrder = WordOrder.valueOf(text("word_order")), note = text("note"), timeoutMs = int("timeout_ms"),
        retries = int("retries"), ignoreEcho = int("ignore_echo") != 0, photo = text("photo"), pdf = text("pdf"), pdfName = text("pdf_name")
    )
}

internal fun SQLiteDatabase.macros(): List<MacroDefinition> = all("macros") {
    MacroDefinition(
        id = text("id"), name = text("name"), deviceId = getString(getColumnIndexOrThrow("device_id")), script = text("script"),
        repeat = int("repeat_count"), intervalMs = getLong(getColumnIndexOrThrow("interval_ms"))
    )
}

private fun <T> SQLiteDatabase.all(table: String, row: Cursor.() -> T): List<T> =
    query(table, null, null, null, null, null, "position").use { c -> List(c.count) { c.moveToNext(); c.row() } }

private fun Cursor.text(column: String): String = getString(getColumnIndexOrThrow(column))
private fun Cursor.int(column: String): Int = getInt(getColumnIndexOrThrow(column))
