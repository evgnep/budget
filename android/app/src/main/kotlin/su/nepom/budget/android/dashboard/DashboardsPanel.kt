package su.nepom.budget.android.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import su.nepom.budget.android.account.AccountRepository
import su.nepom.budget.android.exchangerates.ExchangeRatesRepository
import su.nepom.budget.event.isVisible

@Composable
fun DashboardsPanel(
  dashboardRepository: DashboardRepository = koinInject(),
  accountRepository: AccountRepository = koinInject(),
  ratesRepository: ExchangeRatesRepository = koinInject(),
) {
  val dashboards by dashboardRepository.dashboards.list.collectAsStateWithLifecycle()
  val dashboardContentStates = dashboards.map { it.collectAsStateWithLifecycle() }
  val dashboardsToShow by remember(dashboards) {
    derivedStateOf {
      dashboardContentStates.map { it.value }
        .filter { it.isVisible() }
        .sortedBy { it.order }
    }
  }

  if (dashboardsToShow.isEmpty()) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
      Text("Дашборды для отображения отсутствуют. Настройте их на приложении для десктопа")
    }
    return
  }

  var selectedTab by rememberSaveable { mutableIntStateOf(0) }
  val currentTab = selectedTab.coerceIn(0, dashboardsToShow.lastIndex)

  Column(modifier = Modifier.fillMaxSize()) {
    if (dashboardsToShow.size > 1) {
      TabRow(selectedTabIndex = currentTab) {
        dashboardsToShow.forEachIndexed { index, dashboard ->
          Tab(
            selected = currentTab == index,
            onClick = { selectedTab = index },
            text = { Text(dashboard.name) },
          )
        }
      }
    }
    Column(
      modifier = Modifier
        .fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      val dashboard = dashboardsToShow[currentTab]
      val widgets = dashboard.widgets.mapNotNull { widget ->
        widget.toAndroidWidget(accountRepository.accounts, ratesRepository)
      }
      WidgetRows(widgets)
    }
  }
}

@Composable
private fun WidgetRows(widgets: List<AndroidWidget>) {
  var i = 0
  while (i < widgets.size) {
    val widget = widgets[i]
    if (widget.isHalfWidth && i + 1 < widgets.size && widgets[i + 1].isHalfWidth) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        widget.Content(Modifier.weight(1f))
        widgets[i + 1].Content(Modifier.weight(1f))
      }
      i += 2
    } else {
      widget.Content(Modifier.fillMaxWidth())
      i += 1
    }
  }
}
