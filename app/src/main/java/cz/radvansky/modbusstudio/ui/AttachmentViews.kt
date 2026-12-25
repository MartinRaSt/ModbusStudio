// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/AttachmentViews.kt
package cz.radvansky.modbusstudio.ui

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.model.Attachment
import cz.radvansky.modbusstudio.storage.Attachments
import cz.radvansky.modbusstudio.storage.PdfPage
import cz.radvansky.modbusstudio.storage.decode
import cz.radvansky.modbusstudio.storage.pdfPage
import cz.radvansky.modbusstudio.storage.readText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val THUMBNAIL_SIDE = 400
private const val FULL_SIDE = 3000
private const val MAX_ZOOM = 8f

private suspend fun <T> loadQuietly(load: () -> T): Result<T> = withContext(Dispatchers.IO) {
    // The decoders of Android fail with many kinds of exceptions, a damaged file must not stop the app
    try { Result.success(load()) } catch (e: Exception) { Log.w("Attachments", "Cannot be shown", e); Result.failure(e) }
}

/** Null while loading. */
@Composable
private fun rememberPicture(file: File, side: Int): Result<Bitmap>? =
    produceState<Result<Bitmap>?>(null, file, side) { value = loadQuietly { decode(ImageDecoder.createSource(file), side) } }.value

@Composable
fun Thumbnail(file: File, modifier: Modifier) = Box(modifier, Alignment.Center) {
    rememberPicture(file, THUMBNAIL_SIDE)?.fold(
        { Image(it.asImageBitmap(), stringResource(R.string.photo_open), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) },
        { Text(stringResource(R.string.attachment_error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    )
}

@Composable
fun PhotosViewer(title: String, photos: List<Attachment>, files: Attachments, onClose: () -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val photo = photos[index.coerceAtMost(photos.lastIndex)]
    Viewer(title, onClose) {
        if (photo.note.isNotBlank()) Text(photo.note, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Picture(rememberPicture(files.file(photo.file), FULL_SIDE), Modifier.weight(1f))
        Pager(R.string.photo_number, index, photos.size) { index = it }
    }
}

/** A single document opens at once, more of them are offered in a list. */
@Composable
fun DocumentsViewer(title: String, documents: List<Attachment>, files: Attachments, onClose: () -> Unit) {
    var opened by rememberSaveable { mutableStateOf(documents.singleOrNull()?.file) }
    val document = documents.find { it.file == opened }
    if (document == null) return Viewer(title, onClose) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
            for (d in documents) BigOutlinedButton(documentName(d), { opened = d.file }, Modifier.fillMaxWidth())
        }
    }
    val close = { if (documents.size == 1) onClose() else opened = null }
    val file = files.file(document.file)
    if (file.extension == "pdf") PdfViewer(documentName(document), file, close) else TextViewer(documentName(document), file, close)
}

@Composable
private fun documentName(document: Attachment) = document.note.ifBlank { stringResource(R.string.document_unnamed) }

@Composable
private fun PdfViewer(title: String, file: File, onClose: () -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val page by produceState<Result<PdfPage>?>(null, file, index) { value = null; value = loadQuietly { pdfPage(file, index) } }
    var count by remember { mutableIntStateOf(0) }
    page?.getOrNull()?.let { count = it.count }
    Viewer(title, onClose) {
        Picture(page?.map { it.bitmap }, Modifier.weight(1f))
        Pager(R.string.page_number, index, count) { index = it }
    }
}

@Composable
private fun TextViewer(title: String, file: File, onClose: () -> Unit) {
    // Very long lines are divided, one Text with the whole file would be slow
    val lines by produceState<Result<List<String>>?>(null, file) { value = loadQuietly { readText(file).lines().flatMap { it.chunked(2000).ifEmpty { listOf("") } } } }
    Viewer(title, onClose) {
        lines?.fold(
            { text -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) { items(text) { Text(it, fontFamily = FontFamily.Monospace) } } },
            { Text(stringResource(R.string.attachment_error), color = MaterialTheme.colorScheme.error) }
        )
    }
}

@Composable
private fun Pager(@StringRes text: Int, index: Int, count: Int, onIndex: (Int) -> Unit) {
    if (count > 1) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        BigOutlinedButton(stringResource(R.string.page_previous), { onIndex(index - 1) }, enabled = index > 0)
        Text(stringResource(text, index + 1, count))
        BigOutlinedButton(stringResource(R.string.page_next), { onIndex(index + 1) }, enabled = index < count - 1)
    }
}

