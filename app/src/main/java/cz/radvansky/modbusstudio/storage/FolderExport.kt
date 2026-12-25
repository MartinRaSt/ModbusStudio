// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/FolderExport.kt
package cz.radvansky.modbusstudio.storage

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream

class ExportResult(val copied: Int, val skipped: Int)

private fun rootOf(tree: Uri): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

/** Null when the folder was deleted or the access to it was withdrawn. */
fun folderName(resolver: ContentResolver, tree: Uri): String? = try {
    resolver.query(rootOf(tree), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
} catch (_: RuntimeException) {
    null
}

/** Copies [files] to the folder; a file that is already there with the same size is skipped. [onFile] gets the order from 1. */
suspend fun exportFiles(resolver: ContentResolver, tree: Uri, files: List<File>, onFile: (Int) -> Unit): ExportResult {
    val existing = HashMap<String, Pair<Uri, Long>>()
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_SIZE, Document.COLUMN_MIME_TYPE)
    resolver.query(children, columns, null, null, null).use { c ->
        if (c == null) throw FileNotFoundException(tree.toString())
        while (c.moveToNext()) {
            val name = c.getString(1) ?: continue
            if (c.getString(3) != Document.MIME_TYPE_DIR) existing[name] = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)) to c.getLong(2)
        }
    }
    var copied = 0
    files.forEachIndexed { i, file ->
        currentCoroutineContext().ensureActive()
        onFile(i + 1)
        val old = existing[file.name]
        if (old?.second == file.length()) return@forEachIndexed
        val target = old?.first ?: DocumentsContract.createDocument(resolver, rootOf(tree), "text/csv", file.name) ?: throw IOException(file.name)
        try {
            file.inputStream().use { input -> resolver.openTruncated(target).use { input.copyTo(it) } }
        } catch (e: Exception) {
            // Half of a file must not look like a finished copy
            if (old == null) deleteQuietly(resolver, target)
            throw e
        }
        copied++
    }
    return ExportResult(copied, files.size - copied)
}

fun writeDocument(resolver: ContentResolver, target: Uri, write: (OutputStream) -> Unit) {
    try {
        resolver.openTruncated(target).use(write)
    } catch (e: Exception) {
        deleteQuietly(resolver, target)
        throw e
    }
}

private fun ContentResolver.openTruncated(uri: Uri) = openOutputStream(uri, "wt") ?: throw IOException(uri.toString())

private fun deleteQuietly(resolver: ContentResolver, uri: Uri) {
    try {
        DocumentsContract.deleteDocument(resolver, uri)
    } catch (_: Exception) {
        // The original error is the one to report
    }
}

/** Errors from another app arrive only as a text. */
fun isDiskFull(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(10)
    .any { val text = it.message ?: ""; "ENOSPC" in text || "No space left" in text }

/** Everything except the log being written, the values shown now and the values of a run in progress. */
fun oldRecordings(logs: List<File>, values: List<File>, activeLog: File?, shownValues: File?, busy: Boolean): List<File> {
    // The newest log stays, the user may have just made it
    val log = activeLog ?: logs.maxByOrNull { it.lastModified() }
    val running = if (busy) values.maxByOrNull { it.lastModified() } else null
    return (logs + values) - setOfNotNull(log, shownValues, running)
}
