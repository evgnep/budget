package su.nepom.budget.desktop.ui.filter

import javafx.collections.ObservableList
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.layout.HBox

class TagFilterWidget(
    id: String,
    items: ObservableList<String>,
    label: String = "Тег",
) : AbstractFilterWidget<TagCondition>(id, TagCondition(null)) {

    private val comboBox = ComboBox<String>().apply {
        this.items = items
        prefWidth = 120.0
    }

    override val node: Node = HBox(5.0, Label(label), comboBox).apply { alignment = Pos.CENTER_LEFT }

    init {
        comboBox.valueProperty().addListener { _, _, value -> updateCondition(TagCondition(value)) }
    }

    override fun reset() {
        comboBox.value = null
        flush()
    }
}
