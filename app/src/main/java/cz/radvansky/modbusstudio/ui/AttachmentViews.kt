// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/AttachmentViews.kt
package cz.radvansky.modbusstudio.ui

import android.content.ActivityNotFoundException
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.storage.PdfPage
import cz.radvansky.modbusstudio.storage.decode
import cz.radvansky.modbusstudio.storage.pdfPage
import kotlinx.coroutines.CancellationException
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
fun PhotoViewer(title: String, file: File, onClose: () -> Unit) = Viewer(title, onClose) {
    Picture(rememberPicture(file, FULL_SIDE), Modifier.weight(1f))
}

@Composable
fun PdfViewer(title: String, file: File, onClose: () -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val page by produceState<Result<PdfPage>?>(null, file, index) { value = null; value = loadQuietly { pdfPage(file, index) } }
    var count by remember { mutableIntStateOf(0) }
    page?.getOrNull()?.let { count = it.count }
    Viewer(title, onClose) {
        Picture(page?.map { it.bitmap }, Modifier.weight(1f))
        if (count > 1) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            BigOutlinedButton(stringResource(R.string.page_previous), { index-- }, enabled = index > 0)
            Text(stringResource(R.string.page_number, index + 1, count))
            BigOutlinedButton(stringResource(R.string.page_next), { index++ }, enabled = index < count - 1)
        }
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

/** The files are copied at once, but belong to the device only after it is saved. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AttachmentFields(vm: StudioViewModel, photo: String, onPhoto: (String) -> Unit, pdfName: String, onPdf: (file: String, name: String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val files = vm.repo.attachments
    var working by remember { mutableStateOf(false) }
    // A fixed name: Android may end the app while the camera is open
    val shot = remember { File(vm.repo.shotsDir, "camera.jpg") }

    fun add(error: Int, work: () -> () -> Unit) {
        working = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { work() }()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Attachments", "Not added", e)
                vm.message = UiText(error, isError = true)
            } finally {
                working = false
            }
        }
    }
    val shotUri = remember { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", shot) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken) add(R.string.photo_failed) { files.addPhoto(shotUri).let { name -> shot.delete(); { onPhoto(name) } } }
    }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) add(R.string.photo_failed) { files.addPhoto(uri).let { name -> { onPhoto(name) } } }
    }
    val pickPdf = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) add(R.string.pdf_failed) { files.addPdf(uri).let { (file, name) -> { onPdf(file, name) } } }
    }
    fun <T> ActivityResultLauncher<T>.open(input: T) = try {
        launch(input)
    } catch (_: ActivityNotFoundException) {
        vm.message = UiText(R.string.attachment_no_app, isError = true)
    }

    Text(stringResource(R.string.photo_label), style = MaterialTheme.typography.labelLarge)
    FlowFields {
        if (photo.isNotEmpty()) Thumbnail(files.file(photo), Modifier.size(120.dp))
        BigOutlinedButton(stringResource(R.string.photo_take), { camera.open(shotUri) }, enabled = !working)
        BigOutlinedButton(stringResource(R.string.photo_choose), { pickPhoto.open(arrayOf("image/*")) }, enabled = !working)
        if (photo.isNotEmpty()) BigOutlinedButton(stringResource(R.string.photo_remove), { onPhoto("") }, enabled = !working)
    }
    Text(stringResource(R.string.pdf_label) + if (pdfName.isEmpty()) "" else ": $pdfName", style = MaterialTheme.typography.labelLarge)
    FlowFields {
        BigOutlinedButton(stringResource(R.string.pdf_choose), { pickPdf.open(arrayOf("application/pdf")) }, enabled = !working)
        if (pdfName.isNotEmpty()) BigOutlinedButton(stringResource(R.string.pdf_remove), { onPdf("", "") }, enabled = !working)
    }
    if (working) Text(stringResource(R.string.settings_data_working))
}
