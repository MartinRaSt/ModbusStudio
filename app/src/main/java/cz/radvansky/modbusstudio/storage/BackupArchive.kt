// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/BackupArchive.kt
package cz.radvansky.modbusstudio.storage

import cz.radvansky.modbusstudio.R
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val TEXT_ENTRY = "backup.json"
private const val MAX_TOTAL = 2L * 1024 * 1024 * 1024
private val FILE_ENTRY = Regex("(attachments/[A-Za-z0-9-]+\\.(jpg|pdf|txt))|((logs|values)/[A-Za-z0-9_-]+\\.csv)")

/** [files] are pairs of the folder in the archive and a file. The text is the last, so an unfinished archive has none. */
fun writeArchive(output: OutputStream, text: String, files: List<Pair<String, File>>) = ZipOutputStream(output.buffered()).use { zip ->
    for ((folder, file) in files) {
        zip.putNextEntry(ZipEntry("$folder/${file.name}").apply { time = file.lastModified() })
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }
    zip.putNextEntry(ZipEntry(TEXT_ENTRY))
    zip.write(text.toByteArray())
    zip.closeEntry()
}

/** Unpacks known files to [dir] and returns the text. Backups of versions before 1.5 are only the text. */
fun readArchive(source: InputStream, dir: File, maxTotal: Long = MAX_TOTAL): String {
    val input = BufferedInputStream(source)
    input.mark(2)
    val isZip = input.read() == 'P'.code && input.read() == 'K'.code
    input.reset()
    if (!isZip) return readBackup(input)
    var text: String? = null
    var total = 0L
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    val zip = ZipInputStream(input)
    while (true) {
        val entry = zip.nextEntry ?: break
        if (entry.name == TEXT_ENTRY) text = readBackup(zip)
        // Other names are not used by this app, and could lead out of the folder
        if (!FILE_ENTRY.matches(entry.name)) continue
        val target = File(dir, entry.name).apply { parentFile!!.mkdirs() }
        target.outputStream().use { out ->
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) break
                total += n
                if (total > maxTotal) throw BackupException(R.string.settings_restore_too_big)
                out.write(buffer, 0, n)
            }
        }
        target.setLastModified(entry.time)
    }
    return text ?: throw BackupException(R.string.settings_restore_damaged)
}
