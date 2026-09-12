package su.nepom.budget.desktop.ui.dashboard

import javafx.scene.Scene
import javafx.stage.Modality
import javafx.stage.Stage
import javafx.stage.Window
import su.nepom.budget.desktop.util.fx.FxmlService
import su.nepom.budget.desktop.util.fx.StageOwner
import su.nepom.budget.desktop.util.fx.setIcon
import su.nepom.budget.event.Widget

class WidgetEditDialog(
    fxmlService: FxmlService,
    owner: Window?,
    existing: Widget?,
) : StageOwner {
    override val stage: Stage = Stage()

    var result: Widget? = null
        private set

    init {
        stage.initModality(Modality.APPLICATION_MODAL)
        stage.setIcon("accounts")
        if (owner != null) stage.initOwner(owner)
        stage.title = if (existing == null) "Новый виджет" else "Редактирование виджета"
        stage.scene = Scene(fxmlService.load("dashboard/widgetEdit.fxml", stage, this) { controller ->
            (controller as WidgetEditHostController).configure(existing) { widget ->
                result = widget
                stage.close()
            }
        })
        stage.showAndWait()
    }
}
