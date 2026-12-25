// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/SettingsScreen.kt
package cz.radvansky.modbusstudio.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import cz.radvansky.modbusstudio.BuildConfig
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.model.SmtpConfig
import cz.radvansky.modbusstudio.storage.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PROJECT_URL = "https://github.com/MartinRaSt/ModbusStudio"

@Composable
fun SettingsScreen(vm: StudioViewModel) {
    val data = viewModel<DataViewModel>()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        ConnectionSection(vm)
        AppearanceSection(vm)
        LogSection(vm, data)
        DataSection(vm, data)
        MailSection(vm)
    }
}

@Composable
private fun ConnectionSection(vm: StudioViewModel) = Section(stringResource(R.string.settings_connection)) {
    val s = vm.settings
    var port by rememberSaveable(vm.restores) { mutableStateOf(s.networkPort.toString()) }
    if (vm.connection != Connection.DISCONNECTED) {
        Text(stringResource(R.string.settings_connection_locked))
        return@Section
    }
    Choice(
        stringResource(R.string.settings_connection_type),
        listOf(false to stringResource(R.string.settings_connection_usb), true to stringResource(R.string.settings_connection_network)),
        s.network, { vm.updateSettings(s.copy(network = it)) }
    )
    if (s.network) {
        BigField(stringResource(R.string.settings_network_host), s.networkHost, { vm.updateSettings(s.copy(networkHost = it.trim())) })
        BigField(
            stringResource(R.string.settings_network_port), port,
            { port = it; vm.updateSettings(s.copy(networkPort = numberIn(it, 1..65535) ?: 0)) }, numeric = true,
            error = if (s.networkPort == 0) stringResource(R.string.settings_network_port_error) else null
        )
        Text(stringResource(R.string.settings_network_help))
    }
}

@Composable
private fun AppearanceSection(vm: StudioViewModel) = Section(stringResource(R.string.settings_appearance)) {
    Choice(
        stringResource(R.string.settings_text_size),
        listOf(
            TextSize.LARGE to stringResource(R.string.settings_text_large),
            TextSize.LARGER to stringResource(R.string.settings_text_larger),
            TextSize.LARGEST to stringResource(R.string.settings_text_largest)
        ), vm.settings.textSize, { vm.updateSettings(vm.settings.copy(textSize = it)) }
    )
    Choice(
        stringResource(R.string.settings_theme),
        listOf(
            ThemeMode.SYSTEM to stringResource(R.string.settings_theme_system),
            ThemeMode.LIGHT to stringResource(R.string.settings_theme_light),
            ThemeMode.DARK to stringResource(R.string.settings_theme_dark)
        ), vm.settings.theme, { vm.updateSettings(vm.settings.copy(theme = it)) }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogSection(vm: StudioViewModel, data: DataViewModel) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    fun withLogFile(open: () -> File, use: (File) -> Unit) {
        scope.launch {
            try {
                use(withContext(Dispatchers.IO) { open() })
            } catch (e: IOException) {
                vm.message = UiText(R.string.settings_log_error, e.message ?: e.javaClass.simpleName, isError = true)
            }
            data.filesChanged()
        }
    }

    fun send(useSmtp: Boolean) = withLogFile(vm.repo::currentLogFile) { file ->
        if (activity != null) vm.sendFile(activity, file, useSmtp, context.getString(R.string.settings_mail_subject, file.name))
    }

    Section(stringResource(R.string.settings_log)) {
        BigSwitch(stringResource(R.string.settings_log_record), vm.settings.recordToFile, { vm.updateSettings(vm.settings.copy(recordToFile = it)) })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BigOutlinedButton(stringResource(R.string.settings_log_new), {
                withLogFile(vm.repo::startNewLog) { vm.message = UiText(R.string.settings_log_started, it.name) }
            })
            BigOutlinedButton(stringResource(R.string.settings_log_share), { send(false) })
            BigOutlinedButton(stringResource(R.string.settings_log_mail), {
                if (vm.smtp.host.isBlank() || vm.smtp.toAddress.isBlank()) vm.message = UiText(R.string.settings_mail_missing, isError = true)
                else if (vm.repo.smtpPasswordLost) vm.message = UiText(R.string.settings_mail_password_lost, isError = true)
                else send(true)
            }, enabled = vm.message?.id != R.string.message_sending)
        }
    }
}

