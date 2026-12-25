// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/Attachments.kt
package cz.radvansky.modbusstudio.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import cz.radvansky.modbusstudio.model.Attachment
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.UUID

// Enough to read a type label after zooming in, about 1 to 2 MB
private const val PHOTO_SIDE = 3000
private const val PAGE_SIDE = 3000
private const val MAX_TEXT_BYTES = 1024 * 1024
private const val DAY_MS = 86_400_000L

/** Photos and documents of devices. A file never changes after it was added; the database holds its name. */
class Attachments(private val context: Context) {
    val dir = File(context.filesDir, "attachments").apply { mkdirs() }

    fun file(name: String) = File(dir, name)

    /** Saves a smaller upright copy without the place and other data the camera adds. Returns the file name. */
    fun addPhoto(source: Uri): String {
        val bitmap = decode(ImageDecoder.createSource(context.contentResolver, source), PHOTO_SIDE)
        return add("jpg") { if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it)) throw IOException("JPEG") }
    }

    /** Adds a PDF or a plain text; the content decides, because names and types from other apps are often wrong. */
    fun addDocument(source: Uri): Attachment {
        val copy = file(add("tmp") { out -> (context.contentResolver.openInputStream(source) ?: throw IOException(source.toString())).use { it.copyTo(out) } })
        try {
            val head = ByteArray(1024)
            val length = copy.inputStream().use { it.read(head) }
            val isPdf = length > 0 && "%PDF-" in String(head, 0, length, Charsets.ISO_8859_1)
            // Fails for a PDF that is damaged or locked with a password, and for files that are not a text
            if (isPdf) pdfPage(copy, 0, 100) else readText(copy)
            val target = file(copy.nameWithoutExtension + if (isPdf) ".pdf" else ".txt")
            if (!copy.renameTo(target)) throw IOException(target.name)
            val title = context.contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            return Attachment(target.name, title.orEmpty())
        } catch (e: Exception) {
            copy.delete()
            throw IOException("The document cannot be opened", e)
        }
    }

    private fun add(extension: String, write: (FileOutputStream) -> Unit): String {
        val target = file("${UUID.randomUUID()}.$extension")
        try {
            target.outputStream().use { write(it); it.fd.sync() }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        return target.name
    }

    /** Deletes files no device uses. New ones stay, they may belong to a device that is still being edited. */
    fun deleteUnused(used: Set<String>) {
        dir.listFiles()?.filter { it.name !in used && it.lastModified() < System.currentTimeMillis() - DAY_MS }?.forEach { it.delete() }
    }
}

/** Reads a picture so that its longer side has at most [side] pixels. */
fun decode(source: ImageDecoder.Source, side: Int): Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    val longer = maxOf(info.size.width, info.size.height)
    if (longer > side) decoder.setTargetSize(maxOf(1, info.size.width * side / longer), maxOf(1, info.size.height * side / longer))
}

fun readText(file: File): String {
    if (file.length() > MAX_TEXT_BYTES) throw IOException("The text is too long")
    val text = decodeText(file.readBytes())
    if ('\u0000' in text) throw IOException("Not a text")
    return text
}

/** UTF-8, UTF-16 with a mark at the beginning, otherwise the Czech encoding of older Windows programs. */
fun decodeText(bytes: ByteArray): String {
    fun starts(vararg mark: Int) = bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }
    if (starts(0xFF, 0xFE) || starts(0xFE, 0xFF)) return bytes.toString(Charsets.UTF_16)
    return try {
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    } catch (_: CharacterCodingException) {
        bytes.toString(Charset.forName("windows-1250"))
    }
}

class PdfPage(val bitmap: Bitmap, val count: Int)

/** [index] is counted from 0. */
fun pdfPage(file: File, index: Int, side: Int = PAGE_SIDE): PdfPage =
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { pdf ->
            pdf.openPage(index).use { page ->
                val scale = side.toFloat() / maxOf(page.width, page.height)
                val bitmap = Bitmap.createBitmap(maxOf(1, (page.width * scale).toInt()), maxOf(1, (page.height * scale).toInt()), Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                PdfPage(bitmap, pdf.pageCount)
            }
        }
    }
