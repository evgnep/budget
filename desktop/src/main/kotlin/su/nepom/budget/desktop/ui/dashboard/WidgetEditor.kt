package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.stage.Window
import su.nepom.budget.desktop.util.fx.FxmlService
import su.nepom.budget.event.Widget

class WidgetEditor @Inject constructor(
    private val fxmlService: FxmlService,
) {
    /**
     * Opens a modal dialog to create ([existing] == null) or edit a widget. Returns null if cancelled.
     */
    fun edit(owner: Window?, existing: Widget? = null): Widget? =
        WidgetEditDialog(fxmlService, owner, existing).result
}
