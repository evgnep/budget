package su.nepom.budget.desktop.ui.cashflow

import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import su.nepom.budget.desktop.util.fx.Controller

@Module
interface CashFlowModule {
    @Binds
    @IntoMap
    @ClassKey(CashFlowController::class)
    fun cashFlowController(v: CashFlowController): Controller

    @Binds
    @IntoMap
    @ClassKey(CashFlowPlansController::class)
    fun cashFlowPlansController(v: CashFlowPlansController): Controller

    @Binds
    @IntoMap
    @ClassKey(CashFlowPlanDetailController::class)
    fun cashFlowPlanDetailController(v: CashFlowPlanDetailController): Controller
}
