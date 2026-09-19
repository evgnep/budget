package su.nepom.budget.android.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import su.nepom.budget.android.containerAsStateWithLifecycle
import su.nepom.budget.android.dashboard.DashboardsScreen
import su.nepom.budget.android.settings.SettingsScreen

private sealed interface Screen {
  data object Dashboards : Screen
  data object Settings : Screen
}

@Composable
fun MainScreen(
  containerReady: Boolean = containerAsStateWithLifecycle != null,
  settingsValid: Boolean =
    containerAsStateWithLifecycle?.mainSettingsRepository?.settings?.isValid == true

) {
  MaterialTheme {
    Surface {
      if (!containerReady) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          CircularProgressIndicator(
            modifier = Modifier.size(160.dp),
            strokeWidth = 6.dp
          )
        }
      } else {
        var screen by remember { mutableStateOf<Screen>(Screen.Dashboards) }
        if (!settingsValid) screen = Screen.Settings
        when (screen) {
          Screen.Dashboards -> DashboardsScreen(
            onSettingsClick = { screen = Screen.Settings })

          Screen.Settings -> SettingsScreen(onBack = { screen = Screen.Dashboards })
        }
      }
    }
  }
}

@Preview
@Composable
private fun MainScreenPreview() {
  MainScreen(
    containerReady = true,
    settingsValid = true
  )
}