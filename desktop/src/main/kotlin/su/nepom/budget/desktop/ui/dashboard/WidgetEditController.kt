package su.nepom.budget.desktop.ui.dashboard

import su.nepom.budget.event.Widget

/**
 * Implemented by the per-widget-type edit form loaded into [WidgetEditHostController]'s content
 * area. [configure] is called by the FXMLLoader's controller factory, before @FXML fields are
 * injected (see FxmlService.load) - same contract as configure()/setAccount() elsewhere, so the
 * actual population of fields has to happen from the implementing controller's own initialize().
 */
interface WidgetEditController {
    fun configure(existing: Widget?)

    // the widget built from the current field values, or null if the form is not filled in yet
    fun getWidget(): Widget?
}
