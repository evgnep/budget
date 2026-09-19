package su.nepom.budget.android.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import su.nepom.budget.android.dashboard.DashboardsScreen
import su.nepom.budget.android.settings.MainSettingsRepository
import su.nepom.budget.android.settings.SettingsScreen
import su.nepom.budget.android.util.collectAsMutableStateWithLifecycle

@Composable
fun MainScreen(viewModel: MainViewModel = koinViewModel()) {
  val ready by viewModel.readiness.ready.collectAsStateWithLifecycle()

  MaterialTheme {
    Surface {
      if (!ready) {
        LoadingIndicator()
      } else {
        MainScreenContent(viewModel.screen.collectAsMutableStateWithLifecycle())
      }
    }
  }
}

@Composable
private fun MainScreenContent(
  screenState: MutableState<Screen>,
  settingsRepository: MainSettingsRepository = koinInject()
) {
  val settings by settingsRepository.settings.collectAsStateWithLifecycle()
  val currentSettings = settings
  if (currentSettings == null) {
    LoadingIndicator()
  } else {
    var screen by screenState
    if (!currentSettings.isValid) screen = Screen.Settings
    when (screen) {
      Screen.Dashboards -> DashboardsScreen(
        onSettingsClick = { screen = Screen.Settings })

      Screen.Settings -> SettingsScreen(onBack = { screen = Screen.Dashboards })
    }
  }
}

@Composable
private fun LoadingIndicator() {
  Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    CircularProgressIndicator(
      modifier = Modifier.size(160.dp),
      strokeWidth = 6.dp
    )
  }
}
