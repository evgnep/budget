package su.nepom.budget.desktop.ui.filter

import javafx.beans.property.BooleanProperty
import javafx.scene.Node
import javafx.scene.control.CheckBox
import javafx.scene.control.Tooltip
import javafx.scene.control.ToggleButton

class BooleanFilterWidget(
    id: String,
    label: String,
    useToggleButton: Boolean = false,
    private val defaultValue: Boolean = false,
    tooltip: String? = null,
) : AbstractFilterWidget<BooleanCondition>(id, BooleanCondition(defaultValue)) {

    private val checkBox: CheckBox? = if (useToggleButton) null else CheckBox(label)
    private val toggleButton: ToggleButton? = if (useToggleButton) ToggleButton(label) else null

    override val node: Node = (checkBox ?: toggleButton)!!

    private val selectedProperty: BooleanProperty = checkBox?.selectedProperty() ?: toggleButton!!.selectedProperty()

    init {
        if (tooltip != null) {
            checkBox?.tooltip = Tooltip(tooltip)
            toggleButton?.tooltip = Tooltip(tooltip)
        }
        selectedProperty.value = defaultValue
        selectedProperty.addListener { _, _, value -> updateCondition(BooleanCondition(value)) }
    }

    override fun reset() {
        selectedProperty.value = defaultValue
        flush()
    }
}
