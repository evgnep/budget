package su.nepom.budget.desktop.ui.distribution

import javafx.collections.FXCollections
import org.controlsfx.control.SearchableComboBox
import su.nepom.budget.desktop.ui.transaction.detail.installFormulaEvaluation
import su.nepom.budget.desktop.util.fx.SearchableChoice
import javafx.geometry.Insets
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.control.ButtonType
import javafx.scene.control.CheckBox
import javafx.scene.control.ComboBox
import javafx.scene.control.Dialog
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.layout.GridPane
import javafx.stage.Window
import javafx.util.StringConverter
import su.nepom.budget.event.DebtRule
import su.nepom.budget.event.FixedRule
import su.nepom.budget.event.PercentRule
import su.nepom.budget.event.Pool
import su.nepom.budget.event.Row
import su.nepom.budget.event.Rule
import su.nepom.budget.event.Section
import su.nepom.budget.event.SectionKind
import su.nepom.budget.event.ShareRule
import su.nepom.budget.event.ShortageOfRule
import su.nepom.budget.event.TotalRule
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

private enum class RuleType(val label: String) {
    FIXED("Фиксированные суммы"),
    TOTAL("Итог в базовой валюте"),
    PERCENT("Процент от всего пула"),
    SHARE("Процент от остатка пула"),
    SHORTAGE("Покрытие нехватки другого пула"),
}

private class FormGrid : GridPane() {
    private var rowNo = 0

    init {
        hgap = 8.0
        vgap = 6.0
        padding = Insets(10.0)
    }

    fun add(label: String, node: javafx.scene.Node): List<javafx.scene.Node> {
        val title = Label(label)
        addRow(rowNo++, title, node)
        return listOf(title, node)
    }
}

private fun show(nodes: List<javafx.scene.Node>, visible: Boolean) = nodes.forEach {
    it.isVisible = visible
    it.isManaged = visible
}

private fun error(message: String) {
    Alert(Alert.AlertType.ERROR, message, ButtonType.OK).showAndWait()
}

private fun <T> comboBox(items: List<T>, text: (T) -> String) = ComboBox(FXCollections.observableArrayList(items)).apply {
    converter = object : StringConverter<T>() {
        override fun toString(value: T?) = value?.let(text) ?: ""
        override fun fromString(string: String?): T? = null
    }
}

private fun <T> showForm(owner: Window?, title: String, grid: FormGrid, build: () -> T?): T? {
    val dialog = Dialog<T>()
    dialog.initOwner(owner)
    dialog.title = title
    dialog.dialogPane.content = grid
    dialog.dialogPane.buttonTypes.addAll(ButtonType.OK, ButtonType.CANCEL)
    var result: T? = null
    val okButton = dialog.dialogPane.lookupButton(ButtonType.OK) as Button
    dialog.dialogPane.addEventFilter(KeyEvent.KEY_PRESSED) { event ->
        if (event.code == KeyCode.ENTER && event.isShiftDown) {
            // the field must lose the focus first, this calculates its formula
            okButton.requestFocus()
            okButton.fire()
            event.consume()
        }
    }
    okButton.addEventFilter(javafx.event.ActionEvent.ACTION) { event ->
        result = build()
        if (result == null) event.consume()
    }
    val answer = dialog.showAndWait()
    return if (answer.isPresent) result else null
}

/**
 * Choice of an article with filtering by the typed text, like accounts in the operation form.
 * Names are sorted, [selected] stays in the list even if there is no such article now.
 */
internal fun articleComboBox(articles: List<String>, selected: String?, onPick: (String) -> Unit = {}) =
    SearchableComboBox<String>().apply {
        val current = selected?.takeIf { it.isNotEmpty() }
        items.setAll((articles + listOfNotNull(current)).distinct().sortedWith(String.CASE_INSENSITIVE_ORDER))
        value = current
        SearchableChoice(this).onClosedWithNewValue(onPick)
    }

