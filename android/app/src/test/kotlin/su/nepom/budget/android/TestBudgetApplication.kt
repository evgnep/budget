package su.nepom.budget.android

import android.app.Application
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.module.dsl.createdAtStart
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.withOptions
import org.koin.dsl.module
import org.robolectric.util.ReflectionHelpers
import su.nepom.budget.Global
import su.nepom.budget.android.account.accountModule
import su.nepom.budget.android.currency.currencyModule
import su.nepom.budget.android.dashboard.dashboardModule
import su.nepom.budget.android.di.AppReadiness
import su.nepom.budget.android.eventstore.eventStoreModule
import su.nepom.budget.android.exchangerates.exchangeRatesModule
import su.nepom.budget.android.main.mainModule
import su.nepom.budget.android.settings.settingsModule
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.android.createAndroidDatabase
import su.nepom.budget.model.Place

// Used instead of BudgetApplication in Robolectric tests: it starts Koin with an isolated, empty
// database (a fresh file per process) instead of the production one, so tests always see a clean
// first-launch state. Application.onCreate() runs before any Activity's onCreate(), so Koin is
// ready by the time the real MainActivity calls setContent { MainScreen() }.
class TestBudgetApplication : Application() {

  override fun onCreate() {
    super.onCreate()

    Global.setCurrentUser("")
    Global.setCurrentPlace(Place.NULL)

    val dbName = "test.sqlite"

    val koinApp = startKoin {
      androidContext(this@TestBudgetApplication)
      modules(module {
        includes(
          accountModule,
          currencyModule,
          dashboardModule,
          eventStoreModule,
          exchangeRatesModule,
          mainModule,
          settingsModule,
        )
        single { getKoin() }
        single { CoroutineScope(SupervisorJob() + Dispatchers.Main) }
        singleOf(::AppReadiness) withOptions { createdAtStart() }
        single<Db> {
          val context = androidContext()
          context.getDatabasePath(dbName).also { it.parentFile?.mkdirs(); it.delete() }
          createAndroidDatabase(context, dbName, allowMainThreadQueries = true)
        }
        single<Session> {
          get<Db>().createSession("ui", blockingMode = false, createEvents = true, autoCommit = true)
        }
      })
    }
    // Force the database to be created now instead of waiting for AppReadiness's own (async)
    // warm-up, so any failure surfaces immediately in Application.onCreate() rather than being
    // swallowed inside a background coroutine.
    koinApp.koin.get<Db>()

    // Environment.isExternalStorageManager() crashes unshadowed on Robolectric for R+ (no working
    // shadow exists for it), so pretend to run below R from here on to take the plain-permission
    // branch of hasFullFileAccess() instead.
    ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", 29)
  }
}
