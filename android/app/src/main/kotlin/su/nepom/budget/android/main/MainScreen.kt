package su.nepom.budget.android.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import su.nepom.budget.android.account.AccountsPanel
import su.nepom.budget.android.addtransaction.AddTransactionSheet
import su.nepom.budget.android.dashboard.DashboardsPanel
import su.nepom.budget.android.eventstore.EventStoreInteractor
import su.nepom.budget.android.operations.OperationsPanel

private sealed interface MainPanel {
  val label: String
  val icon: ImageVector
  val compose: @Composable () -> Unit
}


private enum class MainPanels : MainPanel {
  DASHBOARDS {
    override val label = "Дашборд"
    override val icon = Icons.Filled.Home
    override val compose: @Composable () -> Unit = { DashboardsPanel() }
  },
  ACCOUNTS {
    override val label = "Счета"
    override val icon = Icons.AutoMirrored.Filled.List
    override val compose: @Composable () -> Unit = { AccountsPanel() }
  },
  OPERATIONS {
    override val label = "Операции"
    override val icon = Icons.Filled.Menu
    override val compose: @Composable (() -> Unit) = { OperationsPanel() }
  },
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
  onSettingsClick: () -> Unit,
  eventStoreInteractor: EventStoreInteractor = koinInject(),
  mainViewModel: MainViewModel = koinViewModel(),
) {
  var screen by rememberSaveable { mutableStateOf(MainPanels.DASHBOARDS) }
  val saveableStateHolder = rememberSaveableStateHolder()
  var showAddTransaction by rememberSaveable { mutableStateOf(false) }

  Scaffold(
    floatingActionButton = {
      FloatingActionButton(onClick = { showAddTransaction = true }) {
        Icon(Icons.Filled.Add, contentDescription = "Новая операция")
      }
    },
    topBar = {
      TopAppBar(
        title = { Text(screen.label) },
        actions = {
          IconButton(onClick = eventStoreInteractor::syncNow) {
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
        saveableStateHolder.SaveableStateProvider(screen) {
          screen.compose()
        }
      }
      NotificationsOverlay(
        entries = mainViewModel.entries,
        modifier = Modifier.align(Alignment.BottomCenter),
      )
    }
  }

  if (showAddTransaction) {
    // skipPartiallyExpanded: open at full height right away, so all form fields fit without an
    // extra drag-up gesture from the user.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = { showAddTransaction = false }, sheetState = sheetState) {
      AddTransactionSheet(
        onCancel = { showAddTransaction = false },
        onSaved = { showAddTransaction = false },
        modifier = Modifier.fillMaxSize(),
      )
    }
  }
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
