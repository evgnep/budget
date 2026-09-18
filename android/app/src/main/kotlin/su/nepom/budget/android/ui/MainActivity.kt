package su.nepom.budget.android.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

private sealed interface Screen {
    data object Main : Screen
    data object Settings : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                Surface {
                    var screen by remember { mutableStateOf<Screen>(Screen.Main) }
                    when (screen) {
                        Screen.Main -> MainScreen(onSettingsClick = { screen = Screen.Settings })
                        Screen.Settings -> SettingsScreen(onBack = { screen = Screen.Main })
                    }
                }
            }
        }
    }
}
