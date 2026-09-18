package su.nepom.budget.android

import android.app.Application

class BudgetApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.boot()
    }
}