/** Work with files that continues when the tablet is rotated or another screen is opened. */
class DataViewModel : ViewModel() {
    /** What is being done now; null when nothing is. */
    var progress by mutableStateOf<UiText?>(null)
        private set
    /** Grows when the recordings may have changed. */
    var changes by mutableIntStateOf(0)
        private set
    /** Waiting for a confirmation. */
    var toDelete by mutableStateOf<List<File>?>(null)
    var toRestore by mutableStateOf<Backup?>(null)

    fun filesChanged() { changes++ }

    /** Runs [work] off the main thread and shows the message it returns, or [failed]. */
    private fun start(vm: StudioViewModel, failed: Int, work: suspend () -> UiText?) {
        if (progress != null) return
        progress = UiText(R.string.settings_data_working)
        viewModelScope.launch {
            try {
                vm.message = withContext(Dispatchers.IO) { work() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Settings", "Work with files failed", e)
                vm.message = when {
                    e is BackupException -> UiText(e.text, e.item, isError = true)
                    isDiskFull(e) -> UiText(R.string.settings_data_full, isError = true)
                    else -> UiText(failed, isError = true)
                }
            } finally {
                progress = null
                filesChanged()
            }
        }
    }

    fun export(vm: StudioViewModel, resolver: ContentResolver, folder: Uri) = start(vm, R.string.settings_export_failed) {
        val files = vm.repo.csvFiles(vm.repo.logsDir) + vm.repo.csvFiles(vm.repo.valuesDir)
        val result = exportFiles(resolver, folder, files) { progress = UiText(R.string.settings_export_progress, it, files.size) }
        UiText(R.string.settings_export_done, result.copied, result.skipped)
    }

    fun findOld(vm: StudioViewModel) {
        val busy = vm.busy
        val shown = vm.valuesFile
        start(vm, R.string.settings_delete_failed) {
            val files = vm.repo.oldRecordings(shown, busy)
            if (files.isEmpty()) UiText(R.string.settings_delete_nothing) else { toDelete = files; null }
        }
    }

    fun delete(vm: StudioViewModel, confirmed: List<File>) {
        val busy = vm.busy
        val shown = vm.valuesFile
        start(vm, R.string.settings_delete_failed) {
            // A run may have started while the question was on the screen
            val files = confirmed.intersect(vm.repo.oldRecordings(shown, busy).toSet())
            val deleted = files.count { it.delete() }
            if (deleted == files.size) UiText(R.string.settings_delete_done, deleted)
            else UiText(R.string.settings_delete_partial, deleted, files.size - deleted, isError = true)
        }
    }

    fun saveBackup(vm: StudioViewModel, resolver: ContentResolver, target: Uri) {
        val backup = Backup(vm.devices, vm.macros, vm.settings, vm.smtp)
        start(vm, R.string.settings_backup_failed) {
            writeDocument(resolver, target) { vm.repo.writeBackup(it, backup) }
            UiText(R.string.settings_backup_done, backup.devices.size, backup.macros.size)
        }
    }

    fun openBackup(vm: StudioViewModel, resolver: ContentResolver, source: Uri) = start(vm, R.string.settings_restore_unreadable) {
        toRestore = (resolver.openInputStream(source) ?: throw IOException(source.toString())).use(vm.repo::openBackup)
        null
    }

    fun restore(vm: StudioViewModel, backup: Backup) = start(vm, R.string.settings_restore_failed) {
        // On the main thread like every other save, so nothing can change the devices in the meantime
        val restored = withContext(Dispatchers.Main) { if (vm.busy) false else { vm.restore(backup); true } }
        if (!restored) UiText(R.string.settings_restore_busy, isError = true) else try {
            vm.repo.restoreRecordings(backup)
            UiText(R.string.settings_restore_done, backup.devices.size, backup.macros.size)
        } catch (e: IOException) {
            Log.w("Settings", "Recordings were not restored", e)
            UiText(R.string.settings_restore_partial, isError = true)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DataSection(vm: StudioViewModel, data: DataViewModel) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val folder = vm.settings.exportFolder?.let(Uri::parse)
    val ready = data.progress == null
    val sizes by produceState<List<List<Long>>?>(null, data.changes, vm.busy) {
        value = withContext(Dispatchers.IO) { listOf(vm.repo.logsDir, vm.repo.valuesDir).map { dir -> vm.repo.csvFiles(dir).map { it.length() } } }
    }
    // Empty means the folder is not available
    val folderName by produceState<String?>(null, folder, data.changes) {
        value = if (folder == null) null else withContext(Dispatchers.IO) { folderName(resolver, folder) ?: "" }
    }

    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { chosen ->
        if (chosen != null) try {
            val access = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            resolver.takePersistableUriPermission(chosen, access)
            vm.updateSettings(vm.settings.copy(exportFolder = chosen.toString()))
            // The access may already be gone, then there is nothing to release
            if (folder != null && folder != chosen && resolver.persistedUriPermissions.any { it.uri == folder }) resolver.releasePersistableUriPermission(folder, access)
        } catch (_: SecurityException) {
            vm.message = UiText(R.string.settings_folder_refused, isError = true)
        }
    }
    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        if (it != null) data.saveBackup(vm, resolver, it)
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) data.openBackup(vm, resolver, it)
    }
    fun <T> ActivityResultLauncher<T>.open(input: T) = try {
        launch(input)
    } catch (_: ActivityNotFoundException) {
        vm.message = UiText(R.string.settings_data_no_picker, isError = true)
    }

    Section(stringResource(R.string.settings_data)) {
        for ((i, dir) in listOf(vm.repo.logsDir, vm.repo.valuesDir).withIndex()) {
            Text(stringResource(if (i == 0) R.string.settings_data_logs else R.string.settings_data_values, dir.path))
            sizes?.get(i)?.let { Text(stringResource(R.string.settings_log_size, it.size, Formatter.formatFileSize(context, it.sum()))) }
        }
        data.progress?.let {
            Text(stringResource(it.id, *it.args), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
        }

        Text(stringResource(R.string.settings_export), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.settings_export_help))
        when {
            folder == null -> Text(stringResource(R.string.settings_folder_none))
            folderName == "" -> Text(stringResource(R.string.settings_folder_missing), color = MaterialTheme.colorScheme.error)
            else -> folderName?.let { Text(stringResource(R.string.settings_folder_chosen, it)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BigOutlinedButton(stringResource(R.string.settings_folder_choose), { chooseFolder.open(null) }, enabled = ready)
            BigButton(stringResource(R.string.settings_export_button), { if (folder != null) data.export(vm, resolver, folder) }, enabled = ready && folder != null)
        }

        Text(stringResource(R.string.settings_delete), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.settings_delete_help))
        BigOutlinedButton(stringResource(R.string.settings_delete_button), { data.findOld(vm) }, enabled = ready)

        Text(stringResource(R.string.settings_backup), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.settings_backup_help))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BigOutlinedButton(stringResource(R.string.settings_backup_button), {
                createBackup.open("modbus-studio-backup-${SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())}.zip")
            }, enabled = ready)
            // Older backups are JSON files, whose type other apps often do not know, so all files are offered
            BigOutlinedButton(stringResource(R.string.settings_restore_button), { openBackup.open(arrayOf("*/*")) }, enabled = ready && !vm.busy)
        }
        if (vm.busy) Text(stringResource(R.string.settings_restore_busy))
    }

