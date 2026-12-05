package su.nepom.budget.desktop.ui.ai

import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import su.nepom.budget.desktop.util.fx.Controller

@Module
interface AiModule {
    @Binds
    @IntoMap
    @ClassKey(AiRulesController::class)
    fun aiRulesController(v: AiRulesController): Controller

    @Binds
    @IntoMap
    @ClassKey(McpController::class)
    fun mcpController(v: McpController): Controller

    @Binds
    @IntoMap
    @ClassKey(ChangesController::class)
    fun changesController(v: ChangesController): Controller
}