@Composable
private fun Viewer(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(12.dp), Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), maxLines = 2, style = MaterialTheme.typography.titleLarge)
                    BigButton(stringResource(R.string.close), onClose)
                }
                content()
            }
        }
    }

/** Zoomed with two fingers, moved with one. */
@Composable
private fun Picture(picture: Result<Bitmap>?, modifier: Modifier) = Box(modifier.fillMaxWidth().clipToBounds(), Alignment.Center) {
    val bitmap = picture?.getOrNull()
    if (picture == null) CircularProgressIndicator()
    else if (bitmap == null) Text(stringResource(R.string.attachment_error), color = MaterialTheme.colorScheme.error)
    else {
        var scale by remember(bitmap) { mutableFloatStateOf(1f) }
        var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
        Image(
            bitmap.asImageBitmap(), null,
            Modifier.fillMaxSize().pointerInput(bitmap) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val next = (scale * zoom).coerceIn(1f, MAX_ZOOM)
                    val moved = (offset - centroid) * (next / scale) + centroid + pan
                    scale = next
                    offset = Offset(moved.x.coerceIn(size.width * (1 - next), 0f), moved.y.coerceIn(size.height * (1 - next), 0f))
                }
            }.graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
            },
            contentScale = ContentScale.Fit
        )
    }
}

/** The files are copied at once, but belong to the device only after it is saved. [onChange] gets a change of the current list. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AttachmentFields(
    vm: StudioViewModel, items: List<Attachment>, working: Boolean, onWorking: (Boolean) -> Unit, onChange: ((List<Attachment>) -> List<Attachment>) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val files = vm.repo.attachments
    // A fixed name: Android may end the app while the camera is open
    val shot = remember { File(vm.repo.shotsDir, "camera.jpg") }

    /** One wrong file does not stop the others. */
    fun add(sources: List<Uri>, error: Int, load: (Uri) -> Attachment) {
        onWorking(true)
        scope.launch {
            try {
                for (source in sources) loadQuietly { load(source) }.fold({ added -> onChange { it + added } }, { vm.message = UiText(error, isError = true) })
            } finally {
                onWorking(false)
            }
        }
    }
    val shotUri = remember { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", shot) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken) add(listOf(shotUri), R.string.photo_failed) { uri -> Attachment(files.addPhoto(uri)).also { shot.delete() } }
    }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        add(uris, R.string.photo_failed) { Attachment(files.addPhoto(it)) }
    }
    val pickDocuments = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        add(uris, R.string.document_failed, files::addDocument)
    }
    fun <T> ActivityResultLauncher<T>.open(input: T) = try {
        launch(input)
    } catch (_: ActivityNotFoundException) {
        vm.message = UiText(R.string.attachment_no_app, isError = true)
    }

    @Composable
    fun NoteAndRemove(item: Attachment, label: Int, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(8.dp)) {
        BigField(stringResource(label), item.note, { note -> onChange { all -> all.map { if (it.file == item.file) it.copy(note = note) else it } } }, singleLine = false)
        BigOutlinedButton(stringResource(R.string.attachment_remove), { onChange { all -> all.filter { it.file != item.file } } })
    }

    Text(stringResource(R.string.photo_label), style = MaterialTheme.typography.titleMedium)
    for (item in items.filter { it.isPhoto }) key(item.file) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Thumbnail(files.file(item.file), Modifier.size(140.dp))
            NoteAndRemove(item, R.string.photo_note, Modifier.weight(1f))
        }
    }
    FlowFields {
        BigOutlinedButton(stringResource(R.string.photo_take), { camera.open(shotUri) }, enabled = !working)
        BigOutlinedButton(stringResource(R.string.photo_choose), { pickPhotos.open(arrayOf("image/*")) }, enabled = !working)
    }
    Text(stringResource(R.string.document_label), style = MaterialTheme.typography.titleMedium)
    for (item in items.filter { !it.isPhoto }) key(item.file) { NoteAndRemove(item, R.string.document_note, Modifier.fillMaxWidth()) }
    BigOutlinedButton(stringResource(R.string.document_choose), { pickDocuments.open(arrayOf("application/pdf", "text/*")) }, enabled = !working)
    if (working) Text(stringResource(R.string.settings_data_working))
}
