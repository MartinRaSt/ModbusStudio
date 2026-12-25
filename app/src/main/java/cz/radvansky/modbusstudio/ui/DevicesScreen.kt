// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/DevicesScreen.kt
package cz.radvansky.modbusstudio.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.model.Attachment
import cz.radvansky.modbusstudio.model.DeviceProfile
import cz.radvansky.modbusstudio.model.WordOrder
import cz.radvansky.modbusstudio.protocol.ANY_ADDRESS
import cz.radvansky.modbusstudio.protocol.BROADCAST
import cz.radvansky.modbusstudio.protocol.SLAVE_IDS
import java.util.UUID

private val BAUD_RATES = listOf(1200, 2400, 4800, 9600, 19200, 38400, 57600, 115200, 128000, 230400, 250000, 256000, 460800, 500000, 576000, 921600, 1000000)
private const val OWN_BAUD = 0

@StringRes
private fun parityName(parity: Int): Int = when (parity) {
    0 -> R.string.device_parity_none
    1 -> R.string.device_parity_odd
    2 -> R.string.device_parity_even
    else -> R.string.device_parity_unknown
}

@StringRes
private fun wordOrderName(order: WordOrder): Int = when (order) {
    WordOrder.ABCD -> R.string.device_order_abcd
    WordOrder.CDAB -> R.string.device_order_cdab
    WordOrder.BADC -> R.string.device_order_badc
    WordOrder.DCBA -> R.string.device_order_dcba
}

