package su.nepom.budget.desktop.ui.ai

import jakarta.inject.Inject
import jakarta.inject.Singleton
import javafx.scene.Parent
import javafx.stage.Stage
import su.nepom.budget.desktop.util.fx.FxmlService
import su.nepom.budget.desktop.util.fx.StageOwner

@Singleton
class AiRulesView @Inject constructor(
    fxmlService: FxmlService,
    mainStage: Stage,
) : StageOwner {
    override val stage: Stage = mainStage

    private lateinit var controller: AiRulesController

    val root: Parent = fxmlService.load("ai/aiRules.fxml", mainStage, this) { controller = it as AiRulesController }

    fun refresh() = controller.refresh()
}
