package su.nepom.budget.android.main

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import su.nepom.budget.android.operations.OperationsPanel
import su.nepom.budget.android.account.AccountsPanel
import su.nepom.budget.android.dashboard.DashboardsPanel
import su.nepom.budget.android.eventstore.EventStoreInteractor
import su.nepom.budget.android.main.Screen.MainPanel
import su.nepom.budget.android.settings.MainSettingsRepository

sealed interface Screen {

  sealed interface MainPanel : Screen {
    val label: String
    val icon: ImageVector

    val compose: @Composable () -> Unit
  }

  data object Settings : Screen
}

enum class MainPanels : MainPanel {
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

class MainViewModel(
  val eventStoreInteractor: EventStoreInteractor,
  val settingsRepository: MainSettingsRepository,
) : ViewModel() {

  val screen = MutableStateFlow<Screen>(MainPanels.DASHBOARDS)
}