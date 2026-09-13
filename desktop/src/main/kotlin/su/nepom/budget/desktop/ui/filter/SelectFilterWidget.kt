package su.nepom.budget.desktop.ui.filter

import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import javafx.util.StringConverter

// single-select combo box over an arbitrary enum/value list, with a leading "Все" (or custom) entry
// standing for "no filter" - e.g. EventType/ObjectKind in EventsController
class SelectFilterWidget<T : Any>(
    id: String,
    label: String,
    items: List<T>,
    toLabel: (T) -> String,
    allLabel: String = "Все",
    width: Double = 120.0,
) : AbstractFilterWidget<SelectCondition<T>>(id, SelectCondition(null)) {

    private val comboBox = ComboBox<T?>().apply {
        this.items.setAll(listOf(null) + items)
        prefWidth = width
        converter = object : StringConverter<T?>() {
            override fun toString(value: T?) = value?.let(toLabel) ?: allLabel
            override fun fromString(string: String?): T? = null
        }
        selectionModel.select(null)
    }

    override val node: Node = HBox(5.0, Label(label), comboBox).apply { alignment = Pos.CENTER_LEFT }

    init {
        comboBox.valueProperty().addListener { _, _, value -> updateCondition(SelectCondition(value)) }
    }

    override fun reset() {
        comboBox.value = null
        flush()
    }
}
