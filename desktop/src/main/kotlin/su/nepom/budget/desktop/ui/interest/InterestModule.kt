package su.nepom.budget.desktop.ui.interest

import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import su.nepom.budget.desktop.util.fx.Controller

@Module
interface InterestModule {
    @Binds
    @IntoMap
    @ClassKey(InterestDistributionController::class)
    fun interestDistributionController(v: InterestDistributionController): Controller

    @Binds
    @IntoMap
    @ClassKey(DistributionBlockController::class)
    fun distributionBlockController(v: DistributionBlockController): Controller
}
