package su.nepom.budget.android.di

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.createdAtStart
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.withOptions
import org.koin.dsl.module
import su.nepom.budget.android.BuildConfig
import su.nepom.budget.android.account.accountModule
import su.nepom.budget.android.addtransaction.addTransactionModule
import su.nepom.budget.android.currency.currencyModule
import su.nepom.budget.android.dashboard.dashboardModule
import su.nepom.budget.android.eventstore.eventStoreModule
import su.nepom.budget.android.exchangerates.exchangeRatesModule
import su.nepom.budget.android.main.mainModule
import su.nepom.budget.android.operations.operationsModule
import su.nepom.budget.android.settings.settingsModule
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.android.createAndroidDatabase

val appModule = module {
  includes(
    accountModule,
    addTransactionModule,
    currencyModule,
    dashboardModule,
    eventStoreModule,
    exchangeRatesModule,
    mainModule,
    operationsModule,
    settingsModule,
  )

  single { getKoin() }
  single { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
  // createdAtStart: the warm-up should begin as soon as Koin starts, not on first injection.
  singleOf(::AppReadiness) withOptions { createdAtStart() }
  // createAndroidDatabase reads tables eagerly (TableCopy caches), Room forbids that on the main
  // thread - AppReadiness warms this up on a background thread before the UI touches it.
  single<Db> { createAndroidDatabase(androidContext(), logQueries = BuildConfig.DEBUG) }
  single<Session> {
    get<Db>().createSession("ui", blockingMode = false, createEvents = true, autoCommit = true)
  }
}
