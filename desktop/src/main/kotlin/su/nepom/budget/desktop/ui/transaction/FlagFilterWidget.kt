package su.nepom.budget.desktop.ui.transaction

import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Tooltip
import javafx.scene.control.ToggleButton
import javafx.scene.control.ToggleGroup
import javafx.scene.layout.HBox
import su.nepom.budget.desktop.ui.filter.AbstractFilterWidget
import su.nepom.budget.desktop.ui.filter.FlagCondition

// tri-state segmented toggle - only Transactions has a "flag" concept on its items, so this stays
// screen-specific instead of moving to ui/filter
class FlagFilterWidget(id: String) : AbstractFilterWidget<FlagCondition>(id, FlagCondition(null)) {

    private val group = ToggleGroup()
    private val allToggle = flagToggle("Все", "-fx-background-radius: 3 0 0 3; -fx-border-radius: 3 0 0 3; -fx-border-width: 1 0 1 1;")
    private val onToggle = flagToggle("⚑ С флагом", "-fx-background-radius: 0; -fx-border-radius: 0; -fx-border-width: 1 0 1 1;")
    private val offToggle = flagToggle("Без флага", "-fx-background-radius: 0 3 3 0; -fx-border-radius: 0 3 3 0; -fx-border-width: 1;")

    override val node: Node = HBox(0.0, allToggle, onToggle, offToggle).apply { alignment = Pos.CENTER_LEFT }

    init {
        allToggle.isSelected = true
        // a segmented tri-state control must not allow deselecting down to "nothing chosen" -
        // clicking the already-selected segment is a no-op instead of leaving the group empty
        group.selectedToggleProperty().addListener { _, old, new ->
            if (new == null) group.selectToggle(old) else update()
        }
    }

    override fun reset() {
        allToggle.isSelected = true
        flush()
    }

    private fun update() {
        val flag = when {
            onToggle.isSelected -> true
            offToggle.isSelected -> false
            else -> null
        }
        updateCondition(FlagCondition(flag))
    }

    private fun flagToggle(text: String, radiusStyle: String) = ToggleButton(text).apply {
        toggleGroup = group
        styleClass += "flag-toggle"
        style = radiusStyle
        tooltip = Tooltip("Фильтр по флагу")
    }
}
