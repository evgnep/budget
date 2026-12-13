package su.nepom.budget.desktop.ui.taggroup

import jakarta.inject.Inject
import jakarta.inject.Singleton
import javafx.scene.Parent
import javafx.stage.Stage
import su.nepom.budget.desktop.util.fx.FxmlService
import su.nepom.budget.desktop.util.fx.StageOwner

@Singleton
class TagGroupView @Inject constructor(
    fxmlService: FxmlService,
    mainStage: Stage,
) : StageOwner {
    override val stage: Stage = mainStage

    private lateinit var controller: TagGroupsController

    val root: Parent = fxmlService.load("taggroup/tagGroups.fxml", mainStage, this) {
        controller = it as TagGroupsController
    }

    fun canClose(): Boolean = controller.canClose()
}
