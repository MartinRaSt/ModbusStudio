// File: ModbusStudio/app/src/test/java/cz/radvansky/modbusstudio/storage/StorageTest.kt
package cz.radvansky.modbusstudio.storage

import cz.radvansky.modbusstudio.model.Attachment
import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.model.MacroDefinition
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.KeyGenerator

class StorageTest {
    @get:Rule val folder = TemporaryFolder()

    private val device = DeviceProfile("d1", 1, "Pump")
    private val macro = MacroDefinition("m1", "Read", "d1", "READ_HR @ 100 2")

    private fun check(d: DeviceProfile = device, m: MacroDefinition = macro) = invalidItem(Backup(listOf(d), listOf(m)))

    @Test fun acceptsValuesAtTheLimits() {
        assertNull(check())
        assertNull(invalidItem(Backup(emptyList(), emptyList())))
        assertNull(check(device.copy(slaveId = 255, baudRate = 300, parity = 2, stopBits = 2, timeoutMs = 50, retries = 0)))
        assertNull(check(device.copy(slaveId = 0)))
        assertNull(check(device.copy(baudRate = 1_000_000, timeoutMs = 60_000, retries = 10)))
        assertNull(check(m = macro.copy(deviceId = null, repeat = 0, intervalMs = 0)))
        assertNull(check(m = macro.copy(repeat = 1_000_000, intervalMs = 86_400_000)))
    }

    @Test fun refusesWrongDevices() {
        val wrong = listOf(
            device.copy(id = " "), device.copy(slaveId = -1), device.copy(slaveId = 256), device.copy(baudRate = 299), device.copy(baudRate = 1_000_001),
            device.copy(parity = -1), device.copy(parity = 3), device.copy(stopBits = 0), device.copy(stopBits = 3),
            device.copy(timeoutMs = 49), device.copy(timeoutMs = 60_001), device.copy(retries = -1), device.copy(retries = 11),
            device.copy(attachments = listOf(Attachment("../a.jpg"))), device.copy(attachments = listOf(Attachment("a.exe"))), device.copy(attachments = listOf(Attachment("")))
        )
        for (d in wrong) assertEquals(d.toString(), "Pump", check(d, macro.copy(deviceId = null)))
        assertEquals("Second", invalidItem(Backup(listOf(device, device.copy(name = "Second")), emptyList())))
    }

    @Test fun refusesWrongMacros() {
        val wrong = listOf(
            macro.copy(id = ""), macro.copy(deviceId = "gone"), macro.copy(repeat = -1), macro.copy(repeat = 1_000_001),
            macro.copy(intervalMs = -1), macro.copy(intervalMs = 86_400_001)
        )
        for (m in wrong) assertEquals(m.toString(), "Read", check(m = m))
        assertEquals("Second", invalidItem(Backup(listOf(device), listOf(macro, macro.copy(name = "Second")))))
    }

