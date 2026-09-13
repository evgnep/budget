package su.nepom.budget.desktop.ui.filter

import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.layout.HBox
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.toRawMoneyOrNull

// enabledProperty is not driven by user input here, but by the host calling setDigits() - comparing
// raw amounts only makes sense once every compared currency's digits-after-point is known to match
// (see TransactionController's currentAmountDigits())
class AmountFilterWidget(
    id: String,
    label: String = "Сумма",
    debounceMs: Long = 300,
) : AbstractFilterWidget<AmountFilterCondition>(id, AmountFilterCondition(AmountFilterMode.ANY, null, null), debounceMs) {

    private var digits: Int? = null

    private val modeComboBox = ComboBox<AmountFilterMode>().apply {
        items.setAll(*AmountFilterMode.entries.toTypedArray())
        selectionModel.select(AmountFilterMode.ANY)
        prefWidth = 90.0
    }
    private val fromField = TextField().apply { prefWidth = 90.0 }
    private val toField = TextField().apply { prefWidth = 90.0 }

    override val node: Node = HBox(5.0, Label(label), modeComboBox, fromField, toField).apply { alignment = Pos.CENTER_LEFT }

    init {
        setEnabled(false)
        updateModeVisibility()
        // mode is a discrete choice, unlike the text fields - publish it immediately instead of
        // waiting out this widget's own debounce
        modeComboBox.valueProperty().addListener { _, _, _ -> updateModeVisibility(); publishNow() }
        fromField.textProperty().addListener { _, _, _ -> updateCondition(currentCondition()) }
        toField.textProperty().addListener { _, _, _ -> updateCondition(currentCondition()) }
    }

    fun setDigits(digits: Int?) {
        this.digits = digits
        setEnabled(digits != null)
        if (digits == null) {
            modeComboBox.selectionModel.select(AmountFilterMode.ANY)
            fromField.clear()
            toField.clear()
        }
        updateModeVisibility()
        publishNow()
    }

    override fun reset() {
        modeComboBox.selectionModel.select(AmountFilterMode.ANY)
        fromField.clear()
        toField.clear()
        updateModeVisibility()
        flush()
    }

    private fun publishNow() {
        updateCondition(currentCondition())
        flush()
    }

    private fun updateModeVisibility() {
        val mode = modeComboBox.value ?: AmountFilterMode.ANY
        fromField.isVisible = mode == AmountFilterMode.GTE || mode == AmountFilterMode.BETWEEN
        fromField.isManaged = fromField.isVisible
        toField.isVisible = mode == AmountFilterMode.LTE || mode == AmountFilterMode.BETWEEN
        toField.isManaged = toField.isVisible
    }

    private fun currentCondition(): AmountFilterCondition {
        val d = digits ?: return AmountFilterCondition(AmountFilterMode.ANY, null, null)
        fun parse(field: TextField): RawMoney? = field.text.trim().takeIf { it.isNotEmpty() }?.toRawMoneyOrNull(d)
        val mode = modeComboBox.value ?: AmountFilterMode.ANY
        return when (mode) {
            AmountFilterMode.GTE -> AmountFilterCondition(mode, parse(fromField), null)
            AmountFilterMode.LTE -> AmountFilterCondition(mode, null, parse(toField))
            AmountFilterMode.BETWEEN -> AmountFilterCondition(mode, parse(fromField), parse(toField))
            AmountFilterMode.ANY -> AmountFilterCondition(mode, null, null)
        }
    }
}
