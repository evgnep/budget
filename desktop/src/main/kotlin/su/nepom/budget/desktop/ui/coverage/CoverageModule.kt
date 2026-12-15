package su.nepom.budget.desktop.ui.coverage

import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import su.nepom.budget.desktop.util.fx.Controller

@Module
interface CoverageModule {
    @Binds
    @IntoMap
    @ClassKey(CoverageController::class)
    fun coverageController(v: CoverageController): Controller

    @Binds
    @IntoMap
    @ClassKey(CoveragePoolsController::class)
    fun coveragePoolsController(v: CoveragePoolsController): Controller

    @Binds
    @IntoMap
    @ClassKey(CoveragePoolDetailController::class)
    fun coveragePoolDetailController(v: CoveragePoolDetailController): Controller
}
