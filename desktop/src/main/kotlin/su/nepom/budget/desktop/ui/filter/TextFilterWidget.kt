package su.nepom.budget.desktop.ui.filter

import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.layout.HBox

class TextFilterWidget(
    id: String,
    label: String,
    debounceMs: Long = 300,
) : AbstractFilterWidget<TextCondition>(id, TextCondition(""), debounceMs) {

    private val textField = TextField()

    override val node: Node = HBox(5.0, Label(label), textField).apply { alignment = Pos.CENTER_LEFT }

    init {
        textField.textProperty().addListener { _, _, value -> updateCondition(TextCondition(value.trim())) }
    }

    override fun reset() {
        textField.clear()
        flush()
    }
}
