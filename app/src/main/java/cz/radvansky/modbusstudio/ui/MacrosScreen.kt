// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/MacrosScreen.kt
package cz.radvansky.modbusstudio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.macro.ExtendedMacroRunner
import cz.radvansky.modbusstudio.model.MacroDefinition

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MacrosScreen(vm: StudioViewModel) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmRun by remember { mutableStateOf<MacroDefinition?>(null) }
    var confirmDelete by remember { mutableStateOf<MacroDefinition?>(null) }

    if (editing) return MacroEditor(vm, vm.macros.find { it.id == editId }) { editing = false }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { BigButton(stringResource(R.string.macro_add), { editId = null; editing = true }) }
        if (vm.macroOutput.isNotEmpty()) item {
            Section(stringResource(R.string.macro_output)) { for (line in vm.macroOutput) Text(line) }
        }
        items(vm.macros.filter { it.deviceId == null || it.deviceId == vm.selectedDeviceId }, key = { it.id }) { m ->
            Section(m.name) {
                Text(stringResource(if (m.deviceId == null) R.string.macro_global else R.string.macro_device))
                Text(m.script, fontFamily = FontFamily.Monospace)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    BigButton(stringResource(R.string.macro_run), { if (ExtendedMacroRunner.writes(m.script)) confirmRun = m else vm.runMacro(m) }, enabled = vm.isConnected && !vm.busy)
                    BigOutlinedButton(stringResource(R.string.edit), { editId = m.id; editing = true }, enabled = !vm.busy)
                    BigOutlinedButton(stringResource(R.string.delete), { confirmDelete = m }, enabled = !vm.busy)
                }
            }
        }
    }
    confirmRun?.let { m ->
        ConfirmDialog(stringResource(R.string.confirm_write_title), stringResource(R.string.confirm_macro_text, m.name), stringResource(R.string.macro_run), { vm.runMacro(m) }, { confirmRun = null })
    }
    confirmDelete?.let { m ->
        ConfirmDialog(stringResource(R.string.macro_delete_title), m.name, stringResource(R.string.delete), { vm.deleteMacro(m.id) }, { confirmDelete = null })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MacroEditor(vm: StudioViewModel, macro: MacroDefinition?, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(macro?.name ?: "") }
    var script by rememberSaveable { mutableStateOf(macro?.script ?: "") }
    var deviceOnly by rememberSaveable { mutableStateOf(macro == null || macro.deviceId != null) }
    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Section(stringResource(if (macro == null) R.string.macro_add else R.string.macro_edit)) {
            BigField(stringResource(R.string.macro_name), name, { name = it })
            BigField(stringResource(R.string.macro_script), script, { script = it }, singleLine = false)
            Text(stringResource(R.string.macro_help))
            BigSwitch(stringResource(R.string.macro_device_only, vm.selectedDevice?.name ?: ""), deviceOnly, { deviceOnly = it })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BigButton(stringResource(R.string.save), { vm.saveMacro(macro?.id, name.trim(), deviceOnly, script); onClose() }, enabled = name.isNotBlank() && script.isNotBlank())
                BigOutlinedButton(stringResource(R.string.cancel), onClose)
            }
        }
    }
}
