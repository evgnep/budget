package su.nepom.budget.desktop.ui.cashflow

import jakarta.inject.Inject
import javafx.geometry.Insets
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.CheckBox
import javafx.scene.control.ComboBox
import javafx.scene.control.DatePicker
import javafx.scene.control.Dialog
import javafx.scene.control.Label
import javafx.scene.control.RadioButton
import javafx.scene.control.TextField
import javafx.scene.control.ToggleGroup
import javafx.scene.control.Tooltip
import javafx.scene.layout.GridPane
import javafx.scene.layout.HBox
import javafx.stage.Window
import javafx.util.StringConverter
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CashFlowService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.event.validate
import su.nepom.budget.desktop.ui.transaction.AccountPicker
import su.nepom.budget.desktop.ui.transaction.detail.installFormulaEvaluation
import su.nepom.budget.desktop.util.fx.setupFlexibleDateFormat
import su.nepom.budget.event.CashFlowPlanContent
import su.nepom.budget.event.CashFlowRowContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.MonthlyCashFlowSchedule
import su.nepom.budget.event.OnceCashFlowSchedule
import su.nepom.budget.model.AccountId
import su.nepom.budget.utils.toBigDecimal
import su.nepom.budget.utils.toRawMoneyOrNull
import java.time.LocalDate

// Rules are in docs/cash-flow.md

