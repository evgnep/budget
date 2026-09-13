package su.nepom.budget.desktop.ui.filter

import javafx.beans.property.ReadOnlyObjectProperty
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.control.Hyperlink
import javafx.scene.layout.FlowPane
import su.nepom.budget.desktop.util.fx.Disposable

// lays widgets into flowPane, hides ones whose enabledProperty is false, owns the "Сбросить все"
// link, and republishes filtersProperty whenever an enabled widget's condition changes. Each widget
// decides its own debounce (see FilterWidget.kt) - this pane adds none of its own.
class FiltersPaneController(
    flowPane: FlowPane,
    private val widgets: List<FilterWidget<*>>,
    // checked before a reset (button click or host-triggered) proceeds - e.g. to resolve a pending
    // edit via a Save/Discard prompt first, same as any other filter change
    private val guard: () -> Boolean = { true },
    // extra host-specific state to reset alongside the widgets (e.g. table sort order), since that
    // isn't itself a FilterWidget
    private val onReset: () -> Unit = {},
) : Disposable {

    private val filters = SimpleObjectProperty(snapshot())
    val filtersProperty: ReadOnlyObjectProperty<Map<String, FilterCondition>> get() = filters

    private val resetLink = Hyperlink("Сбросить все")

    init {
        flowPane.children.setAll(widgets.map { it.node } + resetLink)
        widgets.forEach { widget ->
            widget.node.isVisible = widget.enabledProperty.value
            widget.node.isManaged = widget.enabledProperty.value
            widget.enabledProperty.addListener { _, _, enabled ->
                widget.node.isVisible = enabled
                widget.node.isManaged = enabled
                update()
            }
            widget.conditionProperty.addListener { _, _, _ -> update() }
            widget.isDefaultProperty.addListener { _, _, _ -> updateDirty() }
        }
        resetLink.setOnAction { reset() }
        updateDirty()
    }

    fun reset() {
        if (!guard()) return
        widgets.forEach { it.reset() }
        onReset()
        update()
    }

    override fun dispose() {
        widgets.forEach { it.dispose() }
    }

    private fun update() {
        filters.value = snapshot()
    }

    private fun updateDirty() {
        resetLink.isDisable = widgets.none { !it.isDefaultProperty.value }
    }

    private fun snapshot(): Map<String, FilterCondition> =
        widgets.filter { it.enabledProperty.value }.associate { it.id to it.conditionProperty.value }
}
