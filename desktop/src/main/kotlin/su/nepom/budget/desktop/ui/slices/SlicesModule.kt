package su.nepom.budget.desktop.ui.slices

import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import su.nepom.budget.desktop.util.fx.Controller

@Module
interface SlicesModule {
    @Binds
    @IntoMap
    @ClassKey(SlicesController::class)
    fun slicesController(v: SlicesController): Controller
}
