package su.nepom.budget.desktop.ui.dashboard

import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import su.nepom.budget.desktop.util.fx.Controller

@Module
interface DashboardModule {
    @Binds
    @IntoMap
    @ClassKey(AccountRestWidgetController::class)
    fun accountRestWidgetController(v: AccountRestWidgetController): Controller
}
