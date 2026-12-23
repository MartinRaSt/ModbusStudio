// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/AppSettings.kt
package cz.radvansky.modbusstudio.storage

import android.content.Context
import androidx.core.content.edit

enum class TextSize(val scale: Float) { LARGE(1f), LARGER(1.2f), LARGEST(1.45f) }
enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val textSize: TextSize = TextSize.LARGE,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val recordToFile: Boolean = true,
    /** Tree URI of the folder for exports, chosen by the user. */
    val exportFolder: String? = null
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load() = AppSettings(
        textSize = TextSize.entries.find { it.name == prefs.getString("textSize", null) } ?: TextSize.LARGE,
        theme = ThemeMode.entries.find { it.name == prefs.getString("theme", null) } ?: ThemeMode.SYSTEM,
        recordToFile = prefs.getBoolean("recordToFile", true),
        exportFolder = prefs.getString("exportFolder", null)
    )

    fun save(s: AppSettings) = prefs.edit {
        putString("textSize", s.textSize.name)
        putString("theme", s.theme.name)
        putBoolean("recordToFile", s.recordToFile)
        putString("exportFolder", s.exportFolder)
    }
}
