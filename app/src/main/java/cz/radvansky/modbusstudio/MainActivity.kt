// File: ModbusStudio/app/src/main/java/cz/radvansky/modbusstudio/MainActivity.kt
package cz.radvansky.modbusstudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import cz.radvansky.modbusstudio.ui.StudioScreen
import cz.radvansky.modbusstudio.ui.StudioTheme
import cz.radvansky.modbusstudio.ui.StudioViewModel

class MainActivity : ComponentActivity() {
    private val vm: StudioViewModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { StudioTheme(vm.settings) { StudioScreen(vm) } }
    }

    // Android may freeze the app in the background and resume writing to the device much later
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.stop()
    }
}
