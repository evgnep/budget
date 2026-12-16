package su.nepom.budget.desktop.ui.deposit

import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import su.nepom.budget.desktop.util.fx.Controller

@Module
interface DepositModule {
    @Binds
    @IntoMap
    @ClassKey(DepositsController::class)
    fun depositsController(v: DepositsController): Controller
}