internal fun numberIn(text: String, range: IntRange): Int? = text.trim().toIntOrNull()?.takeIf { it in range }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DevicesScreen(vm: StudioViewModel, onLogs: (deviceId: String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var editId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var photosId by rememberSaveable { mutableStateOf<String?>(null) }
    var documentsId by rememberSaveable { mutableStateOf<String?>(null) }

    if (editing) return DeviceEditor(vm, vm.devices.find { it.id == editId }) { editing = false }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowFields {
                    BigButton(stringResource(R.string.device_add), { editId = null; editing = true })
                    BigOutlinedButton(stringResource(R.string.test_button), { vm.testDevice() }, enabled = vm.isConnected && !vm.busy)
                    BigOutlinedButton(stringResource(R.string.scan_button), { vm.scan() }, enabled = vm.isConnected && !vm.busy)
                }
                Text(stringResource(if (vm.busy) R.string.device_busy else if (vm.devices.isEmpty()) R.string.device_empty else R.string.device_hint))
            }
        }
        if (vm.scanAddress != null || vm.scanFound.isNotEmpty()) item {
            Section(stringResource(R.string.scan_title)) {
                vm.scanAddress?.let { Text(stringResource(R.string.scan_progress, it)) }
                for (address in vm.scanFound) {
                    val known = vm.devices.find { it.slaveId == address }
                    if (known != null) Text(stringResource(R.string.scan_known, address, known.name))
                    else {
                        val name = stringResource(R.string.scan_name, address)
                        BigButton(stringResource(R.string.scan_add, address), {
                            // Speed and parity are those the device has just answered with
                            vm.selectedDevice?.let { vm.saveDevice(it.copy(id = UUID.randomUUID().toString(), slaveId = address, name = name, note = "", attachments = emptyList())) }
                        }, enabled = !vm.busy)
                    }
                }
            }
        }
        items(vm.devices, key = { it.id }) { d ->
            DeviceCard(vm, d, onPhotos = { photosId = d.id }, onDocuments = { documentsId = d.id }, onLogs = { onLogs(d.id) }, onEdit = { editId = d.id; editing = true }, onDelete = { deleteId = d.id })
        }
    }
    vm.devices.find { it.id == photosId && it.photos.isNotEmpty() }?.let { d -> PhotosViewer(d.name, d.photos, vm.repo.attachments) { photosId = null } }
    vm.devices.find { it.id == documentsId && it.documents.isNotEmpty() }?.let { d -> DocumentsViewer(d.name, d.documents, vm.repo.attachments) { documentsId = null } }
    vm.devices.find { it.id == deleteId }?.let { d ->
        ConfirmDialog(
            stringResource(R.string.device_delete_title),
            stringResource(R.string.device_delete_text, d.name, vm.macros.count { it.deviceId == d.id }),
            stringResource(R.string.delete), { vm.deleteDevice(d.id) }, { deleteId = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceCard(vm: StudioViewModel, d: DeviceProfile, onPhotos: () -> Unit, onDocuments: () -> Unit, onLogs: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val selected = d.id == vm.selectedDeviceId
    val frame = if (selected) Modifier.border(4.dp, MaterialTheme.colorScheme.primary, CardDefaults.shape) else Modifier
    Section(d.name, frame.clip(CardDefaults.shape).selectable(selected, enabled = !vm.busy, role = Role.RadioButton) { vm.selectDevice(d.id) }) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            d.photos.firstOrNull()?.let { first ->
                Column {
                    Thumbnail(vm.repo.attachments.file(first.file), Modifier.size(140.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onPhotos))
                    if (d.photos.size > 1) Text(stringResource(R.string.photo_count, d.photos.size))
                }
            }
            Column(Modifier.weight(1f), Arrangement.spacedBy(12.dp)) {
                if (selected) Text(stringResource(R.string.device_selected), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.device_summary, d.slaveId, d.baudRate, stringResource(parityName(d.parity)), d.stopBits))
                Text(stringResource(R.string.device_summary_order, stringResource(wordOrderName(d.wordOrder))))
                if (d.note.isNotBlank()) Text(d.note)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (d.documents.isNotEmpty()) BigOutlinedButton(stringResource(R.string.document_open, d.documents.size), onDocuments)
            val logs = vm.logs.count { it.deviceId == d.id }
            if (logs > 0) BigOutlinedButton(stringResource(R.string.logs_count, logs), onLogs)
            BigOutlinedButton(stringResource(R.string.edit), onEdit, enabled = !vm.busy)
            BigOutlinedButton(stringResource(R.string.delete), onDelete, enabled = !vm.busy)
        }
    }
}

private val attachmentsSaver = listSaver<List<Attachment>, String>({ list -> list.flatMap { listOf(it.file, it.note) } }, { saved -> saved.chunked(2) { Attachment(it[0], it[1]) } })

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceEditor(vm: StudioViewModel, device: DeviceProfile?, onClose: () -> Unit) {
    val start = remember { device ?: DeviceProfile(id = UUID.randomUUID().toString(), slaveId = 0, name = "") }
    var name by rememberSaveable { mutableStateOf(start.name) }
    // No address is offered for a new device, the user has to enter the real one
    var address by rememberSaveable { mutableStateOf(device?.slaveId?.toString() ?: "") }
    var baud by rememberSaveable { mutableIntStateOf(if (start.baudRate in BAUD_RATES) start.baudRate else OWN_BAUD) }
    var ownBaud by rememberSaveable { mutableStateOf(start.baudRate.toString()) }
    var parity by rememberSaveable { mutableIntStateOf(start.parity) }
    var stopBits by rememberSaveable { mutableIntStateOf(start.stopBits) }
    var wordOrder by rememberSaveable { mutableStateOf(start.wordOrder) }
    var timeout by rememberSaveable { mutableStateOf(start.timeoutMs.toString()) }
    var retries by rememberSaveable { mutableStateOf(start.retries.toString()) }
    var ignoreEcho by rememberSaveable { mutableStateOf(start.ignoreEcho) }
    var note by rememberSaveable { mutableStateOf(start.note) }
    var attachments by rememberSaveable(stateSaver = attachmentsSaver) { mutableStateOf(start.attachments) }
    var adding by remember { mutableStateOf(false) }
    var saveTried by rememberSaveable { mutableStateOf(false) }

    val addressValue = numberIn(address, SLAVE_IDS)
    val baudValue = if (baud == OWN_BAUD) numberIn(ownBaud, 300..1_000_000) else baud
    val timeoutValue = numberIn(timeout, 50..60_000)
    val retriesValue = numberIn(retries, 0..10)

    // Null while anything is wrong; the messages are next to the fields
    val edited = if (name.isBlank() || addressValue == null || baudValue == null || parity !in 0..2 || stopBits !in 1..2 ||
        timeoutValue == null || retriesValue == null
    ) null else DeviceProfile(
        id = start.id, slaveId = addressValue, name = name.trim(), baudRate = baudValue, parity = parity, stopBits = stopBits,
        wordOrder = wordOrder, note = note.trim(), timeoutMs = timeoutValue, retries = retriesValue, ignoreEcho = ignoreEcho,
        attachments = attachments.map { it.copy(note = it.note.trim()) }
    )

    BackHandler(onBack = onClose)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Section(stringResource(if (device == null) R.string.device_add else R.string.device_edit_title)) {
            BigField(
                stringResource(R.string.device_name), name, { name = it },
                error = if (saveTried && name.isBlank()) stringResource(R.string.device_error_name) else null
            )
            BigField(
                stringResource(R.string.device_address), address, { address = it }, numeric = true,
                error = if (addressValue == null && (saveTried || address.isNotEmpty())) stringResource(R.string.device_error_address) else null
            )
            when (addressValue) {
                BROADCAST -> Text(stringResource(R.string.device_address_all))
                ANY_ADDRESS -> Text(stringResource(R.string.device_address_any))
                in 248..255 -> Text(stringResource(R.string.device_address_reserved))
                else -> Text(stringResource(R.string.device_address_help))
            }
            Choice(
                stringResource(R.string.device_baud),
                BAUD_RATES.map { it to it.toString() } + (OWN_BAUD to stringResource(R.string.device_baud_own)), baud, { baud = it }
            )
            if (baud == OWN_BAUD) BigField(
                stringResource(R.string.device_baud_own_label), ownBaud, { ownBaud = it }, numeric = true,
                error = if (baudValue == null) stringResource(R.string.device_error_baud) else null
            )
            Choice(stringResource(R.string.device_parity), (0..2).map { it to stringResource(parityName(it)) }, parity, { parity = it })
            if (parity !in 0..2) ErrorText(R.string.device_error_choice)
            Choice(stringResource(R.string.device_stop_bits), listOf(1 to "1", 2 to "2"), stopBits, { stopBits = it })
            if (stopBits !in 1..2) ErrorText(R.string.device_error_choice)
            Choice(stringResource(R.string.device_order), WordOrder.entries.map { it to stringResource(wordOrderName(it)) }, wordOrder, { wordOrder = it })
            Text(stringResource(R.string.device_order_help))
            BigField(
                stringResource(R.string.device_timeout), timeout, { timeout = it }, numeric = true,
                error = if (timeoutValue == null) stringResource(R.string.device_error_timeout) else null
            )
            BigField(
                stringResource(R.string.device_retries), retries, { retries = it }, numeric = true,
                error = if (retriesValue == null) stringResource(R.string.device_error_retries) else null
            )
            BigSwitch(stringResource(R.string.device_echo), ignoreEcho, { ignoreEcho = it })
            BigField(stringResource(R.string.device_note), note, { note = it }, singleLine = false)
            AttachmentFields(vm, attachments, adding, { adding = it }) { change -> attachments = change(attachments) }
            if (saveTried && edited == null) ErrorText(R.string.device_error_save)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BigButton(stringResource(R.string.save), {
                    saveTried = true
                    if (edited != null) { vm.saveDevice(edited); onClose() }
                }, enabled = !adding && (device == null || !vm.busy))
                BigOutlinedButton(stringResource(R.string.cancel), onClose)
            }
        }
    }
}

@Composable
private fun ErrorText(@StringRes id: Int) = Text(stringResource(id), color = MaterialTheme.colorScheme.error)