/** The form of a row of a plan: a single row, a monthly rule or an exception. */
class CashFlowRowDialog @Inject constructor(
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val cashFlowService: CashFlowService,
    private val accountPicker: AccountPicker,
) {
    /**
     * Returns the row to save or null if the user cancelled. [row] is a new row, an existing one or an exception
     * prefilled from a rule. [onlySingle] - a monthly rule can't be chosen (for exceptions).
     */
    fun edit(
        owner: Window?,
        plan: CashFlowPlanContent,
        row: CashFlowRowContent,
        onlySingle: Boolean,
        isNew: Boolean = false,
    ): CashFlowRowContent? {
        val schedule = row.schedule
        val onceRadio = RadioButton("Один раз")
        val monthlyRadio = RadioButton("Каждый месяц")
        ToggleGroup().apply { toggles.addAll(onceRadio, monthlyRadio) }
        (if (schedule is MonthlyCashFlowSchedule) monthlyRadio else onceRadio).isSelected = true

        val datePicker = DatePicker((schedule as? OnceCashFlowSchedule)?.date?.toJavaLocalDate()).apply {
            setupFlexibleDateFormat()
            prefWidth = 160.0
        }
        val monthly = schedule as? MonthlyCashFlowSchedule
        val dayField = TextField(monthly?.day?.toString() ?: "").apply { prefColumnCount = 3 }
        val fromPicker = DatePicker(monthly?.from?.toJavaLocalDate() ?: LocalDate.now())
            .apply { setupFlexibleDateFormat(); prefWidth = 160.0 }
        val toPicker = DatePicker(monthly?.to?.toJavaLocalDate()).apply { setupFlexibleDateFormat(); prefWidth = 160.0 }
        val monthlyBox = HBox(
            5.0, Label("Числа"), dayField, Label("с"), fromPicker, Label("по"), toPicker,
        ).apply { alignment = javafx.geometry.Pos.CENTER_LEFT }
        val onceBox = HBox(5.0, Label("Дата"), datePicker).apply { alignment = javafx.geometry.Pos.CENTER_LEFT }
        fun updateScheduleBoxes() {
            onceBox.isVisible = onceRadio.isSelected
            onceBox.isManaged = onceRadio.isSelected
            monthlyBox.isVisible = monthlyRadio.isSelected
            monthlyBox.isManaged = monthlyRadio.isSelected
        }
        onceRadio.selectedProperty().addListener { _, _, _ -> updateScheduleBoxes() }
        updateScheduleBoxes()
        if (onlySingle) {
            monthlyRadio.isDisable = true
            onceRadio.isDisable = true
        }

        val descriptionField = TextField(row.description).apply { prefColumnCount = 28 }

        var account: AccountId? = row.account
        val accountLabel = Label()
        fun accountText() = account?.let { accountService.accounts[it.uuid]?.content?.name ?: "?" } ?: "не указан"
        accountLabel.text = accountText()
        val pickAccountButton = Button("Выбрать...")
        val clearAccountButton = Button("Убрать")
        pickAccountButton.setOnAction {
            accountPicker.pick(owner, preselected = setOfNotNull(account), multi = false)?.singleOrNull()?.let {
                account = it
                accountLabel.text = accountText()
            }
        }
        clearAccountButton.setOnAction {
            account = null
            accountLabel.text = accountText()
        }
        val accountBox = HBox(5.0, accountLabel, pickAccountButton, clearAccountButton)
            .apply { alignment = javafx.geometry.Pos.CENTER_LEFT }

        // the own currency of the row is kept even if it is hidden now
        val currencies = currencyService.currencies.map { it.content }
            .filter { !it.hidden || it.id == row.currency }.sortedBy { it.name.lowercase() }
        // null - the currency of the plan
        val currencyCombo = ComboBox<CurrencyContent?>().apply {
            items.setAll(listOf(null) + currencies)
            converter = object : StringConverter<CurrencyContent?>() {
                override fun toString(value: CurrencyContent?) = value?.name ?: "валюта плана"
                override fun fromString(text: String?): CurrencyContent? = null
            }
            value = row.currency?.let { id -> currencies.firstOrNull { it.id == id } }
        }
        fun digits(): Int {
            val chosen = currencyCombo.value ?: currencyService.currencies[plan.currency.uuid]?.content
            return chosen?.digitsAfterPoint ?: 2
        }
        val amountField = TextField(row.amount?.toBigDecimal(digits())?.toPlainString() ?: "").apply {
            prefColumnCount = 10
            promptText = "+ поступление, - трата"
        }
        installFormulaEvaluation(amountField) { digits() }
        val debtCheckbox = CheckBox("Весь долг по карте").apply {
            isSelected = row.isCardDebt && (!isNew || row.isException)
        }
        val uncertainCheckbox = CheckBox("Не определено").apply { isSelected = row.uncertain }
        val remindCheckbox = CheckBox("Напоминать").apply { isSelected = row.remind }
        val reserveCheckbox = CheckBox("Бронировать").apply {
            isSelected = row.reserve
            tooltip = Tooltip(
                "Сумма уходит из остатка заранее: сегодня, а у повтора - на следующий день после прошлого экземпляра"
            )
        }
        // the card is the account of the row, its currency gives the digits
        fun cardDigits(): Int = account?.let { accountService.accounts[it.uuid]?.content?.currency }
            ?.let { currencyService.currencies[it.uuid]?.content?.digitsAfterPoint } ?: 2
        val spendField = TextField(row.expectedSpend?.toBigDecimal(cardDigits())?.toPlainString() ?: "").apply {
            prefColumnCount = 10
            promptText = "для следующих повторов"
        }
        installFormulaEvaluation(spendField) { cardDigits() }
        fun updateDebt() {
            // an exception copies its rule: it is a debt or not like the rule
            debtCheckbox.isDisable = row.isException
            amountField.isDisable = debtCheckbox.isSelected
            currencyCombo.isDisable = debtCheckbox.isSelected
            spendField.isDisable = !debtCheckbox.isSelected || !(monthlyRadio.isSelected || row.isException)
        }
        debtCheckbox.selectedProperty().addListener { _, _, _ -> updateDebt() }
        onceRadio.selectedProperty().addListener { _, _, _ -> updateDebt() }
        updateDebt()
        val amountBox = HBox(5.0, amountField, currencyCombo).apply { alignment = javafx.geometry.Pos.CENTER_LEFT }

        val grid = GridPane().apply {
            hgap = 8.0
            vgap = 8.0
            padding = Insets(10.0)
            var line = 0
            add(Label("План"), 0, line); add(Label(plan.name), 1, line++)
            add(HBox(10.0, onceRadio, monthlyRadio), 1, line++)
            add(onceBox, 1, line)
            add(monthlyBox, 1, line++)
            add(Label("Описание"), 0, line); add(descriptionField, 1, line++)
            add(Label("Счёт"), 0, line); add(accountBox, 1, line++)
            add(Label("Сумма"), 0, line); add(amountBox, 1, line++)
            add(debtCheckbox, 1, line++)
            add(Label("Траты по карте в месяц"), 0, line); add(spendField, 1, line++)
            add(uncertainCheckbox, 1, line++)
            add(remindCheckbox, 1, line++)
            add(reserveCheckbox, 1, line)
        }

        val dialog = Dialog<ButtonType>()
        dialog.initOwner(owner)
        dialog.title = if (row.ruleId != null) "Исключение из повтора" else if (row.isRule) "Повтор" else "Строка плана"
        dialog.isResizable = true
        dialog.dialogPane.content = grid
        dialog.dialogPane.buttonTypes.addAll(ButtonType.OK, ButtonType.CANCEL)
        var result: CashFlowRowContent? = null
        val okButton = dialog.dialogPane.lookupButton(ButtonType.OK) as Button
        okButton.addEventFilter(javafx.event.ActionEvent.ACTION) { event ->
            val built = build(plan, row, onceRadio.isSelected, datePicker.value, dayField.text, fromPicker.value, toPicker.value,
                descriptionField.text, account, amountField.text, currencyCombo.value, debtCheckbox.isSelected,
                uncertainCheckbox.isSelected, digits(), spendField.text, cardDigits(), remindCheckbox.isSelected,
                reserveCheckbox.isSelected)
            val error = built.second
            if (error != null) {
                Alert(Alert.AlertType.ERROR, error, ButtonType.OK)
                    .apply { initOwner(dialog.dialogPane.scene.window) }
                    .showAndWait()
                event.consume()
                return@addEventFilter
            }
            result = built.first
        }
        dialog.setOnShown { descriptionField.requestFocus() }
        val answer = dialog.showAndWait()
        return result?.takeIf { answer.orElse(null) == ButtonType.OK && it != row }
    }

    /** The row from the controls, or an error for the user. */
    @Suppress("LongParameterList")
    private fun build(
        plan: CashFlowPlanContent,
        source: CashFlowRowContent,
        once: Boolean,
        date: LocalDate?,
        day: String,
        from: LocalDate?,
        to: LocalDate?,
        description: String,
        account: AccountId?,
        amountText: String,
        currency: CurrencyContent?,
        debt: Boolean,
        uncertain: Boolean,
        digits: Int,
        spendText: String,
        cardDigits: Int,
        remind: Boolean,
        reserve: Boolean,
    ): Pair<CashFlowRowContent?, String?> {
        val schedule = if (once) {
            OnceCashFlowSchedule((date ?: return null to "Укажите дату").toKotlinLocalDate())
        } else {
            val dayNumber = day.trim().toIntOrNull()
            if (dayNumber == null || dayNumber !in 1..31) return null to "Число месяца - от 1 до 31"
            if (from == null) return null to "Укажите дату начала"
            if (to != null && to < from) return null to "Дата окончания раньше даты начала"
            MonthlyCashFlowSchedule(dayNumber, from.toKotlinLocalDate(), to?.toKotlinLocalDate())
        }
        val amount = if (debt) {
            if (account == null) return null to "Для долга по карте укажите счёт"
            if (account in plan.accounts) return null to "Карта не должна быть среди счетов плана: её минус уже вошёл в начальный остаток"
            // the rule and its exceptions are one logical row
            val sourceKey = source.ruleId ?: source.uuid
            val other = cashFlowService.rows.map { it.content }.firstOrNull {
                it.planId == plan.uuid && (it.ruleId ?: it.uuid) != sourceKey && !it.isHidden && !it.done &&
                    it.isCardDebt && it.account == account
            }
            if (other != null) return null to "В плане уже есть строка \"долг по карте\" по этому счёту"
            null
        } else {
            val parsed = amountText.trim().toRawMoneyOrNull(digits) ?: return null to "Некорректная сумма"
            if (parsed.value == 0L) return null to "Сумма не должна быть нулём"
            parsed
        }
        val expectedSpend = if (debt && spendText.isNotBlank()) {
            val parsed = spendText.trim().toRawMoneyOrNull(cardDigits)
            if (parsed == null || parsed.value <= 0L) return null to "Траты по карте в месяц - положительная сумма"
            parsed
        } else {
            null
        }
        if (reserve && amount != null && amount.value > 0) return null to "Бронировать можно только трату или долг по карте"
        val row = source.copy(
            description = description.trim(), account = account, amount = amount, currency = currency?.takeIf { !debt }?.id,
            expectedSpend = expectedSpend, uncertain = uncertain, schedule = schedule,
            remind = remind, reserve = reserve,
        )
        return runCatching { row.validate(); row }.fold({ it to null }, { null to it.message })
    }
}
