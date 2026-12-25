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
    private val device = DeviceProfile("d1", 205, "Pump", 19200, 2, 2, WordOrder.CDAB, "note", 500, 3, true, "", "", "")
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
        val devices = listOf(device.copy(id = "z", photo = "p.jpg", pdf = "a.pdf", pdfName = "Manual 'x'.pdf"), device)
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

    private fun source(name: String, write: (java.io.OutputStream) -> Unit): Uri =
        Uri.fromFile(File(context.cacheDir, name).apply { outputStream().use(write) })

    @Test
    fun completeBackupIsRestoredInAnEmptyTablet() {
        val photo = source("big.png") { Bitmap.createBitmap(4000, 2000, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val pdf = source("manual.pdf") { out ->
            PdfDocument().run { repeat(2) { finishPage(startPage(PdfDocument.PageInfo.Builder(595, 842, it + 1).create())) }; writeTo(out); close() }
        }
        val first = StudioRepository(context)
        val saved = device.copy(photo = first.attachments.addPhoto(photo), pdf = first.attachments.addPdf(pdf).first, pdfName = "manual.pdf")
        assertEquals(2, pdfPage(first.attachments.file(saved.pdf), 1).count)
        first.startNewLog().appendText("line\n")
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
        assertTrue(saved.attachments.all { second.attachments.file(it).length() > 0 })
        assertTrue(second.csvFiles(second.logsDir).single().readText().endsWith("line\n"))
    }

    @Test
    fun oldAndDamagedBackups() {
        val repo = StudioRepository(context)
        val old = """{"format":1,"devices":[{"id":"d1","slaveId":5,"name":"Old","baudRate":9600,"parity":0,"stopBits":1,"wordOrder":"ABCD","note":"","timeoutMs":1000,"retries":1,"ignoreEcho":false}],"macros":[]}"""
        repo.restore(repo.openBackup(ByteArrayInputStream(old.toByteArray())))
        assertEquals("Old", repo.loadDevices().single().name)
        val missing = ByteArrayOutputStream().also { writeArchive(it, backupText(Backup(listOf(device.copy(photo = "gone.jpg")), emptyList())), emptyList()) }
        assertThrows(BackupException::class.java) { repo.openBackup(ByteArrayInputStream(missing.toByteArray())) }
    }

    @Test
    fun damagedPdfIsRefused() {
        val repo = StudioRepository(context)
        assertThrows(IOException::class.java) { repo.attachments.addPdf(source("x.pdf") { it.write("not a pdf".toByteArray()) }) }
        assertEquals(0, repo.attachments.dir.listFiles()!!.size)
    }
}
