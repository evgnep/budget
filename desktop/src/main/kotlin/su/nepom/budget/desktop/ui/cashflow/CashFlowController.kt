package su.nepom.budget.desktop.ui.cashflow

import jakarta.inject.Inject
import javafx.animation.PauseTransition
import javafx.beans.property.SimpleStringProperty
import javafx.collections.FXCollections
import javafx.collections.transformation.FilteredList
import javafx.collections.transformation.SortedList
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.CheckBox
import javafx.scene.control.ComboBox
import javafx.scene.control.DatePicker
import javafx.scene.control.Dialog
import javafx.scene.control.Hyperlink
import javafx.scene.control.Label
import javafx.scene.control.ListView
import javafx.scene.control.SelectionMode
import javafx.scene.control.TableColumn
import javafx.scene.control.TableRow
import javafx.scene.control.TableView
import javafx.scene.control.TextField
import javafx.scene.layout.FlowPane
import javafx.scene.layout.VBox
import javafx.stage.Stage
import javafx.util.Duration
import javafx.util.StringConverter
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.model.CashFlowPlanObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CashFlowService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.service.SubaccountService
import su.nepom.budget.desktop.ui.coverage.label
import su.nepom.budget.desktop.util.formatDate
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.desktop.util.fx.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow
import su.nepom.budget.desktop.util.fx.enableCopySelectionToClipboard
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.desktop.util.fx.setupFlexibleDateFormat
import su.nepom.budget.event.CashFlowPlanContent
import su.nepom.budget.event.CashFlowRowContent
import su.nepom.budget.event.MonthlyCashFlowSchedule
import su.nepom.budget.event.OnceCashFlowSchedule
import su.nepom.budget.event.cashFlowRowDao
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.CashFlowInput
import su.nepom.budget.utils.CashFlowLine
import su.nepom.budget.utils.CashFlowLineKind
import su.nepom.budget.utils.CashFlowRef
import su.nepom.budget.utils.CashFlowResult
import su.nepom.budget.utils.CashFlowWarning
import su.nepom.budget.utils.calculateCashFlow
import su.nepom.budget.utils.exceptionFor
import su.nepom.budget.utils.format
import java.net.URL
import java.time.LocalDate as JavaLocalDate
import java.util.*