    @Test fun limitsTheSizeOfABackup() {
        val limit = 5 * 1024 * 1024
        assertEquals(limit, readBackup(ByteArrayInputStream(ByteArray(limit) { 32 })).length)
        assertThrows(BackupException::class.java) { readBackup(ByteArrayInputStream(ByteArray(limit + 1))) }
    }

    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z -> for ((name, text) in entries) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()) } }
    }.toByteArray()

    @Test fun archiveKeepsTextFilesAndTheirTime() {
        val photo = folder.newFile("a-1.jpg").apply { writeText("photo") }
        val log = folder.newFile("modbus_1.csv").apply { writeText("log"); setLastModified(1_700_000_000_000) }
        val out = ByteArrayOutputStream()
        writeArchive(out, "text", listOf("attachments" to photo, "logs" to log))
        val dir = folder.newFolder()
        assertEquals("text", readArchive(ByteArrayInputStream(out.toByteArray()), dir))
        assertEquals("photo", File(dir, "attachments/a-1.jpg").readText())
        assertEquals(1_700_000_000_000, File(dir, "logs/modbus_1.csv").lastModified())
        assertEquals("{}", readArchive(ByteArrayInputStream("{}".toByteArray()), dir))
    }

    @Test fun archiveCannotWriteOutsideItsFolder() {
        val dir = File(folder.newFolder(), "in")
        for (name in listOf("../x.jpg", "attachments/../../x.jpg", "attachments/x.exe", "/x.csv")) assertEquals("t", readArchive(ByteArrayInputStream(zip(name to "x", "backup.json" to "t")), dir))
        assertEquals(emptyList<File>(), dir.parentFile!!.walk().filter { it.isFile }.toList())
    }

    @Test fun unfinishedOrTooBigArchiveIsRefused() {
        assertThrows(BackupException::class.java) { readArchive(ByteArrayInputStream(zip("logs/a.csv" to "x")), folder.newFolder()) }
        assertThrows(BackupException::class.java) { readArchive(ByteArrayInputStream(zip("logs/a.csv" to "12345", "backup.json" to "t")), folder.newFolder(), maxTotal = 4) }
    }

    @Test fun textIsReadInCommonEncodings() {
        val text = "\u010derpadlo \u017elut\u00e9"
        for (name in listOf("UTF-8", "UTF-16", "windows-1250")) assertEquals(name, text, decodeText(text.toByteArray(charset(name))))
        assertEquals(text, decodeText("\uFEFF$text".toByteArray()))
        assertEquals("", decodeText(ByteArray(0)))
        assertThrows(IOException::class.java) { readText(folder.newFile().apply { writeBytes(byteArrayOf(65, 0, 66)) }) }
    }

    @Test fun longLogKeepsTheNewestLines() {
        val log = folder.newFile().apply { writeText("header\n1\n2\n3\n") }
        assertEquals(listOf("1", "2", "3") to 0, readLog(log).let { it.lines to it.skipped })
        assertEquals(listOf("2", "3") to 1, readLog(log, 2).let { it.lines to it.skipped })
    }

    @Test fun encryptsThePassword() {
        fun key() = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val key = key()
        val secret = encrypt("heslo \u017e;", key)
        assertEquals("heslo \u017e;", decrypt(secret, key))
        assertNotEquals(secret, encrypt("heslo \u017e;", key))
        assertThrows(GeneralSecurityException::class.java) { decrypt(secret, key()) }
    }

    @Test fun keepsRecordingsInUse() {
        fun file(name: String, time: Long): File = folder.newFile(name).apply { setLastModified(time * 10_000) }
        val oldLog = file("modbus_1.csv", 1)
        val newLog = file("modbus_2.csv", 2)
        val oldValues = file("values_1.csv", 1)
        val newValues = file("values_2.csv", 2)
        val logs = listOf(oldLog, newLog)
        val values = listOf(oldValues, newValues)
        assertEquals(listOf(oldLog, oldValues, newValues), oldRecordings(logs, values, newLog, null, false))
        assertEquals(listOf(newLog, oldValues), oldRecordings(logs, values, oldLog, null, true))
        assertEquals(listOf(oldLog, newValues), oldRecordings(logs, values, null, oldValues, false))
        assertEquals(emptyList<File>(), oldRecordings(emptyList(), emptyList(), null, null, true))
    }

    @Test fun recognizesAFullDisk() {
        assertTrue(isDiskFull(IOException("copy", IOException("write failed: ENOSPC (No space left on device)"))))
        assertFalse(isDiskFull(IOException()))
    }

    @Test
    fun folderOfAnEarlierInstallationIsReplaced() {
        val parent = java.nio.file.Files.createTempDirectory("studio").toFile()
        try {
            assertEquals("logs", writableDir(parent, "logs").name)
            assertEquals("logs_2", writableDir(parent, "logs") { it.name != "logs" }.name)
        } finally {
            parent.deleteRecursively()
        }
    }
}
