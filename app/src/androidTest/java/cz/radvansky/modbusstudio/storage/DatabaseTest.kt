// File: ModbusStudio/app/src/androidTest/java/cz/radvansky/modbusstudio/storage/DatabaseTest.kt
package cz.radvansky.modbusstudio.storage

import android.content.Context
import android.database.SQLException
import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cz.radvansky.modbusstudio.model.*
import cz.radvansky.modbusstudio.session.CommEvent
import cz.radvansky.modbusstudio.session.Direction
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/** Deletes the data of the debug application, which is installed next to the release. */
@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val device = DeviceProfile("d1", 205, "Pump", 19200, 2, 2, WordOrder.CDAB, "note", 500, 3, true)
    private val macro = MacroDefinition("m1", "Read", "d1", "READ_HR @ 1 1", 0, 250)

    @Before
    fun clean() {
        check(context.packageName.endsWith(".debug"))
        context.databaseList().forEach { context.deleteDatabase(it) }
        listOfNotNull(context.filesDir, context.cacheDir, context.getExternalFilesDir(null)).forEach { dir -> dir.listFiles()?.forEach { it.deleteRecursively() } }
    }

    @Test
    fun dataOfOlderVersionsAreTakenOver() {
        File(context.filesDir, "devices.json").writeText("""[{"id":"d1","slaveId":205,"name":"Pump","baudRate":19200,"wordOrder":"CDAB"}]""")
        File(context.filesDir, "macros.json").writeText(macrosToJson(listOf(macro)).toString())
        val repo = StudioRepository(context)
        assertEquals(listOf(DeviceProfile("d1", 205, "Pump", 19200, wordOrder = WordOrder.CDAB)), repo.loadDevices())
        assertEquals(listOf(macro), repo.loadMacros())
    }

    @Test
    fun everythingIsReadAsItWasSaved() {
        val devices = listOf(device.copy(id = "z", attachments = listOf(Attachment("p.jpg"), Attachment("a.pdf", "Manual 'x'.pdf"), Attachment("q.jpg", "back\nside"), Attachment("t.txt"))), device)
        StudioRepository(context).save(devices, listOf(macro, macro.copy(id = "a", deviceId = null)))
        val repo = StudioRepository(context)
        assertEquals(devices, repo.loadDevices())
        assertEquals(listOf(macro, macro.copy(id = "a", deviceId = null)), repo.loadMacros())
        assertThrows(IOException::class.java) { repo.save(emptyList(), listOf(macro, macro)) }
        assertEquals(devices, repo.loadDevices())
    }

    @Test
    fun newVersionOfTheDatabaseKeepsTheData() {
        fun open(migrations: List<List<String>>) = StudioDatabase(context, "t.db", migrations) { it.replaceDevices(listOf(device)) }
        open(MIGRATIONS).use { assertEquals(listOf(device), it.writableDatabase.devices()) }
        // A mistake in the second step takes back the first one too
        val broken = MIGRATIONS + listOf(listOf("ALTER TABLE devices ADD COLUMN place TEXT NOT NULL DEFAULT 'hall'", "ALTER TABLE nothing ADD COLUMN x"))
        assertThrows(SQLException::class.java) { open(broken).use { it.writableDatabase } }
        open(MIGRATIONS).use { assertEquals(listOf(device), it.writableDatabase.devices()) }
        val next = MIGRATIONS + listOf(listOf("ALTER TABLE devices ADD COLUMN place TEXT NOT NULL DEFAULT 'hall'"))
        open(next).use { helper ->
            assertEquals(listOf(device), helper.writableDatabase.devices())
            helper.writableDatabase.rawQuery("SELECT place FROM devices", null).use { it.moveToFirst(); assertEquals("hall", it.getString(0)) }
        }
        assertTrue(context.getDatabasePath("t.db.v${MIGRATIONS.size}").exists())
    }

    @Test
    fun photoAndPdfOfVersion15AreKept() {
        StudioDatabase(context, "studio.db", MIGRATIONS.take(1)) { db ->
            db.execSQL("INSERT INTO devices VALUES ('d1', 0, 205, 'Pump', 19200, 2, 2, 'CDAB', 'note', 500, 3, 1, 'p.jpg', 'm.pdf', 'Manual.pdf')")
            db.execSQL("INSERT INTO devices VALUES ('d2', 1, 205, 'Pump', 19200, 2, 2, 'CDAB', 'note', 500, 3, 1, '', '', '')")
            db.replaceMacros(listOf(macro))
        }.use { assertEquals(1, it.writableDatabase.version) }
        val repo = StudioRepository(context)
        assertEquals(listOf(device.copy(attachments = listOf(Attachment("p.jpg"), Attachment("m.pdf", "Manual.pdf"))), device.copy(id = "d2")), repo.loadDevices())
        assertEquals(listOf(macro), repo.loadMacros())
        assertEquals(MIGRATIONS.size, repo.databaseVersion)
    }

    @Test
    fun backupOfVersion15IsRestored() {
        val repo = StudioRepository(context)
        val text = """{"format":2,"devices":[{"id":"d1","slaveId":5,"name":"Old","baudRate":9600,"parity":0,"stopBits":1,"wordOrder":"ABCD","note":"","timeoutMs":1000,"retries":1,"ignoreEcho":false,"photo":"p.jpg","pdf":"","pdfName":""}],"macros":[]}"""
        val photo = File(context.cacheDir, "p.jpg").apply { writeText("x") }
        val out = ByteArrayOutputStream().also { writeArchive(it, text, listOf("attachments" to photo)) }
        repo.restore(repo.openBackup(ByteArrayInputStream(out.toByteArray())))
        assertEquals(listOf(Attachment("p.jpg")), repo.loadDevices().single().attachments)
        assertTrue(repo.attachments.file("p.jpg").exists())
    }

    private val event = CommEvent(Direction.TX, byteArrayOf(1, 3), null, null, false, false)

    @Test
    fun everyDeviceHasItsOwnLogs() {
        val repo = StudioRepository(context)
        File(repo.logsDir, "modbus_old.csv").writeText("header\nline\n")
        assertTrue(repo.appendLog(event, device))
        assertFalse(repo.appendLog(event, device))
        assertTrue(repo.appendLog(event, device.copy(id = "d2", name = "Heater")))
        repo.endLog()
        assertTrue(repo.appendLog(event, device))
        assertEquals(listOf(null, "d1", "d1", "d2"), repo.logs().map { it.deviceId }.sortedBy { it ?: "" })
        repo.logs().filter { it.deviceId == "d1" }.forEach(repo::deleteLog)
        assertEquals(setOf(null, "d2"), StudioRepository(context).logs().map { it.deviceId }.toSet())
        assertTrue(repo.appendLog(event, device))
    }

    private fun source(name: String, write: (java.io.OutputStream) -> Unit): Uri =
        Uri.fromFile(File(context.cacheDir, name).apply { outputStream().use(write) })

    @Test
    fun completeBackupIsRestoredInAnEmptyTablet() {
        val photo = source("big.png") { Bitmap.createBitmap(4000, 2000, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val pdf = source("manual.pdf") { out ->
            PdfDocument().run { repeat(2) { finishPage(startPage(PdfDocument.PageInfo.Builder(595, 842, it + 1).create())) }; writeTo(out); close() }
        }
        val first = StudioRepository(context)
        val saved = device.copy(attachments = listOf(
            Attachment(first.attachments.addPhoto(photo), "front"), first.attachments.addDocument(pdf).copy(note = "manual"),
            Attachment(first.attachments.addPhoto(photo)), first.attachments.addDocument(source("n.txt") { it.write("text".toByteArray()) })
        ))
        assertEquals(listOf("jpg", "pdf", "jpg", "txt"), saved.attachments.map { it.file.substringAfter('.') })
        assertEquals(2, pdfPage(first.attachments.file(saved.documents.first().file), 1).count)
        first.appendLog(event, device)
        assertEquals(listOf("d1" to "Pump"), first.logs().map { it.deviceId to it.deviceName })
        val logged = first.logs()
        val settings = AppSettings(TextSize.LARGEST, ThemeMode.DARK, false, "content://x", true, "192.168.4.10", 8899)
        val out = ByteArrayOutputStream()
        first.writeBackup(out, Backup(listOf(saved), listOf(macro), settings, SmtpConfig("host", 25, "me", "secret")))
        assertFalse("secret" in backupText(Backup(emptyList(), emptyList(), smtp = SmtpConfig(password = "secret"))))

        clean()
        val second = StudioRepository(context)
        val backup = second.openBackup(ByteArrayInputStream(out.toByteArray()))
        assertEquals("dev-1", second.loadDevices().single().id)
        second.restore(backup)
        second.restoreRecordings(backup)
        assertEquals(listOf(saved), second.loadDevices())
        assertEquals(listOf(macro), second.loadMacros())
        assertEquals(settings.copy(exportFolder = null), backup.settings)
        assertEquals(SmtpConfig("host", 25, "me"), backup.smtp)
        assertTrue(saved.attachments.all { second.attachments.file(it.file).length() > 0 })
        assertEquals(logged, second.logs())
        assertEquals(1, readLog(second.logFile(second.logs().single())).lines.size)
    }

    @Test
    fun oldAndDamagedBackups() {
        val repo = StudioRepository(context)
        val old = """{"format":1,"devices":[{"id":"d1","slaveId":5,"name":"Old","baudRate":9600,"parity":0,"stopBits":1,"wordOrder":"ABCD","note":"","timeoutMs":1000,"retries":1,"ignoreEcho":false}],"macros":[]}"""
        repo.restore(repo.openBackup(ByteArrayInputStream(old.toByteArray())))
        assertEquals("Old", repo.loadDevices().single().name)
        val missing = ByteArrayOutputStream().also { writeArchive(it, backupText(Backup(listOf(device.copy(attachments = listOf(Attachment("gone.jpg")))), emptyList())), emptyList()) }
        assertThrows(BackupException::class.java) { repo.openBackup(ByteArrayInputStream(missing.toByteArray())) }
    }

    @Test
    fun damagedDocumentsAreRefused() {
        val repo = StudioRepository(context)
        assertThrows(IOException::class.java) { repo.attachments.addDocument(source("x.pdf") { it.write("%PDF-1.4 damaged".toByteArray()) }) }
        assertThrows(IOException::class.java) { repo.attachments.addDocument(source("x.txt") { it.write(byteArrayOf(80, 75, 0, 0)) }) }
        assertEquals(0, repo.attachments.dir.listFiles()!!.size)
    }
}