// Rules are in docs/cash-flow.md
@Suppress("unused")
class CashFlowController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val subaccountService: SubaccountService,
    private val cashFlowService: CashFlowService,
    private val localSettingsService: LocalSettingsService,
    private val rowDialog: CashFlowRowDialog,
) : Controller, Initializable, StageAwareController, Disposable {

    private companion object {
        const val NAME = "cashFlow"
        const val SEARCH_COLOR = "#bbdefb"
    }

    /** A line of the table: a counted line, or a row which is done or deleted (it is not counted, [line] is null). */
    private class TableLine(
        val date: LocalDate,
        val description: String,
        val account: String,
        val amount: String,
        val planAmount: String,
        val balance: String,
        val marks: String,
        val line: CashFlowLine?,
        val row: CashFlowRowContent?,
        // a losing exception of an instance: only "Удалить" is possible
        val duplicate: Boolean = false,
    ) {
        val ref: CashFlowRef? get() = line?.ref ?: row?.takeIf { duplicate }?.let { CashFlowRef(it) }
        val key: String get() = (ref?.row?.uuid?.id ?: row?.uuid?.id ?: line?.subaccount?.uuid?.id ?: "") + "/" + (ref?.instance ?: "") +
            if (line?.kind == CashFlowLineKind.RESERVE) "/reserve" else ""
    }

    private val weakListeners = WeakListeners()
    private val refreshPause = PauseTransition(Duration.millis(300.0)).apply { setOnFinished { reload() } }

    private val plans = FilteredList(cashFlowService.plans) { !it.content.isHidden }
    private val plansSorted = SortedList(plans, compareBy({ it.content.orderNo }, { it.content.name.lowercase() }))

    @FXML private lateinit var planComboBox: ComboBox<CashFlowPlanObservable>
    @FXML private lateinit var horizonPicker: DatePicker
    @FXML private lateinit var refreshButton: Button
    @FXML private lateinit var todayLabel: Label
    @FXML private lateinit var initialLink: Hyperlink
    @FXML private lateinit var statusLabel: Label
    @FXML private lateinit var warningsPane: FlowPane
    @FXML private lateinit var linesTable: TableView<TableLine>
    @FXML private lateinit var dateColumn: TableColumn<TableLine, String>
    @FXML private lateinit var descriptionColumn: TableColumn<TableLine, String>
    @FXML private lateinit var accountColumn: TableColumn<TableLine, String>
    @FXML private lateinit var amountColumn: TableColumn<TableLine, String>
    @FXML private lateinit var planAmountColumn: TableColumn<TableLine, String>
    @FXML private lateinit var balanceColumn: TableColumn<TableLine, String>
    @FXML private lateinit var marksColumn: TableColumn<TableLine, String>
    @FXML private lateinit var addButton: Button
    @FXML private lateinit var addRuleButton: Button
    @FXML private lateinit var editButton: Button
    @FXML private lateinit var doneButton: Button
    @FXML private lateinit var moveButton: Button
    @FXML private lateinit var deleteButton: Button
    @FXML private lateinit var showDoneCheckbox: CheckBox
    @FXML private lateinit var showDeletedCheckbox: CheckBox
    @FXML private lateinit var searchField: TextField
    @FXML private lateinit var searchCountLabel: Label
    @FXML private lateinit var chartBox: VBox
    @FXML private lateinit var plansController: CashFlowPlansController

    private var lastResult: CashFlowResult? = null

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        setupPlans()
        horizonPicker.setupFlexibleDateFormat()
        horizonPicker.promptText = "горизонт плана"
        horizonPicker.valueProperty().addListener { _, _, _ -> reload() }
        setupTable()
        refreshButton.setOnAction { reload() }
        showDoneCheckbox.selectedProperty().addListener { _, _, _ -> reload() }
        showDeletedCheckbox.selectedProperty().addListener { _, _, _ -> reload() }
        addButton.setOnAction { addRow(monthly = false) }
        addRuleButton.setOnAction { addRow(monthly = true) }
        editButton.setOnAction { editSelected() }
        doneButton.setOnAction { doneSelected() }
        moveButton.setOnAction { moveSelected() }
        deleteButton.setOnAction { deleteSelected() }
        initialLink.setOnAction {
            initialLink.isVisited = false
            showInitialParts()
        }
        weakListeners.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow(
            dbService,
            { refreshPause.playFromStart() },
            { reload() })
    }

    override fun initialize(stage: Stage) {
        localSettingsService.bindTableColumns("$NAME.lines", linesTable)
        // FxmlService.load calls initialize(stage) only on the root controller, so nested ones get it from here
        plansController.initialize(stage)
    }

    override fun dispose() {
        weakListeners.dispose()
        refreshPause.stop()
    }

    // --- controls ---

    private fun setupPlans() {
        planComboBox.items = plansSorted
        planComboBox.converter = object : StringConverter<CashFlowPlanObservable>() {
            override fun toString(value: CashFlowPlanObservable?) = value?.content?.name ?: ""
            override fun fromString(text: String?): CashFlowPlanObservable? = null
        }
        planComboBox.valueProperty().addListener { _, _, _ ->
            // the horizon is chosen for one plan
            horizonPicker.value = null
            reload()
        }
        // select the first plan when there is none, and again when the selected plan is gone
        plansSorted.addListener(javafx.collections.ListChangeListener {
            if (planComboBox.value == null || planComboBox.value !in plansSorted) {
                planComboBox.value = plansSorted.firstOrNull()
            }
            refreshPause.playFromStart()
        })
        planComboBox.value = plansSorted.firstOrNull()
    }

    private fun setupTable() {
        dateColumn.setCellValueFactory { SimpleStringProperty(it.value.date.formatDate()) }
        descriptionColumn.setCellValueFactory { SimpleStringProperty(it.value.description) }
        accountColumn.setCellValueFactory { SimpleStringProperty(it.value.account) }
        amountColumn.setCellValueFactory { SimpleStringProperty(it.value.amount) }
        planAmountColumn.setCellValueFactory { SimpleStringProperty(it.value.planAmount) }
        balanceColumn.setCellValueFactory { SimpleStringProperty(it.value.balance) }
        marksColumn.setCellValueFactory { SimpleStringProperty(it.value.marks) }
        linesTable.setRowFactory {
            object : TableRow<TableLine>() {
                override fun updateItem(item: TableLine?, empty: Boolean) {
                    super.updateItem(item, empty)
                    val found = !empty && item != null && matchesSearch(item)
                    // the found rows have their own background, it is stronger than the yellow of uncertain rows
                    val foundStyle = if (found) " -fx-background-color: $SEARCH_COLOR;" else ""
                    style = when {
                        empty || item == null -> ""
                        item.line == null -> "-fx-text-background-color: gray; -fx-opacity: 0.6;$foundStyle"
                        item.line.belowThreshold && item.line.uncertain ->
                            "-fx-background-color: #fff59d; -fx-text-background-color: #c62828;$foundStyle"
                        item.line.belowThreshold -> "-fx-text-background-color: #c62828;$foundStyle"
                        item.line.uncertain -> "-fx-background-color: #fff59d; -fx-text-background-color: black;$foundStyle"
                        else -> foundStyle
                    }
                }
            }
        }
        searchField.promptText = "Поиск по описанию"
        searchField.textProperty().addListener { _, _, _ -> updateSearch() }
        updateSearch()
        linesTable.selectionModel.selectionMode = SelectionMode.MULTIPLE
        linesTable.enableCopySelectionToClipboard()
        linesTable.selectionModel.selectedItemProperty().addListener { _, _, _ -> updateButtons() }
        linesTable.selectionModel.selectedItems.addListener(javafx.collections.ListChangeListener { updateButtons() })
        updateButtons()
    }

    private fun searchText() = searchField.text?.trim().orEmpty()

    private fun matchesSearch(line: TableLine): Boolean {
        val text = searchText()
        return text.isNotEmpty() && line.description.contains(text, ignoreCase = true)
    }

    private fun updateSearch() {
        // refresh repaints the rows with the new style
        linesTable.refresh()
        val text = searchText()
        searchCountLabel.text = if (text.isEmpty()) "" else "Найдено: ${linesTable.items.count { matchesSearch(it) }}"
    }

    private fun updateButtons() {
        val plan = selectedPlan()
        // the row buttons work with one row only
        val selected = linesTable.selectionModel.selectedItem?.takeIf { linesTable.selectionModel.selectedItems.size == 1 }
        val active = selected?.line?.ref != null
        addButton.isDisable = plan == null
        addRuleButton.isDisable = plan == null
        editButton.isDisable = !active
        doneButton.isDisable = !active
        moveButton.isDisable = !active
        deleteButton.isDisable = !active && !(selected?.duplicate ?: false)
    }

    private fun selectedPlan(): CashFlowPlanContent? = planComboBox.value?.content

    // --- calculation ---

    private fun reload() {
        val session = dbService.session
        val plan = selectedPlan()
        if (session == null || plan == null) {
            show(null, plan)
            return
        }
        val today = JavaLocalDate.now()
        todayLabel.text = "на ${today.formatDate()}"
        val result = runAndShowError {
            val input = CashFlowInput(
                today = today.toKotlinLocalDate(),
                plan = plan,
                accounts = cashFlowService.accountsWithRests(session, today),
                subaccounts = subaccountService.subaccounts.map { it.content },
                rows = cashFlowService.rows.map { it.content },
                converter = cashFlowService.converter(session, today),
                horizon = horizonPicker.value?.toKotlinLocalDate(),
            )
            calculateCashFlow(input)
        }.getOrNull()
        show(result, plan)
    }

    private fun show(result: CashFlowResult?, plan: CashFlowPlanContent?) {
        lastResult = result
        val selectedKey = linesTable.selectionModel.selectedItem?.key
        if (result == null || plan == null) {
            linesTable.items.clear()
            updateSearch()
            initialLink.text = ""
            statusLabel.text = if (plan == null) "Создайте план на вкладке \"Планы\"" else ""
            chartBox.children.clear()
            showWarnings(emptyList())
            updateButtons()
            return
        }
        val currency = currencyService.currencies[result.currency.uuid]?.content
        val digits = currency?.digitsAfterPoint ?: 2
        val label = currency.label()
        fun money(amount: RawMoney) = "${amount.format(digits)} $label"

        initialLink.text = "Начальный остаток: ${money(result.initialBalance)}"
        val gap = result.gap
        statusLabel.text = if (gap != null) {
            "Разрыв с даты ${gap.from.formatDate()}, не хватает ${money(gap.shortage)}"
        } else {
            "Минимум ${money(result.minimum.balance)} на дату ${result.minimum.date.formatDate()}"
        }
        statusLabel.style = "-fx-font-size: 1.3em; -fx-font-weight: bold;" + if (gap != null) " -fx-text-fill: #c62828;" else ""

        val lines = result.lines.map { toTableLine(it, ::money) }
        val extra = inactiveLines(plan, result) + duplicateLines(result)
        linesTable.items.setAll((lines + extra).sortedBy { it.date })
        selectedKey?.let { key -> linesTable.items.firstOrNull { it.key == key }?.let { linesTable.selectionModel.select(it) } }
        updateSearch()

        chartBox.children.setAll(cashFlowChart(result, digits, label, result.horizon))
        showWarnings(result.warnings)
        updateButtons()
    }

    private fun toTableLine(line: CashFlowLine, money: (RawMoney) -> String): TableLine {
        val own = currencyService.currencies[line.currency.uuid]?.content
        val ownText = "${line.amount.format(own?.digitsAfterPoint ?: 2)} ${own.label()}"
        val marks = buildList {
            if (line.kind == CashFlowLineKind.REPEAT || line.kind == CashFlowLineKind.EXCEPTION) add("повтор")
            if (line.overdue) add("просрочена")
            if (line.kind == CashFlowLineKind.DEPOSIT) add("вклад")
            if (line.kind == CashFlowLineKind.RESERVE) add("бронь ${line.ownDate.formatDate()}")
            if (line.reservedOn != null) add("забронировано")
            if (line.uncertain) add("не определено")
            if (line.remind) add("напоминать")
            if (line.ref?.row?.isCardDebt == true) add("долг по карте")
        }.joinToString(", ")
        return TableLine(
            line.date, line.description, line.account?.name ?: "", ownText,
            line.amountInPlan?.let(money) ?: "нет курса", money(line.balance), marks, line, null,
        )
    }

    /** Rows which are done or deleted, shown grey if the user asked for them. */
    private fun inactiveLines(plan: CashFlowPlanContent, result: CashFlowResult): List<TableLine> {
        val showDone = showDoneCheckbox.isSelected
        val showDeleted = showDeletedCheckbox.isSelected
        if (!showDone && !showDeleted) return emptyList()
        return cashFlowService.rows.map { it.content }
            .filter { it.planId == plan.uuid }
            .filter { (showDeleted && it.isHidden) || (showDone && it.done && !it.isHidden) }
            .map { row ->
                val currency = currencyService.currencies[(row.currency ?: result.currency).uuid]?.content
                val amount = row.amount?.let { "${it.format(currency?.digitsAfterPoint ?: 2)} ${currency.label()}" } ?: "долг по карте"
                val date = when (val schedule = row.schedule) {
                    is OnceCashFlowSchedule -> schedule.date
                    is MonthlyCashFlowSchedule -> schedule.from
                }
                val marks = listOfNotNull(
                    if (row.isHidden) "удалена" else null,
                    if (row.done) "исполнена" else null,
                    if (row.isRule || row.isException) "повтор" else null,
                ).joinToString(", ")
                TableLine(date, row.description, row.account?.let { accountService.accounts[it.uuid]?.content?.name } ?: "",
                    amount, "", "", marks, null, row)
            }
    }

    /** Exceptions which lose to another one of the same instance: they are not counted, the user can delete them. */
    private fun duplicateLines(result: CashFlowResult): List<TableLine> =
        result.warnings.filterIsInstance<CashFlowWarning.DuplicateException>().flatMap { it.rows.drop(1) }.map { row ->
            val currency = currencyService.currencies[(row.currency ?: result.currency).uuid]?.content
            val amount = row.amount?.let { "${it.format(currency?.digitsAfterPoint ?: 2)} ${currency.label()}" } ?: ""
            val date = (row.schedule as? OnceCashFlowSchedule)?.date ?: row.occurrence ?: result.today
            TableLine(date, row.description, row.account?.let { accountService.accounts[it.uuid]?.content?.name } ?: "",
                amount, "", "", "дубль", null, row, duplicate = true)
        }

    // --- initial rest and warnings ---

    private fun showInitialParts() {
        val result = lastResult ?: return
        val digits = currencyService.currencies[result.currency.uuid]?.content?.digitsAfterPoint ?: 2
        val label = currencyService.currencies[result.currency.uuid]?.content.label()
        val lines = result.initialParts.map { part ->
            val account = currencyService.currencies[part.account.currency.uuid]?.content
            val own = "${part.amount.format(account?.digitsAfterPoint ?: 2)} ${account.label()}"
            val name = part.subaccount?.let { "Вклад ${it.name} (${part.account.name})" } ?: part.account.name
            val inPlan = if (part.account.currency == result.currency) "" else " = ${part.amountInPlan.format(digits)} $label"
            "$name: $own$inPlan"
        } + "Итого: ${result.initialBalance.format(digits)} $label"
        showList("Начальный остаток", lines)
    }

    /** One red link for every kind of warning with their count, the list opens by a click. */
    private fun showWarnings(warnings: List<CashFlowWarning>) {
        val links = warnings.groupBy { warningKind(it) }.map { (kind, list) ->
            Hyperlink("$kind: ${list.size}").apply {
                style = "-fx-text-fill: #c62828; -fx-underline: true;"
                setOnAction {
                    isVisited = false
                    showList(kind, list.map { warningText(it) })
                }
            }
        }
        warningsPane.children.setAll(links)
        warningsPane.isVisible = links.isNotEmpty()
        warningsPane.isManaged = links.isNotEmpty()
    }

    private fun showList(title: String, lines: List<String>) {
        val list = ListView(FXCollections.observableArrayList(lines)).apply { prefWidth = 600.0; prefHeight = 300.0 }
        Dialog<ButtonType>().apply {
            initOwner(warningsPane.scene?.window)
            this.title = title
            dialogPane.content = list
            dialogPane.buttonTypes.add(ButtonType.CLOSE)
            isResizable = true
        }.showAndWait()
    }

    private fun warningKind(warning: CashFlowWarning): String = when (warning) {
        is CashFlowWarning.NoRate -> "Нет курса"
        is CashFlowWarning.DuplicateException -> "Дубль"
        is CashFlowWarning.DepositExpired -> "Срок вклада прошёл"
        is CashFlowWarning.PlanAccountDeleted -> "Счёт плана удалён"
        is CashFlowWarning.SeveralCardDebtRows -> "Несколько строк \"долг по карте\""
        is CashFlowWarning.CardDebtOfPlanAccount -> "\"Долг по карте\" по счёту плана"
    }

    private fun warningText(warning: CashFlowWarning): String = when (warning) {
        is CashFlowWarning.NoRate ->
            "Нет курса для валюты ${currencyService.currencies[warning.currency.uuid]?.content.label()}, суммы в ней не учтены."
        is CashFlowWarning.DuplicateException ->
            "Для повтора \"${warning.rows.first().description}\" на ${warning.occurrence.formatDate()} несколько исключений, " +
                "учитывается одно."
        is CashFlowWarning.DepositExpired ->
            "Срок вклада \"${warning.account.name} / ${warning.subaccount.name}\" прошёл" +
                "${warning.subaccount.deposit?.let { " (${it.endDate.formatDate()})" } ?: ""}, проверьте в банке."
        is CashFlowWarning.PlanAccountDeleted ->
            "Счёт плана ${warning.account?.let { "\"${it.name}\"" } ?: "(не найден)"} удалён, уберите его из плана."
        is CashFlowWarning.SeveralCardDebtRows ->
            "По карте \"${accountService.accounts[warning.card.uuid]?.content?.name ?: "?"}\" несколько строк \"долг по карте\": " +
                "долг получает самая ранняя, остальные дают ноль."
        is CashFlowWarning.CardDebtOfPlanAccount ->
            "Карта \"${accountService.accounts[warning.card.uuid]?.content?.name ?: "?"}\" среди счетов плана, " +
                "строка \"долг по карте\" даёт ноль."
    }

    // --- actions ---

    private fun save(vararg rows: CashFlowRowContent) = saveAll(rows.toList())

    private fun saveAll(rows: List<CashFlowRowContent>) {
        val session = dbService.session ?: return
        runAndShowError { session.inTransaction { rows.forEach { session.cashFlowRowDao.save(it) } } }
        reload()
    }

    private fun newRow(plan: CashFlowPlanContent, monthly: Boolean): CashFlowRowContent {
        val today = JavaLocalDate.now().toKotlinLocalDate()
        val schedule = if (monthly) MonthlyCashFlowSchedule(today.dayOfMonth, today) else OnceCashFlowSchedule(today)
        return CashFlowRowContent(Uuid.generate(), plan.uuid, "", amount = RawMoney(-1), schedule = schedule)
    }

    private fun addRow(monthly: Boolean) {
        val plan = selectedPlan() ?: return
        // the amount of the new row is empty in the form
        val blank = newRow(plan, monthly).copy(amount = null, account = null)
        val created = rowDialog.edit(planComboBox.scene?.window, plan, blank, onlySingle = false, isNew = true) ?: return
        save(created)
    }

    private fun editSelected() {
        val plan = selectedPlan() ?: return
        val ref = linesTable.selectionModel.selectedItem?.ref ?: return
        val owner = planComboBox.scene?.window
        if (ref.instance == null) {
            val changed = rowDialog.edit(owner, plan, ref.row, onlySingle = ref.row.isException) ?: return
            save(changed)
            return
        }
        when (askThisOrAll("Изменить", ref)) {
            Choice.THIS -> {
                val exception = ref.row.exceptionFor(ref.instance!!)
                val changed = rowDialog.edit(owner, plan, exception, onlySingle = true) ?: return
                save(changed)
            }
            Choice.ALL -> rowDialog.edit(owner, plan, ref.row, onlySingle = false)?.let { save(withoutRewritingPast(it)) }
            Choice.CANCEL -> {}
        }
    }

    /**
     * Exceptions are tied to dates of instances. If the day of a rule with exceptions changes, the old instances
     * would appear again, so the rule starts from today.
     */
    private fun withoutRewritingPast(changed: CashFlowRowContent): CashFlowRowContent {
        val old = cashFlowService.rows[changed.uuid]?.content?.schedule as? MonthlyCashFlowSchedule ?: return changed
        val new = changed.schedule as? MonthlyCashFlowSchedule ?: return changed
        if (old.day == new.day) return changed
        if (cashFlowService.rows.none { it.content.ruleId == changed.uuid }) return changed
        val today = JavaLocalDate.now().toKotlinLocalDate()
        return if (new.from >= today) changed else changed.copy(schedule = new.copy(from = today))
    }

    private fun doneSelected() {
        val ref = linesTable.selectionModel.selectedItem?.ref ?: return
        save(ref.done())
    }

    private fun moveSelected() {
        val item = linesTable.selectionModel.selectedItem ?: return
        val ref = item.ref ?: return
        val picker = DatePicker(item.line?.ownDate?.toJavaLocalDate()).apply { setupFlexibleDateFormat() }
        val dialog = Dialog<ButtonType>().apply {
            initOwner(planComboBox.scene?.window)
            title = "Перенести"
            dialogPane.content = VBox(8.0, Label(item.description), picker).apply { setPadding(javafx.geometry.Insets(10.0)) }
            dialogPane.buttonTypes.addAll(ButtonType.OK, ButtonType.CANCEL)
        }
        if (dialog.showAndWait().orElse(null) != ButtonType.OK) return
        val date = picker.value ?: return
        save(ref.moved(date.toKotlinLocalDate()))
    }

    private fun deleteSelected() {
        val ref = linesTable.selectionModel.selectedItem?.ref ?: return
        if (ref.instance == null) {
            if (ref.row.isRule) return
            if (!confirm("Удалить строку \"${ref.row.description}\"?")) return
            save(ref.deleted())
            return
        }
        when (askThisOrAll("Удалить", ref)) {
            Choice.THIS -> save(ref.deleted())
            Choice.ALL -> deleteRule(ref.row)
            Choice.CANCEL -> {}
        }
    }

    private fun deleteRule(rule: CashFlowRowContent) {
        val exceptions = cashFlowService.rows.map { it.content }
            .filter { it.ruleId == rule.uuid && !it.isHidden && !it.done }
        var withExceptions = false
        if (exceptions.isNotEmpty()) {
            val answer = Alert(
                Alert.AlertType.CONFIRMATION,
                "Удалить и неисполненные исключения повтора (${exceptions.size})?",
                ButtonType.YES, ButtonType.NO, ButtonType.CANCEL
            ).apply { initOwner(planComboBox.scene?.window) }.showAndWait().orElse(ButtonType.CANCEL)
            if (answer == ButtonType.CANCEL) return
            withExceptions = answer == ButtonType.YES
        }
        saveAll(listOf(rule.copy(isHidden = true)) + if (withExceptions) exceptions.map { it.copy(isHidden = true) } else emptyList())
    }

    private enum class Choice { THIS, ALL, CANCEL }

    private fun askThisOrAll(action: String, ref: CashFlowRef): Choice {
        val thisButton = ButtonType("Только этот экземпляр")
        val allButton = ButtonType("Всё правило")
        val answer = Alert(
            Alert.AlertType.CONFIRMATION,
            "$action \"${ref.row.description}\" (${ref.instance?.formatDate()}): только этот экземпляр или всё правило?",
            thisButton, allButton, ButtonType.CANCEL
        ).apply { initOwner(planComboBox.scene?.window) }.showAndWait().orElse(ButtonType.CANCEL)
        return when (answer) {
            thisButton -> Choice.THIS
            allButton -> Choice.ALL
            else -> Choice.CANCEL
        }
    }

    private fun confirm(text: String): Boolean =
        Alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL)
            .apply { initOwner(planComboBox.scene?.window) }.showAndWait().orElse(null) == ButtonType.OK
}
