package su.nepom.budget.desktop.ui.ai

import jakarta.inject.Inject
import jakarta.inject.Singleton
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.stage.Modality
import javafx.stage.Stage
import su.nepom.budget.desktop.util.fx.FxmlService
import su.nepom.budget.desktop.util.fx.setIcon

@Singleton
class McpDialog @Inject constructor(
    private val fxmlService: FxmlService,
    private val mainStage: Stage,
) {
    private lateinit var controller: McpController

    private val stage by lazy {
        Stage().also { stage ->
            val root = fxmlService.load<Parent>("ai/mcp.fxml", stage, null) { controller = it as McpController }
            stage.scene = Scene(root)
            stage.title = "MCP сервер"
            stage.setIcon("app")
            stage.initOwner(mainStage)
            stage.initModality(Modality.APPLICATION_MODAL)
        }
    }

    fun show() {
        val window = stage
        controller.refresh()
        window.show()
    }
}
