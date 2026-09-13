package su.nepom.budget.desktop.ui.filter

import javafx.collections.ObservableList
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import javafx.util.StringConverter
import su.nepom.budget.desktop.model.CurrencyObservable

class CurrencyFilterWidget(
    id: String,
    items: ObservableList<CurrencyObservable>,
    label: String = "Валюта",
) : AbstractFilterWidget<CurrencyCondition>(id, CurrencyCondition(null)) {

    private val comboBox = ComboBox<CurrencyObservable>().apply {
        this.items = items
        prefWidth = 100.0
        converter = object : StringConverter<CurrencyObservable>() {
            override fun toString(currency: CurrencyObservable?) = currency?.content?.name ?: ""
            override fun fromString(string: String?): CurrencyObservable? = null
        }
    }

    override val node: Node = HBox(5.0, Label(label), comboBox).apply { alignment = Pos.CENTER_LEFT }

    val selected: CurrencyObservable? get() = comboBox.value

    init {
        comboBox.valueProperty().addListener { _, _, value -> updateCondition(CurrencyCondition(value?.content?.id)) }
    }

    override fun reset() {
        comboBox.value = null
        flush()
    }
}
