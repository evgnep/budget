package su.nepom.budget.desktop.ui.dashboard

import su.nepom.budget.event.Widget

/**
 * Implemented by widget preview controllers (see [AccountsRestWidgetController]). [isEditMode] is
 * set to true by the host that shows the widget inside the dashboard editor's widget list - in
 * that mode a click is used for drag-and-drop/context menu, not for navigating away.
 */
interface WidgetController {
    var isEditMode: Boolean

    fun setWidget(widget: Widget)
}