    data.toDelete?.let { files ->
        val size = remember(files) { Formatter.formatFileSize(context, files.sumOf { it.length() }) }
        ConfirmDialog(
            stringResource(R.string.settings_delete_title), stringResource(R.string.settings_delete_text, files.size, size),
            stringResource(R.string.delete), { data.delete(vm, files) }, { data.toDelete = null }
        )
    }
    data.toRestore?.let { backup ->
        ConfirmDialog(
            stringResource(R.string.settings_restore_title),
            stringResource(R.string.settings_restore_text, backup.devices.size, backup.macros.size, vm.devices.size, vm.macros.size),
            stringResource(R.string.settings_restore_confirm), { data.restore(vm, backup) }, { data.toRestore = null }
        )
    }
}

@Composable
private fun MailSection(vm: StudioViewModel) {
    var host by rememberSaveable(vm.restores) { mutableStateOf(vm.smtp.host) }
    var port by rememberSaveable(vm.restores) { mutableStateOf(vm.smtp.port.toString()) }
    var startTls by rememberSaveable(vm.restores) { mutableStateOf(vm.smtp.useStartTls) }
    var username by rememberSaveable(vm.restores) { mutableStateOf(vm.smtp.username) }
    var password by rememberSaveable(vm.restores) { mutableStateOf(vm.smtp.password) }
    var showPassword by rememberSaveable(vm.restores) { mutableStateOf(false) }
    var from by rememberSaveable(vm.restores) { mutableStateOf(vm.smtp.fromAddress) }
    var to by rememberSaveable(vm.restores) { mutableStateOf(vm.smtp.toAddress) }

    val portValue = port.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    val edited = portValue?.let { SmtpConfig(host.trim(), it, username.trim(), password, from.trim(), to.trim(), startTls) }

    Section(stringResource(R.string.settings_mail)) {
        Text(stringResource(R.string.settings_mail_help))
        BigField(stringResource(R.string.settings_mail_to), to, { to = it })
        BigField(stringResource(R.string.settings_mail_from), from, { from = it })
        BigField(stringResource(R.string.settings_mail_host), host, { host = it })
        BigField(
            stringResource(R.string.settings_mail_port), port, { port = it }, numeric = true,
            error = if (portValue == null) stringResource(R.string.settings_mail_port_error) else null
        )
        Choice(
            stringResource(R.string.settings_mail_security),
            listOf(true to stringResource(R.string.settings_mail_starttls), false to stringResource(R.string.settings_mail_ssl)), startTls, { startTls = it }
        )
        BigField(stringResource(R.string.settings_mail_user), username, { username = it })
        Column {
            Text(stringResource(R.string.settings_mail_password), style = MaterialTheme.typography.labelLarge)
            OutlinedTextField(
                password, { password = it }, Modifier.fillMaxWidth().heightIn(min = 64.dp), singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
            )
        }
        BigSwitch(stringResource(R.string.settings_mail_show_password), showPassword, { showPassword = it })
        if (vm.repo.smtpPasswordLost && vm.smtp.password.isEmpty()) {
            Text(stringResource(R.string.settings_mail_password_lost), color = MaterialTheme.colorScheme.error)
        }
        Text(stringResource(R.string.settings_mail_password_warning))
        if (edited != vm.smtp) Text(stringResource(R.string.settings_mail_unsaved))
        BigButton(stringResource(R.string.settings_mail_save), {
            if (edited != null) {
                vm.message = UiText(R.string.settings_mail_saved)
                // Replaces the message when the save fails
                vm.updateSmtp(edited)
            }
        }, enabled = edited != null && edited != vm.smtp)
    }
}

@Composable
fun AboutScreen(vm: StudioViewModel) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
    val context = LocalContext.current
    Section(stringResource(R.string.about_title)) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
        Text(stringResource(R.string.about_commit, BuildConfig.GIT_COMMIT))
        Text(stringResource(R.string.about_database_version, remember { vm.repo.databaseVersion }))
        Text(stringResource(R.string.about_android, Build.VERSION.RELEASE))
        Text(stringResource(R.string.about_database, remember { vm.repo.databasePath }))
        Text(stringResource(R.string.about_attachments, vm.repo.attachments.dir.path))
        Text(stringResource(R.string.settings_data_logs, vm.repo.logsDir.path))
        Text(stringResource(R.string.settings_data_values, vm.repo.valuesDir.path))
        Text(stringResource(R.string.about_project, PROJECT_URL))
        BigOutlinedButton(stringResource(R.string.about_open), {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PROJECT_URL)))
            } catch (_: ActivityNotFoundException) {
                vm.message = UiText(R.string.about_no_browser, PROJECT_URL, isError = true)
            }
        })
        Text(stringResource(R.string.about_libraries), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.about_library_list))
    }
}
