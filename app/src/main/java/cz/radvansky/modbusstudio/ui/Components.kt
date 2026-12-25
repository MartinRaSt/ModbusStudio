// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/ui/Components.kt
package cz.radvansky.modbusstudio.ui

import java.io.File
import androidx.compose.ui.platform.LocalContext
import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import cz.radvansky.modbusstudio.R
import cz.radvansky.modbusstudio.storage.AppSettings
import cz.radvansky.modbusstudio.storage.ThemeMode

private val LightColors = lightColorScheme(
    primary = Color(0xFF004A8F), onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE3FA), onPrimaryContainer = Color(0xFF001C38),
    secondaryContainer = Color(0xFFCFE3FA), onSecondaryContainer = Color(0xFF001C38),
    background = Color.White, onBackground = Color(0xFF101418),
    surface = Color.White, onSurface = Color(0xFF101418),
    surfaceVariant = Color(0xFFEDF1F5), onSurfaceVariant = Color(0xFF2B3238), surfaceContainerHighest = Color(0xFFEDF1F5), surfaceContainer = Color(0xFFEDF1F5), surfaceContainerHigh = Color.White,
    outline = Color(0xFF4A545C), error = Color(0xFFA80710), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9CCBFF), onPrimary = Color(0xFF00274D),
    primaryContainer = Color(0xFF0B4478), onPrimaryContainer = Color.White,
    secondaryContainer = Color(0xFF0B4478), onSecondaryContainer = Color.White,
    background = Color(0xFF0E1216), onBackground = Color.White,
    surface = Color(0xFF0E1216), onSurface = Color.White,
    surfaceVariant = Color(0xFF232A30), onSurfaceVariant = Color(0xFFE6ECF1), surfaceContainerHighest = Color(0xFF232A30), surfaceContainer = Color(0xFF232A30), surfaceContainerHigh = Color(0xFF232A30),
    outline = Color(0xFFB4BEC7), error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF7A0710), onErrorContainer = Color.White
)

private fun style(size: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(fontSize = size.sp, lineHeight = (size * 1.35).sp, fontWeight = weight)

private val LargeType = Typography(
    headlineMedium = style(28, FontWeight.Bold), titleLarge = style(24, FontWeight.Bold), titleMedium = style(22, FontWeight.SemiBold),
    bodyLarge = style(20), bodyMedium = style(20), bodySmall = style(18),
    labelLarge = style(20, FontWeight.SemiBold), labelMedium = style(18, FontWeight.SemiBold), labelSmall = style(18)
)

@Composable
fun StudioTheme(settings: AppSettings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val view = LocalView.current
    SideEffect { WindowCompat.getInsetsController((view.context as Activity).window, view).isAppearanceLightStatusBars = !dark }
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * settings.textSize.scale)) {
        MaterialTheme(if (dark) DarkColors else LightColors, typography = LargeType) {
            Surface(color = MaterialTheme.colorScheme.background, content = content)
        }
    }
}

private val ButtonShape = RoundedCornerShape(12.dp)

@Composable
fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false) {
    val colors = if (danger) ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors()
    Button(onClick, modifier.heightIn(min = 64.dp), enabled, ButtonShape, colors) { Text(text) }
}

@Composable
fun BigOutlinedButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(onClick, modifier.heightIn(min = 64.dp), enabled, ButtonShape) { Text(text) }
}

/** Label above the field, so it stays large and visible while typing. */
@Composable
fun BigField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    numeric: Boolean = false,
    singleLine: Boolean = true,
    error: String? = null,
    minLines: Int = if (singleLine) 1 else 3
) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        OutlinedTextField(
            value, onValueChange, Modifier.fillMaxWidth().heightIn(min = 64.dp),
            singleLine = singleLine, isError = error != null, minLines = minLines,
            keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text, autoCorrectEnabled = false)
        )
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
    }
}

/** One choice of a few, all visible. The selected one also has a mark, not only a colour. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Choice(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((value, text) in options) {
                Row(
                    Modifier.heightIn(min = 56.dp).selectable(value == selected, role = Role.RadioButton) { onSelect(value) }.padding(end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(value == selected, null, Modifier.padding(8.dp))
                    Text(text)
                }
            }
        }
    }
}

/** One choice of many. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Dropdown(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelLarge)
        ExposedDropdownMenuBox(open, { open = it }) {
            OutlinedTextField(
                options.first { it.first == selected }.second, {}, Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                readOnly = true, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) }
            )
            ExposedDropdownMenu(open, { open = false }) {
                for ((value, text) in options) {
                    DropdownMenuItem({ Text(text, style = MaterialTheme.typography.bodyLarge) }, { open = false; onSelect(value) }, Modifier.heightIn(min = 60.dp))
                }
            }
        }
    }
}

@Composable
fun BigSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.heightIn(min = 64.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically
    ) {
        Switch(checked, null)
        Text(label, Modifier.weight(1f, fill = false))
    }
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

/** How to e-mail is chosen once in the settings. */
@Composable
fun SendButtons(vm: StudioViewModel, file: File?, subject: String) {
    val activity = LocalContext.current as? Activity
    BigOutlinedButton(stringResource(R.string.mail_send), { if (activity != null && file != null) vm.mailFile(activity, file, subject) }, enabled = file != null && vm.message?.id != R.string.message_sending)
    BigOutlinedButton(stringResource(R.string.share), { if (activity != null && file != null) vm.shareFile(activity, file, subject) }, enabled = file != null)
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { BigButton(confirm, { onDismiss(); onConfirm() }, danger = true) },
        dismissButton = { BigOutlinedButton(stringResource(R.string.cancel), onDismiss) }
    )
}
