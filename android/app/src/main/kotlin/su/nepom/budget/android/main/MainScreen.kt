package su.nepom.budget.android.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import su.nepom.budget.android.di.AppReadiness
import su.nepom.budget.android.eventstore.formatNotification
import su.nepom.budget.android.settings.SettingsScreen
import su.nepom.budget.android.util.bindAsMutableStateWithLifecycle

@Composable
fun MainScreen(readiness: AppReadiness = koinInject()) {
  val ready by readiness.ready.collectAsStateWithLifecycle()

  MaterialTheme {
    Surface(modifier = Modifier.fillMaxSize()) {
      if (!ready) {
        LoadingIndicator()
      } else {
        MainScreenContent()
      }
    }
  }
}

@Composable
private fun MainScreenContent(
  viewModel: MainViewModel = koinViewModel(),
) {
  val settings by viewModel.settingsRepository.settings.collectAsStateWithLifecycle()
  val screenState = viewModel.screen.bindAsMutableStateWithLifecycle()
  val syncNow by viewModel.eventStoreInteractor.syncState.collectAsStateWithLifecycle()
  val currentSettings = settings
  if (currentSettings == null) {
    LoadingIndicator()
    return
  }
  val snackbarHostState = remember { SnackbarHostState() }
  LaunchedEffect(viewModel.eventStoreInteractor) {
    viewModel.eventStoreInteractor.notifications.collect { notification ->
      snackbarHostState.showSnackbar(formatNotification(notification))
    }
  }
  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
  ) { padding ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
    ) {
      var screen by screenState
      if (!currentSettings.isValid) screen = Screen.Settings
      when (screen) {
        is Screen.MainPanel -> MainScaffold(
          viewModel,
          onSettingsClick = { screen = Screen.Settings },
        )

        Screen.Settings -> SettingsScreen(onBack = { screen = MainPanels.DASHBOARDS })
      }
      // Block user input during sync instead of unmounting the screen, so tab/scroll state survives.
      if (syncNow) {
        SyncBlockingOverlay()
      }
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

@Composable
private fun SyncBlockingOverlay() {
  Box(
    modifier = Modifier
      .fillMaxSize()
      .background(Color.Black.copy(alpha = 0.3f))
      .pointerInput(Unit) {
        awaitPointerEventScope {
          while (true) {
            awaitPointerEvent().changes.forEach { it.consume() }
          }
        }
      },
    contentAlignment = Alignment.Center,
  ) {
    LoadingIndicator()
  }
}

/*private val bottomTabs = listOf(
  BottomTab("Счета", Icons.AutoMirrored.Filled.List),
  BottomTab("Операции", Icons.Filled.Menu),
)*/

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(
  viewModel: MainViewModel,
  onSettingsClick: () -> Unit,
) {
  var selectedTab by remember { mutableIntStateOf(0) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Бюджет") },
        actions = {
          IconButton(onClick = viewModel.eventStoreInteractor::syncNow) {
            Icon(Icons.Filled.Refresh, contentDescription = "Обновить")
          }
          IconButton(onClick = onSettingsClick) {
            Icon(Icons.Filled.Settings, contentDescription = "Настройки")
          }
        },
      )
    },
    bottomBar = {
      NavigationBar {
        MainPanels.entries.forEachIndexed { index, tab ->
          NavigationBarItem(
            selected = selectedTab == index,
            onClick = { selectedTab = index },
            icon = { Icon(tab.icon, contentDescription = tab.label) },
            label = { Text(tab.label) },
          )
        }
      }
    },
  ) { padding ->
    Surface(modifier = Modifier.fillMaxSize().padding(padding)) {
      MainPanels.entries[selectedTab].compose()
    }
  }
}
