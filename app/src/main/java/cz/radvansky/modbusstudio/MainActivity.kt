// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/MainActivity.kt
package cz.radvansky.modbusstudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import cz.radvansky.modbusstudio.ui.StudioScreen
import cz.radvansky.modbusstudio.ui.StudioViewModel

class MainActivity : ComponentActivity() {
    private val vm: StudioViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { StudioScreen(vm) } }
    }
}