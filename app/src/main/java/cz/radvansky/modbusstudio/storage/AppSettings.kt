// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/storage/AppSettings.kt
package cz.radvansky.modbusstudio.storage

import android.content.Context
import androidx.core.content.edit

/** The texts are made for LARGE, 20 sp; SYSTEM is the usual 16 sp of other apps. All follow the text size of the tablet. */
enum class TextSize(val scale: Float) { SYSTEM(0.8f), LARGE(1f), LARGER(1.2f), LARGEST(1.45f) }
enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val textSize: TextSize = TextSize.LARGE,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val recordToFile: Boolean = true,
    /** Tree URI of the folder for exports, chosen by the user. */
    val exportFolder: String? = null,
    /** Modbus TCP instead of the USB converter. One for the whole app, so devices cannot be mixed up between networks. */
    val network: Boolean = false,
    val networkHost: String = "",
    /** 0 when what the user typed is not a port. */
    val networkPort: Int = 502
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load() = AppSettings(
        textSize = TextSize.entries.find { it.name == prefs.getString("textSize", null) } ?: TextSize.LARGE,
        theme = ThemeMode.entries.find { it.name == prefs.getString("theme", null) } ?: ThemeMode.SYSTEM,
        recordToFile = prefs.getBoolean("recordToFile", true),
        exportFolder = prefs.getString("exportFolder", null),
        network = prefs.getBoolean("network", false),
        networkHost = prefs.getString("networkHost", null) ?: "",
        networkPort = prefs.getInt("networkPort", 502)
    )

    fun save(s: AppSettings) = prefs.edit {
        putString("textSize", s.textSize.name)
        putString("theme", s.theme.name)
        putBoolean("recordToFile", s.recordToFile)
        putString("exportFolder", s.exportFolder)
        putBoolean("network", s.network)
        putString("networkHost", s.networkHost)
        putInt("networkPort", s.networkPort)
    }
}
