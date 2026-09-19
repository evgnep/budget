package su.nepom.budget.android.currency

import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val currencyModule = module {
  singleOf(::CurrencyRepository)
}
