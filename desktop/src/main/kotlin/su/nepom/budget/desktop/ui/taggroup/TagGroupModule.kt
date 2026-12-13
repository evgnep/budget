package su.nepom.budget.desktop.ui.taggroup

import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import su.nepom.budget.desktop.util.fx.Controller

@Module
interface TagGroupModule {
    @Binds
    @IntoMap
    @ClassKey(TagGroupsController::class)
    fun tagGroupsController(v: TagGroupsController): Controller
}
