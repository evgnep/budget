package su.nepom.budget.android.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import su.nepom.budget.android.model.SettingsViewModel
import su.nepom.budget.android.model.rememberSettingsState

private sealed interface Screen {
    data object Dashboards : Screen
    data object Settings : Screen
}

@Composable
fun MainScreen() {
    MaterialTheme {
        Surface {
            var screen by remember { mutableStateOf<Screen>(Screen.Dashboards) }
            ActivateSettingsScreenIfInvalidSettings { screen = Screen.Settings }
            when (screen) {
                Screen.Dashboards -> DashboardsScreen(
                    onSettingsClick = { screen = Screen.Settings })

                Screen.Settings -> SettingsScreen(onBack = { screen = Screen.Dashboards })
            }
        }
    }
}

@Composable
private fun ActivateSettingsScreenIfInvalidSettings(activate: () -> Unit) {
    val ready by viewModel<SettingsViewModel>().ready.collectAsStateWithLifecycle()
    val settingsState = rememberSettingsState()
    LaunchedEffect(ready) {
        if (ready && !settingsState.isValid()) activate()
    }
}