package su.nepom.budget.android.di

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.koin.core.Koin
import su.nepom.budget.android.account.AccountRepository
import su.nepom.budget.android.currency.CurrencyRepository
import su.nepom.budget.android.dashboard.DashboardRepository
import su.nepom.budget.android.eventstore.EventStoreInteractor
import su.nepom.budget.android.exchangerates.ExchangeRatesRepository
import su.nepom.budget.db.Db

// Warms up Db (and anything it depends on) on a background thread, so the UI can show a loading
// state instead of blocking the main thread on first access to a Koin single that touches Room.
class AppReadiness(koin: Koin, scope: CoroutineScope) {
  val ready: StateFlow<Boolean> field = MutableStateFlow(false)

  init {
    scope.launch(Dispatchers.IO) {
      koin.get<Db>()
      koin.get<EventStoreInteractor>()
      koin.get<ExchangeRatesRepository>()
      koin.get<CurrencyRepository>()
      koin.get<AccountRepository>()
      koin.get<DashboardRepository>()
      ready.value = true
    }
  }
}
