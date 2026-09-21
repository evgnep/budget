package su.nepom.budget.android.main

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import su.nepom.budget.android.di.AppReadiness
import su.nepom.budget.android.eventstore.EventStoreInteractor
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
  val notifications = rememberNotificationEntries(viewModel.eventStoreInteractor)
  Scaffold(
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
          screenState = screenState as MutableState<Screen.MainPanel>,
          onSettingsClick = { screen = Screen.Settings },
          notifications = notifications,
        )

        Screen.Settings -> {
          SettingsScreen(onBack = { screen = MainPanels.DASHBOARDS })
          NotificationsOverlay(
            entries = notifications,
            modifier = Modifier.align(Alignment.BottomCenter),
          )
        }
      }
      // Block user input during sync instead of unmounting the screen, so tab/scroll state survives.
      if (syncNow) {
        SyncBlockingOverlay()
      }
    }
  }
}

private data class NotificationEntry(val id: Long, val text: String)

// SnackbarHostState only shows one snackbar at a time. Notifications can arrive
// while a previous one is still visible, so we stack them ourselves.
@Composable
private fun rememberNotificationEntries(
  interactor: EventStoreInteractor,
): SnapshotStateList<NotificationEntry> {
  val entries = remember { mutableStateListOf<NotificationEntry>() }
  val nextId = remember { mutableLongStateOf(0L) }
  LaunchedEffect(interactor) {
    interactor.notifications.collect { notification ->
      entries.add(NotificationEntry(nextId.longValue++, formatNotification(notification)))
    }
  }
  return entries
}

@Composable
private fun NotificationsOverlay(
  entries: SnapshotStateList<NotificationEntry>,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier
      .fillMaxWidth()
      .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    entries.forEach { entry ->
      key(entry.id) {
        LaunchedEffect(entry.id) {
          delay(4000)
          entries.remove(entry)
        }
        Snackbar { Text(entry.text) }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScaffold(
  viewModel: MainViewModel,
  screenState: MutableState<Screen.MainPanel>,
  onSettingsClick: () -> Unit,
  notifications: SnapshotStateList<NotificationEntry>,
) {
  var screen by screenState
  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text(screen.label) },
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
        MainPanels.entries.forEach { tab ->
          NavigationBarItem(
            selected = screen == tab,
            onClick = { screen = tab },
            icon = { Icon(tab.icon, contentDescription = tab.label) },
            label = { Text(tab.label) },
          )
        }
      }
    },
  ) { padding ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
    ) {
      Surface(modifier = Modifier.fillMaxSize()) {
        screen.compose()
      }
      NotificationsOverlay(
        entries = notifications,
        modifier = Modifier.align(Alignment.BottomCenter),
      )
    }
  }
}
