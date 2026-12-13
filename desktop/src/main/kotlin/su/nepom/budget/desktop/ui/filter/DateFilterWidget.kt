package su.nepom.budget.desktop.ui.filter

import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.DatePicker
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import su.nepom.budget.desktop.util.fx.setupFlexibleDateFormat

/** One date; an empty date means "today". */
class DateFilterWidget(
    id: String,
    label: String = "Дата",
) : AbstractFilterWidget<DateCondition>(id, DateCondition(null)) {

    private val datePicker = DatePicker().apply {
        prefWidth = 150.0
        promptText = "сегодня"
        setupFlexibleDateFormat()
    }

    override val node: Node = HBox(5.0, Label(label), datePicker).apply { alignment = Pos.CENTER_LEFT }

    init {
        datePicker.valueProperty().addListener { _, _, value -> updateCondition(DateCondition(value)) }
    }

    override fun reset() {
        datePicker.value = null
        flush()
    }
}
