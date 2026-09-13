package su.nepom.budget.desktop.ui.filter

import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import java.time.LocalDate

class YearRangeFilterWidget(
    id: String,
    label: String = "Год",
    yearsBack: Int = 20,
) : AbstractFilterWidget<YearRangeCondition>(id, defaultCondition()) {

    private val currentYear = LocalDate.now().year
    private val years = (currentYear downTo currentYear - yearsBack).toList()

    private val fromCombo = ComboBox<Int>().apply { items.setAll(years); prefWidth = 90.0; value = currentYear }
    private val toCombo = ComboBox<Int>().apply { items.setAll(years); prefWidth = 90.0; value = currentYear }

    override val node: Node = HBox(5.0, Label(label), fromCombo, Label("по"), toCombo).apply { alignment = Pos.CENTER_LEFT }

    init {
        fromCombo.valueProperty().addListener { _, _, _ -> publish() }
        toCombo.valueProperty().addListener { _, _, _ -> publish() }
        publish()
    }

    override fun reset() {
        fromCombo.value = currentYear
        toCombo.value = currentYear
        flush()
    }

    private fun publish() = updateCondition(YearRangeCondition(fromCombo.value, toCombo.value))

    companion object {
        private fun defaultCondition(): YearRangeCondition {
            val year = LocalDate.now().year
            return YearRangeCondition(year, year)
        }
    }
}
