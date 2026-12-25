// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/LogsScreen.kt
package cz.radvansky.modbusstudio.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.TextUtils
import android.text.format.Formatter
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.storage.LogInfo
import cz.radvansky.modbusstudio.storage.LogText
import cz.radvansky.modbusstudio.storage.readLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.Date

/** [deviceId] limits the list to one device, null shows everything. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogsScreen(vm: StudioViewModel, deviceId: String?, onDevice: (String?) -> Unit) {
    val data = viewModel<DataViewModel>()
    val context = LocalContext.current
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<LogInfo?>(null) }
    LaunchedEffect(data.changes) { vm.refreshLogs() }

    vm.logs.find { it.file == opened }?.let { return LogDetail(vm, data, it) { opened = null } }

    // The chosen device may have been deleted in the meantime
    val filter = deviceId?.takeIf { id -> vm.devices.any { it.id == id } }
    val logs = vm.logs.filter { filter == null || it.deviceId == filter }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BigSwitch(stringResource(R.string.log_record), vm.settings.recordToFile, { vm.updateSettings(vm.settings.copy(recordToFile = it)) })
                if (vm.settings.recordToFile) BigOutlinedButton(stringResource(R.string.logs_new), { vm.startNewLog() })
                val all: Pair<String?, String> = null to stringResource(R.string.logs_all)
                Dropdown(stringResource(R.string.macro_show_device), listOf(all) + vm.devices.map { it.id to it.name }, filter, onDevice)
                if (logs.isEmpty()) Text(stringResource(R.string.logs_none))
            }
        }
        items(logs, key = { it.file }) { log ->
            Section(startText(log)) {
                Text(deviceName(vm, log) + ", " + Formatter.formatFileSize(context, log.size))
                FlowFields {
                    BigButton(stringResource(R.string.logs_open), { opened = log.file })
                    BigOutlinedButton(stringResource(R.string.delete), { confirmDelete = log })
                }
            }
        }
    }
    confirmDelete?.let { log ->
        ConfirmDialog(
            stringResource(R.string.logs_delete_title), startText(log) + "\n" + deviceName(vm, log),
            stringResource(R.string.delete), { data.deleteLog(vm, log) }, { confirmDelete = null }
        )
    }
}

private fun startText(log: LogInfo): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(Date(log.started))

@Composable
private fun deviceName(vm: StudioViewModel, log: LogInfo): String =
    vm.devices.find { it.id == log.deviceId }?.name ?: log.deviceName.ifEmpty { stringResource(R.string.logs_unknown_device) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogDetail(vm: StudioViewModel, data: DataViewModel, log: LogInfo, onClose: () -> Unit) {
    val context = LocalContext.current
    val file = vm.repo.logFile(log)
    val title = deviceName(vm, log) + ", " + startText(log)
    val text by produceState<Result<LogText>?>(null, file) {
        value = withContext(Dispatchers.IO) { try { Result.success(readLog(file)) } catch (e: IOException) { Result.failure(e) } }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { target ->
        if (target != null) data.saveCopy(vm, context.contentResolver, file, target)
    }
    // Printing needs the page to live until the print window has read it
    var page by remember { mutableStateOf<WebView?>(null) }
    val subject = stringResource(R.string.settings_mail_subject, title)
    val skippedText = text?.getOrNull()?.takeIf { it.skipped > 0 }?.let { stringResource(R.string.logs_skipped, it.lines.size, it.skipped) }
    BackHandler(onBack = onClose)

    fun send(useSmtp: Boolean) { (context as? Activity)?.let { vm.sendFile(it, file, useSmtp, subject) } }

    Column(Modifier.fillMaxSize(), Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        FlowFields {
            BigButton(stringResource(R.string.logs_back), onClose)
            BigOutlinedButton(stringResource(R.string.logs_print), {
                text?.getOrNull()?.let { page = printText(context, title, listOfNotNull(skippedText) + it.lines.map(::plainLine)) { vm.message = UiText(R.string.logs_print_failed, isError = true) } }
            }, enabled = text?.isSuccess == true)
            BigOutlinedButton(stringResource(R.string.settings_log_mail), {
                if (vm.smtp.host.isBlank() || vm.smtp.toAddress.isBlank()) vm.message = UiText(R.string.values_mail_missing, isError = true)
                else if (vm.repo.smtpPasswordLost) vm.message = UiText(R.string.settings_mail_password_lost, isError = true)
                else send(true)
            }, enabled = vm.message?.id != R.string.message_sending)
            BigOutlinedButton(stringResource(R.string.settings_log_share), { send(false) })
            BigOutlinedButton(stringResource(R.string.logs_save), {
                try {
                    save.launch(file.name)
                } catch (_: ActivityNotFoundException) {
                    vm.message = UiText(R.string.settings_data_no_picker, isError = true)
                }
            }, enabled = data.progress == null)
        }
        skippedText?.let { Text(it) }
        text?.fold(
            { content -> LazyColumn(Modifier.weight(1f).fillMaxWidth()) { items(content.lines) { StoredLine(it) } } },
            { Text(stringResource(R.string.attachment_error), color = MaterialTheme.colorScheme.error) }
        )
    }
}

/** time;direction;mode;bytes;detail, see StudioRepository.appendLog */
private fun columns(line: String): List<String> = line.split(";", limit = 5).let { it + List(5 - it.size) { "" } }

private fun plainLine(line: String): String = columns(line).filter { it.isNotEmpty() }.joinToString("  ")

@Composable
private fun StoredLine(line: String) {
    val (time, direction, mode, bytes, detail) = columns(line)
    val (word, color) = when (direction) {
        "TX" -> stringResource(R.string.log_sent) to MaterialTheme.colorScheme.primary
        "RX" -> stringResource(R.string.log_received) to MaterialTheme.colorScheme.onSurface
        "ERR" -> stringResource(R.string.log_error) to MaterialTheme.colorScheme.error
        else -> direction to MaterialTheme.colorScheme.onSurface
    }
    Column(Modifier.fillMaxWidth()) {
        Text("$time  $word  $mode", color = color, style = MaterialTheme.typography.labelLarge)
        if (bytes.isNotEmpty()) Text(bytes, fontFamily = FontFamily.Monospace)
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall)
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
    }
}

/** Opens the print window of Android, which can also save a PDF. */
private fun printText(context: Context, title: String, lines: List<String>, onError: () -> Unit): WebView? = try {
    WebView(context).apply {
        webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                try {
                    context.getSystemService(PrintManager::class.java).print(title, view.createPrintDocumentAdapter(title), PrintAttributes.Builder().build())
                } catch (_: RuntimeException) {
                    onError()
                }
            }
        }
        val body = lines.joinToString("\n") { TextUtils.htmlEncode(it) }
        loadDataWithBaseURL(null, "<h3>${TextUtils.htmlEncode(title)}</h3><pre style=\"white-space:pre-wrap;font-size:9pt\">$body</pre>", "text/html", "utf-8", null)
    }
} catch (_: RuntimeException) {
    // The web component of Android can be missing or just being updated
    onError()
    null
}
