// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/StudioScreen.kt
package cz.radvansky.modbusstudio.ui

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cz.radvansky.modbusstudio.mail.MailExporter
import cz.radvansky.modbusstudio.model.WordOrder

@Composable
fun StudioScreen(vm: StudioViewModel) {
    val activity = LocalContext.current as Activity
    var tab by remember { mutableIntStateOf(0) }
    var useSmtp by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Devices & Macros", "Terminal", "Logs & Mail").forEachIndexed { idx, title ->
                FilterChip(selected = tab == idx, onClick = { tab = idx }, label = { Text(title) })
            }
            Spacer(Modifier.weight(1f))
            Text(vm.status, style = MaterialTheme.typography.bodySmall)
        }

        when (tab) {
            0 -> DevicesAndMacrosTab(vm)
            1 -> TerminalTab(vm)
            2 -> LogsAndMailTab(activity, vm, useSmtp) { useSmtp = it }
        }
    }
}

@Composable
private fun DevicesAndMacrosTab(vm: StudioViewModel) {
    var devName by remember { mutableStateOf("") }
    var slaveId by remember { mutableStateOf("5") }
    var baud by remember { mutableStateOf("9600") }
    var macroName by remember { mutableStateOf("") }
    var macroScript by remember { mutableStateOf("READ_COIL 5 4000 16") }
    var deviceOnly by remember { mutableStateOf(true) }

    val visibleMacros = vm.macros.filter { it.deviceId == null || it.deviceId == vm.selectedDeviceId }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(0.4f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Devices", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(devName, { devName = it }, label = { Text("Name") }, modifier = Modifier.weight(1f))
                OutlinedTextField(slaveId, { slaveId = it }, label = { Text("ID") }, modifier = Modifier.width(72.dp))
                OutlinedTextField(baud, { baud = it }, label = { Text("Baud") }, modifier = Modifier.width(105.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(9600, 115200, 500_000, 1_000_000).forEach { p ->
                    AssistChip(onClick = { baud = p.toString() }, label = { Text(if (p >= 1_000_000) "1M" else p.toString()) })
                }
            }
            Button(onClick = {
                if (devName.isNotBlank()) {
                    vm.addDevice(devName, slaveId.toIntOrNull() ?: 1, baud.toIntOrNull() ?: 9600, WordOrder.ABCD)
                    devName = ""
                }
            }) { Text("Add device") }

            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(vm.devices, key = { it.id }) { d ->
                    Card(
                        onClick = { vm.selectedDeviceId = d.id },
                        colors = CardDefaults.cardColors(
                            containerColor = if (d.id == vm.selectedDeviceId) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text(d.name)
                            Text("ID ${d.slaveId} • ${d.baudRate} bps • ${d.wordOrder}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }

        Column(Modifier.weight(0.6f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Macros (global + selected device)", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(macroName, { macroName = it }, label = { Text("Macro name") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(macroScript, { macroScript = it }, label = { Text("Script") }, minLines = 3, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = deviceOnly, onClick = { deviceOnly = !deviceOnly }, label = { Text(if (deviceOnly) "Device only" else "Global") })
                Button(onClick = {
                    if (macroName.isNotBlank()) {
                        vm.saveMacro(null, macroName, deviceOnly, macroScript, true)
                        macroName = ""
                    }
                }) { Text("Save macro") }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(visibleMacros, key = { it.id }) { m ->
                    Card {
                        Column(Modifier.padding(10.dp)) {
                            Text("${m.name} [${if (m.deviceId == null) "GLOBAL" else "DEVICE"}]")
                            Text(m.script, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TerminalTab(vm: StudioViewModel) {
    var rawCmd by remember { mutableStateOf("READ_HR 5 100 1 INT16 CALC x / 100") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Active: ${vm.selectedDevice?.name ?: "none"} @ ${vm.selectedDevice?.baudRate ?: 9600}")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(rawCmd, { rawCmd = it }, modifier = Modifier.weight(1f), label = { Text("Command / expression") })
            Button(onClick = { vm.appendEntry("TX", "CMD", rawCmd, "queued") }) { Text("Queue") }
            OutlinedButton(onClick = { vm.repo.startNewLog() }) { Text("New CSV") }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(vm.entries) { e ->
                Text("${e.timestamp} [${e.direction}/${e.mode}] ${e.payload} ${e.detail}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun LogsAndMailTab(activity: Activity, vm: StudioViewModel, useSmtp: Boolean, onToggleSmtp: (Boolean) -> Unit) {
    var cfg by remember { mutableStateOf(vm.smtp) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !useSmtp, onClick = { onToggleSmtp(false) }, label = { Text("Share client") })
            FilterChip(selected = useSmtp, onClick = { onToggleSmtp(true) }, label = { Text("Direct SMTP") })
            Button(onClick = { vm.sendFile(activity, vm.repo.currentLogFile(), useSmtp, "RS485 Modbus CSV Log") }) { Text("Send CSV") }
            Button(onClick = {
                val shot = MailExporter.captureView(activity, vm.repo.shotsDir, "modbus_ui")
                vm.sendFile(activity, shot, useSmtp, "RS485 Modbus Screenshot")
            }) { Text("Send screenshot") }
        }
        if (useSmtp) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(cfg.host, { cfg = cfg.copy(host = it) }, label = { Text("SMTP host") }, modifier = Modifier.weight(1f))
                OutlinedTextField(cfg.port.toString(), { cfg = cfg.copy(port = it.toIntOrNull() ?: 587) }, label = { Text("Port") }, modifier = Modifier.width(90.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(cfg.username, { cfg = cfg.copy(username = it) }, label = { Text("User") }, modifier = Modifier.weight(1f))
                OutlinedTextField(cfg.password, { cfg = cfg.copy(password = it) }, label = { Text("Password") }, modifier = Modifier.weight(1f))
            }
            OutlinedTextField(cfg.toAddress, { cfg = cfg.copy(toAddress = it) }, label = { Text("To") }, modifier = Modifier.fillMaxWidth())
            Button(onClick = { vm.updateSmtp(cfg) }) { Text("Save SMTP") }
        }
    }
}