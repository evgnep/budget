package su.nepom.budget.android.exchangerates

import kotlinx.coroutines.CoroutineScope
import su.nepom.budget.currenciesexchangerates.CurrenciesExchangeRatesService
import su.nepom.budget.currenciesexchangerates.Fawazahmed0CurrenciesExchangeRatesProvider
import su.nepom.budget.db.Db
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import java.time.LocalDate

// Thin Android wrapper over the cross-platform CurrenciesExchangeRatesService - see the desktop
// counterpart su.nepom.budget.desktop.service.CurrenciesExchangeRatesAppService.
class ExchangeRatesRepository(db: Db, scope: CoroutineScope) {
  private val service = CurrenciesExchangeRatesService(
    db,
    Fawazahmed0CurrenciesExchangeRatesProvider()
  )
    .also { it.start(scope) }

  suspend fun ratesFor(date: LocalDate): CurrenciesExchangeRatesContent? = service.ratesFor(date)
}