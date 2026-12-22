// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/SettingsScreen.kt
package cz.radvansky.modbusstudio.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import cz.radvansky.modbusstudio.BuildConfig
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.model.SmtpConfig
import cz.radvansky.modbusstudio.storage.TextSize
import cz.radvansky.modbusstudio.storage.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val PROJECT_URL = "https://github.com/MartinRaSt/ModbusStudio"

@Composable
fun SettingsScreen(vm: StudioViewModel) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
        AppearanceSection(vm)
        LogSection(vm)
        MailSection(vm)
        AboutSection(vm)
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
private fun LogSection(vm: StudioViewModel) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    var changes by remember { mutableIntStateOf(0) }
    val files by produceState<List<Long>?>(null, changes) {
        value = withContext(Dispatchers.IO) { vm.repo.logsDir.listFiles()?.map { it.length() } }
    }

    fun withLogFile(open: () -> File, use: (File) -> Unit) {
        scope.launch {
            try {
                use(withContext(Dispatchers.IO) { open() })
            } catch (e: IOException) {
                vm.message = UiText(R.string.settings_log_error, e.message ?: e.javaClass.simpleName, isError = true)
            }
            changes++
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
                else send(true)
            }, enabled = vm.message?.id != R.string.message_sending)
        }
        Text(stringResource(R.string.settings_log_folder, vm.repo.logsDir.path))
        files?.let { Text(stringResource(R.string.settings_log_size, it.size, Formatter.formatFileSize(context, it.sum()))) }
    }
}

@Composable
private fun MailSection(vm: StudioViewModel) {
    var host by rememberSaveable { mutableStateOf(vm.smtp.host) }
    var port by rememberSaveable { mutableStateOf(vm.smtp.port.toString()) }
    var startTls by rememberSaveable { mutableStateOf(vm.smtp.useStartTls) }
    var username by rememberSaveable { mutableStateOf(vm.smtp.username) }
    var password by rememberSaveable { mutableStateOf(vm.smtp.password) }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var from by rememberSaveable { mutableStateOf(vm.smtp.fromAddress) }
    var to by rememberSaveable { mutableStateOf(vm.smtp.toAddress) }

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
        Text(stringResource(R.string.settings_mail_password_warning))
        if (edited != vm.smtp) Text(stringResource(R.string.settings_mail_unsaved))
        BigButton(stringResource(R.string.settings_mail_save), {
            if (edited != null) {
                vm.updateSmtp(edited)
                vm.message = UiText(R.string.settings_mail_saved)
            }
        }, enabled = edited != null && edited != vm.smtp)
    }
}

@Composable
private fun AboutSection(vm: StudioViewModel) {
    val context = LocalContext.current
    Section(stringResource(R.string.about_title)) {
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
        Text(stringResource(R.string.about_commit, BuildConfig.GIT_COMMIT))
        Text(stringResource(R.string.about_android, Build.VERSION.RELEASE))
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