internal fun showRowDialog(
    owner: Window?,
    format: DistributionFormat,
    articles: List<String>,
    pools: List<String>,
    manualPool: Boolean,
    row: Row?,
): Row? {
    val grid = FormGrid()
    val types = RuleType.entries.filter { manualPool || it != RuleType.SHORTAGE }
    val typeBox = comboBox(types) { it.label }
    val articleBox = articleComboBox(articles, row?.article).apply { prefWidth = 260.0 }
    val percentField = TextField()
    val totalField = TextField()
    // the current currency of the rest stays in the list even if it is hidden
    val currentRest = when (val rule = row?.rule) {
        is TotalRule -> rule.restCurrency
        is PercentRule -> rule.restCurrency
        is ShareRule -> rule.restCurrency
        else -> null
    }
    val restCurrencies = format.ordered.filter { it in format.visible || it.id.uuid == currentRest }
    val restBox = comboBox(restCurrencies) { it.name }
    val poolBox = ComboBox(FXCollections.observableArrayList(pools))
    val manualTotalField = TextField().apply { promptText = "по расчёту" }
    val temporaryBox = CheckBox("Временный расход")
    val commentField = TextField()
    val amountFields = format.ordered.associate { it.id.uuid to TextField() }
    amountFields.forEach { (currency, field) -> installFormulaEvaluation(field) { format.digits(currency) } }
    listOf(totalField, manualTotalField).forEach { field ->
        installFormulaEvaluation(field) { format.digits(format.base) }
    }

    grid.add("Правило", typeBox)
    val articleNodes = grid.add("Статья", articleBox)
    val percentNodes = grid.add("Процент", percentField)
    val totalNodes = grid.add("Итог (${format.symbol(format.base)})", totalField)
    // fields of hidden currencies are not shown, but they keep their values
    val amountNodes = format.visible.flatMap { grid.add(it.name, amountFields.getValue(it.id.uuid)) }
    val restNodes = grid.add("Остаток в валюте", restBox)
    val poolNodes = grid.add("Пул", poolBox)
    val manualNodes = grid.add("Сумма вместо расчёта (${format.symbol(format.base)})", manualTotalField)
    val temporaryNodes = grid.add("", temporaryBox)
    grid.add("Комментарий", commentField)

    fun update() {
        val type = typeBox.value
        show(articleNodes, type != RuleType.SHORTAGE)
        show(percentNodes, type == RuleType.PERCENT || type == RuleType.SHARE)
        show(totalNodes, type == RuleType.TOTAL)
        show(amountNodes, type != RuleType.SHORTAGE)
        show(restNodes, type == RuleType.TOTAL || type == RuleType.PERCENT || type == RuleType.SHARE)
        show(poolNodes, type == RuleType.SHORTAGE)
        show(manualNodes, type == RuleType.SHORTAGE)
        show(temporaryNodes, type != RuleType.SHORTAGE)
        grid.scene?.window?.sizeToScene()
    }
    typeBox.valueProperty().addListener { _, _, _ -> update() }

    val rule = row?.rule
    typeBox.value = when (rule) {
        is TotalRule -> RuleType.TOTAL
        is PercentRule -> RuleType.PERCENT
        is ShareRule -> RuleType.SHARE
        is ShortageOfRule -> RuleType.SHORTAGE
        else -> RuleType.FIXED
    }
    restBox.value = restCurrencies.first()
    row?.let {
        temporaryBox.isSelected = it.temporary
        commentField.text = it.comment
    }
    fun fill(amounts: Map<Uuid, RawMoney>) = amounts.forEach { (c, v) -> amountFields[c]?.text = format.inputText(c, v) }
    fun rest(c: Uuid) = restCurrencies.firstOrNull { it.id.uuid == c } ?: restCurrencies.first()
    when (rule) {
        is FixedRule -> fill(rule.amounts)
        is TotalRule -> { totalField.text = format.inputText(format.base, rule.total); fill(rule.fixed); restBox.value = rest(rule.restCurrency) }
        is PercentRule -> { percentField.text = format.number(rule.percent); fill(rule.fixed); restBox.value = rest(rule.restCurrency) }
        is ShareRule -> { percentField.text = format.number(rule.percent); fill(rule.fixed); restBox.value = rest(rule.restCurrency) }
        is ShortageOfRule -> {
            poolBox.value = rule.pool
            manualTotalField.text = rule.manualTotal?.let { format.inputText(format.base, it) }.orEmpty()
        }
        else -> {}
    }
    update()

    return showForm(owner, "Строка распределения", grid) {
        val type = typeBox.value
        val amounts = mutableMapOf<Uuid, RawMoney>()
        for ((currency, field) in amountFields) {
            val value = format.parse(currency, field.text)
            if (value == null) { error("Неверная сумма: ${format.name(currency)}"); return@showForm null }
            if (value.value != 0L) amounts[currency] = value
        }
        val percent = percentField.text.replace(',', '.').trim().toDoubleOrNull()
        if ((type == RuleType.PERCENT || type == RuleType.SHARE) && (percent == null || percent <= 0)) {
            error("Неверный процент"); return@showForm null
        }
        val newRule: Rule = when (type) {
            RuleType.FIXED -> FixedRule(amounts)
            RuleType.TOTAL -> {
                val total = format.parse(format.base, totalField.text)
                if (total == null) { error("Неверный итог"); return@showForm null }
                TotalRule(total, amounts, restBox.value.id.uuid)
            }
            RuleType.PERCENT -> PercentRule(percent!!, amounts, restBox.value.id.uuid)
            RuleType.SHARE -> ShareRule(percent!!, amounts, restBox.value.id.uuid)
            RuleType.SHORTAGE -> {
                val pool = poolBox.value
                val manual = format.parse(format.base, manualTotalField.text)
                if (pool == null) { error("Выберите пул"); return@showForm null }
                if (manual == null) { error("Неверная сумма"); return@showForm null }
                ShortageOfRule(pool, manual.takeIf { manualTotalField.text.isNotBlank() })
            }
        }
        val article = articleBox.value.orEmpty()
        if (type != RuleType.SHORTAGE && article.isEmpty()) { error("Укажите статью"); return@showForm null }
        // editing a row removes its "to review" mark
        Row(
            if (type == RuleType.SHORTAGE) "" else article,
            newRule,
            temporary = type != RuleType.SHORTAGE && temporaryBox.isSelected,
            comment = commentField.text.orEmpty().trim(),
        )
    }
}

