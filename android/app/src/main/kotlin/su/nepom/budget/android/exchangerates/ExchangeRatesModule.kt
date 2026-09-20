package su.nepom.budget.android.exchangerates

import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val exchangeRatesModule = module {
  singleOf(::ExchangeRatesRepository)
}
