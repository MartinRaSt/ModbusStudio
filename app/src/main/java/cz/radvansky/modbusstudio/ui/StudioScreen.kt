// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/StudioScreen.kt
package cz.radvansky.modbusstudio.ui

import android.app.Activity
import android.view.WindowManager
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cz.radvansky.modbusstudio.R

private enum class Screen(@param:StringRes val title: Int) {
    DEVICES(R.string.nav_devices), MACROS(R.string.nav_macros), VALUES(R.string.nav_values), COMMUNICATION(R.string.nav_communication), LOGS(R.string.nav_logs), SETTINGS(R.string.nav_settings),
    ABOUT(R.string.about_title)
}

@Composable
fun StudioScreen(vm: StudioViewModel) {
    var screen by rememberSaveable { mutableStateOf(Screen.DEVICES) }
    var logsDevice by rememberSaveable { mutableStateOf<String?>(null) }
    // Unsaved input survives a visit of another screen
    val saved = rememberSaveableStateHolder()
    KeepScreenOn(vm.busy)
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), Arrangement.spacedBy(8.dp)) {
        ConnectionBar(vm)
        vm.message?.let { MessageBar(it) { vm.message = null } }
        Row(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) {
            Column(Modifier.width(IntrinsicSize.Max).verticalScroll(rememberScrollState()).selectableGroup(), Arrangement.spacedBy(8.dp)) {
                for (s in Screen.entries) NavigationItem(stringResource(s.title), s == screen) { screen = s }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                saved.SaveableStateProvider(screen.name) { when (screen) {
                    Screen.DEVICES -> DevicesScreen(vm) { logsDevice = it; screen = Screen.LOGS }
                    Screen.MACROS -> MacrosScreen(vm) { screen = Screen.VALUES }
                    Screen.VALUES -> ValuesScreen(vm)
                    Screen.COMMUNICATION -> CommunicationScreen(vm)
                    Screen.LOGS -> LogsScreen(vm, logsDevice) { logsDevice = it }
                    Screen.SETTINGS -> SettingsScreen(vm)
                    Screen.ABOUT -> AboutScreen(vm)
                } }
            }
        }
    }
}

@Composable
private fun NavigationItem(text: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(12.dp)).selectable(selected, role = Role.Tab, onClick = onClick),
        color = if (selected) colors.primary else colors.surfaceVariant,
        contentColor = if (selected) colors.onPrimary else colors.onSurfaceVariant
    ) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), Alignment.CenterStart) { Text(text, style = MaterialTheme.typography.labelLarge) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConnectionBar(vm: StudioViewModel) {
    val state = stringResource(
        when (vm.connection) {
            Connection.DISCONNECTED -> R.string.state_disconnected
            Connection.CONNECTING -> R.string.state_connecting
            Connection.CONNECTED -> R.string.state_connected
            Connection.SIMULATED -> R.string.state_simulated
        }
    )
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f).widthIn(min = 260.dp)) {
            Text(state, style = MaterialTheme.typography.titleLarge)
            Text(vm.selectedDevice?.let {
                if (vm.usesNetwork) stringResource(R.string.bar_device_network, it.name, it.slaveId, vm.settings.networkHost, vm.settings.networkPort.toString())
                else stringResource(R.string.bar_device, it.name, it.slaveId, it.baudRate)
            } ?: stringResource(R.string.error_no_device))
        }
        if (vm.busy) BigButton(stringResource(R.string.stop), vm::stop, danger = true)
        if (vm.isConnected) {
            BigOutlinedButton(stringResource(R.string.disconnect), vm::disconnect)
        } else {
            val ready = vm.connection == Connection.DISCONNECTED
            BigOutlinedButton(stringResource(R.string.connect_simulation), { vm.connect(true) }, enabled = ready)
            BigButton(stringResource(R.string.connect), { vm.connect(false) }, enabled = ready)
        }
    }
}

@Composable
private fun MessageBar(message: UiText, onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        RoundedCornerShape(12.dp),
        color = if (message.isError) colors.errorContainer else colors.primaryContainer,
        contentColor = if (message.isError) colors.onErrorContainer else colors.onPrimaryContainer
    ) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(message.id, *message.args), Modifier.weight(1f).padding(vertical = 8.dp))
            TextButton(onClose, Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.close), color = LocalContentColor.current) }
        }
    }
}

@Composable
private fun KeepScreenOn(on: Boolean) {
    val window = (LocalContext.current as Activity).window
    DisposableEffect(on) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}
