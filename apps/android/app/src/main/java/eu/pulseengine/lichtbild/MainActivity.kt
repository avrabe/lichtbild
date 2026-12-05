package eu.pulseengine.lichtbild

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import eu.pulseengine.lichtbild.ui.LichtbildTheme
import eu.pulseengine.lichtbild.ui.MainScreen
import eu.pulseengine.lichtbild.ui.ServersScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = application as LichtbildApp
        setContent {
            LichtbildTheme {
                val signed by app.signed.collectAsState()
                when (val s = signed) {
                    null -> ServersScreen()
                    else -> MainScreen(s)
                }
            }
        }
    }
}
