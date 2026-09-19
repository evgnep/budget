package su.nepom.budget.android

import android.app.Application
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin
import su.nepom.budget.android.di.appModule

class BudgetApplication : Application() {

  override fun onCreate() {
    super.onCreate()
    startKoin {
      androidLogger()
      androidContext(this@BudgetApplication)
      modules(appModule)
    }
  }
}
