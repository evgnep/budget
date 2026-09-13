package su.nepom.budget.desktop.ui.filter

import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.layout.HBox

class IntRangeFilterWidget(
    id: String,
    label: String,
    fieldWidth: Double = 70.0,
    debounceMs: Long = 300,
) : AbstractFilterWidget<IntRangeCondition>(id, IntRangeCondition(null, null), debounceMs) {

    private val fromField = TextField().apply { prefWidth = fieldWidth }
    private val toField = TextField().apply { prefWidth = fieldWidth }

    override val node: Node = HBox(5.0, Label(label), fromField, Label("-"), toField).apply { alignment = Pos.CENTER_LEFT }

    init {
        fromField.textProperty().addListener { _, _, _ -> publish() }
        toField.textProperty().addListener { _, _, _ -> publish() }
    }

    override fun reset() {
        fromField.clear()
        toField.clear()
        flush()
    }

    private fun publish() =
        updateCondition(IntRangeCondition(fromField.text.trim().toIntOrNull(), toField.text.trim().toIntOrNull()))
}
