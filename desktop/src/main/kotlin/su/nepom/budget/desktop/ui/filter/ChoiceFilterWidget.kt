package su.nepom.budget.desktop.ui.filter

import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import javafx.util.StringConverter

/** A combo box which always has a value, unlike [SelectFilterWidget] which has "Все". */
class ChoiceFilterWidget<T : Any>(
    id: String,
    label: String,
    items: List<T>,
    private val default: T,
    toLabel: (T) -> String,
    width: Double = 140.0,
) : AbstractFilterWidget<SelectCondition<T>>(id, SelectCondition(default)) {

    private val comboBox = ComboBox<T>().apply {
        this.items.setAll(items)
        prefWidth = width
        converter = object : StringConverter<T>() {
            override fun toString(value: T?) = value?.let(toLabel) ?: ""
            override fun fromString(string: String?): T? = null
        }
        value = default
    }

    override val node: Node = HBox(5.0, Label(label), comboBox).apply { alignment = Pos.CENTER_LEFT }

    val value: T get() = conditionProperty.value.value ?: default

    init {
        comboBox.valueProperty().addListener { _, _, value -> updateCondition(SelectCondition(value ?: default)) }
    }

    override fun reset() {
        comboBox.value = default
        flush()
    }
}