internal fun showPoolDialog(owner: Window?, format: DistributionFormat, pool: Pool?, usedNames: Set<String>): Pool? {
    val grid = FormGrid()
    val nameField = TextField(pool?.name.orEmpty())
    val manualBox = CheckBox("Ручной (сумма вводится руками)").apply { isSelected = pool?.manual ?: false }
    val amountFields = format.ordered.associate { it.id.uuid to TextField(pool?.amounts?.get(it.id.uuid)?.let { m -> format.inputText(it.id.uuid, m) }.orEmpty()) }
    amountFields.forEach { (currency, field) -> installFormulaEvaluation(field) { format.digits(currency) } }
    grid.add("Название", nameField)
    grid.add("", manualBox)
    format.visible.forEach { grid.add(it.name, amountFields.getValue(it.id.uuid)) }
    return showForm(owner, "Пул", grid) {
        val name = nameField.text.orEmpty().trim()
        if (name.isEmpty() || (name != pool?.name && name in usedNames)) {
            error("Название пула должно быть уникальным и непустым"); return@showForm null
        }
        val amounts = mutableMapOf<Uuid, RawMoney>()
        for ((currency, field) in amountFields) {
            val value = format.parse(currency, field.text)
            if (value == null) { error("Неверная сумма: ${format.name(currency)}"); return@showForm null }
            if (value.value != 0L) amounts[currency] = value
        }
        Pool(name, manualBox.isSelected, amounts)
    }
}

internal fun showSectionDialog(owner: Window?, pools: List<String>, section: Section?): Section? {
    val grid = FormGrid()
    val titleField = TextField(section?.title.orEmpty())
    val poolBox = ComboBox(FXCollections.observableArrayList(pools)).apply { value = section?.pool ?: pools.firstOrNull() }
    val debtsBox = CheckBox("Секция долгов (строки создаются автоматически)").apply { isSelected = section?.kind == SectionKind.DEBTS }
    grid.add("Название", titleField)
    grid.add("Пул", poolBox)
    grid.add("", debtsBox)
    return showForm(owner, "Секция", grid) {
        val pool = poolBox.value
        if (pool == null) { error("Выберите пул"); return@showForm null }
        val kind = if (debtsBox.isSelected) SectionKind.DEBTS else SectionKind.NORMAL
        Section(titleField.text.orEmpty().trim(), pool, kind, section?.rows?.takeIf { kind == SectionKind.NORMAL }.orEmpty())
    }
}

internal fun isDebtRow(row: Row) = row.rule == DebtRule
