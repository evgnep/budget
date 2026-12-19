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
    @ClassKey(AccountsRestWidgetController::class)
    fun accountsRestWidgetController(v: AccountsRestWidgetController): Controller

    @Binds
    @IntoMap
    @ClassKey(DashboardsController::class)
    fun dashboardsController(v: DashboardsController): Controller

    @Binds
    @IntoMap
    @ClassKey(DashboardDetailController::class)
    fun dashboardDetailController(v: DashboardDetailController): Controller

    @Binds
    @IntoMap
    @ClassKey(WidgetEditHostController::class)
    fun widgetEditHostController(v: WidgetEditHostController): Controller

    @Binds
    @IntoMap
    @ClassKey(AccountsRestWidgetEditController::class)
    fun accountsRestWidgetEditController(v: AccountsRestWidgetEditController): Controller

    @Binds
    @IntoMap
    @ClassKey(CurrencyRatesWidgetController::class)
    fun currencyRatesWidgetController(v: CurrencyRatesWidgetController): Controller

    @Binds
    @IntoMap
    @ClassKey(CurrencyRatesWidgetEditController::class)
    fun currencyRatesWidgetEditController(v: CurrencyRatesWidgetEditController): Controller

    @Binds
    @IntoMap
    @ClassKey(AccountRevisionTasksWidgetController::class)
    fun accountRevisionTasksWidgetController(v: AccountRevisionTasksWidgetController): Controller

    @Binds
    @IntoMap
    @ClassKey(AccountRevisionTasksWidgetEditController::class)
    fun accountRevisionTasksWidgetEditController(v: AccountRevisionTasksWidgetEditController): Controller

    @Binds
    @IntoMap
    @ClassKey(DepositsWidgetController::class)
    fun depositsWidgetController(v: DepositsWidgetController): Controller

    @Binds
    @IntoMap
    @ClassKey(DepositsWidgetEditController::class)
    fun depositsWidgetEditController(v: DepositsWidgetEditController): Controller

    @Binds
    @IntoMap
    @ClassKey(CashFlowRemindersWidgetController::class)
    fun cashFlowRemindersWidgetController(v: CashFlowRemindersWidgetController): Controller

    @Binds
    @IntoMap
    @ClassKey(CashFlowRemindersWidgetEditController::class)
    fun cashFlowRemindersWidgetEditController(v: CashFlowRemindersWidgetEditController): Controller
}
