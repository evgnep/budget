package su.nepom.budget.desktop.ui.coverage

import jakarta.inject.Inject
import javafx.animation.PauseTransition
import javafx.beans.property.SimpleStringProperty
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Button
import javafx.scene.control.ComboBox
import javafx.scene.control.ContextMenu
import javafx.scene.control.Control
import javafx.collections.FXCollections
import javafx.scene.control.ButtonType
import javafx.scene.control.Dialog
import javafx.scene.control.Hyperlink
import javafx.scene.control.Label
import javafx.scene.control.ListView
import javafx.scene.chart.LineChart
import javafx.scene.control.CheckBox
import javafx.scene.layout.FlowPane
import javafx.scene.layout.VBox
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import su.nepom.budget.utils.CoverageOverviewRow
import su.nepom.budget.utils.coverageTimeline
import su.nepom.budget.utils.coverageTimelinesByCurrency
import javafx.scene.control.MenuItem
import javafx.scene.control.TableColumn
import javafx.scene.control.TableView
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeTableColumn
import javafx.scene.control.TreeTableView
import javafx.stage.Stage
import javafx.util.Duration
import javafx.util.StringConverter
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CoveragePoolService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.service.SubaccountService
import su.nepom.budget.desktop.service.TagGroupService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.desktop.util.fx.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.CoverageAccount
import su.nepom.budget.utils.CoverageGapGroup
import su.nepom.budget.utils.CoverageInput
import su.nepom.budget.utils.CoverageMoney
import su.nepom.budget.utils.CoverageNeed
import su.nepom.budget.utils.CoverageNeedKind
import su.nepom.budget.utils.CoverageResult
import su.nepom.budget.utils.CoverageVariant
import su.nepom.budget.utils.CoverageVariantResult
import su.nepom.budget.utils.CoverageWarning
import su.nepom.budget.utils.calculateCoverage
import su.nepom.budget.utils.format
import su.nepom.budget.utils.ratesConverter
import su.nepom.budget.utils.toEndOfDayInstant
import java.net.URL
import java.time.LocalDate
import java.util.*

// Rules are in docs/coverage.md
@Suppress("unused")
class CoverageController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val subaccountService: SubaccountService,
    private val tagGroupService: TagGroupService,
    private val coveragePoolService: CoveragePoolService,
    private val localSettingsService: LocalSettingsService,
) : Controller, Initializable, StageAwareController, Disposable {

    private companion object {
        const val NAME = "coverage"
        const val MAX_EXPANDED_NEEDS = 5
    }

    /** A row of the tree of gaps. */
    /** [account] is set for rows of needs and money, its coverage settings can be changed from the menu. */
    private class GapRow(
        val name: String,
        val date: String = "",
        val amount: String = "",
        val account: AccountContent? = null,
    )

    private class OverviewRow(val date: String, val needed: String, val available: String, val difference: String)

    private class NeedRow(
        val pool: String,
        val account: String,
        val priority: String,
        val date: String,
        val amount: String,
        val tags: String,
        val accountContent: AccountContent,
    )

    private class MoneyRow(
        val account: String,
        val subaccount: String,
        val availableFrom: String,
        val early: String,
        val amount: String,
        val accountContent: AccountContent,
    )

    private val weakListeners = WeakListeners()
    private val refreshPause = PauseTransition(Duration.millis(300.0)).apply { setOnFinished { reload() } }

    @FXML private lateinit var targetCurrencyComboBox: ComboBox<CurrencyContent>
    @FXML private lateinit var refreshButton: Button
    @FXML private lateinit var todayLabel: Label
    @FXML private lateinit var statusLabel: Label
    @FXML private lateinit var strictLabel: Label
    @FXML private lateinit var strictEarlyLabel: Label
    @FXML private lateinit var exchangeLabel: Label
    @FXML private lateinit var exchangeEarlyLabel: Label
    @FXML private lateinit var freeLabel: Label
    @FXML private lateinit var warningsPane: FlowPane
    @FXML private lateinit var earlyChartsCheckbox: CheckBox
    @FXML private lateinit var chartsBox: VBox

    private var lastInput: CoverageInput? = null
    private var lastResult: CoverageResult? = null

    @FXML private lateinit var gapTree: TreeTableView<GapRow>
    @FXML private lateinit var gapNameColumn: TreeTableColumn<GapRow, String>
    @FXML private lateinit var gapDateColumn: TreeTableColumn<GapRow, String>
    @FXML private lateinit var gapAmountColumn: TreeTableColumn<GapRow, String>

    @FXML private lateinit var overviewTable: TableView<OverviewRow>
    @FXML private lateinit var overviewDateColumn: TableColumn<OverviewRow, String>
    @FXML private lateinit var overviewNeededColumn: TableColumn<OverviewRow, String>
    @FXML private lateinit var overviewAvailableColumn: TableColumn<OverviewRow, String>
    @FXML private lateinit var overviewDifferenceColumn: TableColumn<OverviewRow, String>

    @FXML private lateinit var needsTable: TableView<NeedRow>
    @FXML private lateinit var needPoolColumn: TableColumn<NeedRow, String>
    @FXML private lateinit var needAccountColumn: TableColumn<NeedRow, String>
    @FXML private lateinit var needPriorityColumn: TableColumn<NeedRow, String>
    @FXML private lateinit var needDateColumn: TableColumn<NeedRow, String>
    @FXML private lateinit var needAmountColumn: TableColumn<NeedRow, String>
    @FXML private lateinit var needTagsColumn: TableColumn<NeedRow, String>

    @FXML private lateinit var moneyTable: TableView<MoneyRow>
    @FXML private lateinit var moneyAccountColumn: TableColumn<MoneyRow, String>
    @FXML private lateinit var moneySubaccountColumn: TableColumn<MoneyRow, String>
    @FXML private lateinit var moneyAvailableFromColumn: TableColumn<MoneyRow, String>
    @FXML private lateinit var moneyEarlyColumn: TableColumn<MoneyRow, String>
    @FXML private lateinit var moneyAmountColumn: TableColumn<MoneyRow, String>

    @FXML private lateinit var poolsController: CoveragePoolsController

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        setupTargetCurrency()
        setupTables()
        refreshButton.setOnAction { reload() }
        earlyChartsCheckbox.selectedProperty().addListener { _, _, _ -> showCharts() }
        weakListeners.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow(
            dbService,
            { refreshPause.playFromStart() },
            { reload() })
    }

    override fun initialize(stage: Stage) {
        localSettingsService.bindTableColumns("$NAME.overview", overviewTable)
        localSettingsService.bindTableColumns("$NAME.needs", needsTable)
        localSettingsService.bindTableColumns("$NAME.money", moneyTable)
        localSettingsService.bindTreeTableColumns("$NAME.gaps", gapTree)
        // FxmlService.load calls initialize(stage) only on the root controller, so nested ones get it from here
        poolsController.initialize(stage)
    }

    override fun dispose() {
        weakListeners.dispose()
        refreshPause.stop()
    }

    // currencies are taken when the window is opened
    private fun setupTargetCurrency() {
        val currencies = currencyService.currencies.map { it.content }.filter { !it.hidden }.sortedBy { it.name.lowercase() }
        targetCurrencyComboBox.items.setAll(currencies)
        targetCurrencyComboBox.converter = object : StringConverter<CurrencyContent>() {
            override fun toString(value: CurrencyContent?) = value?.name ?: ""
            override fun fromString(text: String?): CurrencyContent? = null
        }
        targetCurrencyComboBox.value = currencies.firstOrNull { it.officialCode.equals("USD", ignoreCase = true) }
            ?: currencies.firstOrNull()
        targetCurrencyComboBox.valueProperty().addListener { _, _, _ -> reload() }
    }

    private fun setupTables() {
        gapNameColumn.setCellValueFactory { SimpleStringProperty(it.value.value.name) }
        gapDateColumn.setCellValueFactory { SimpleStringProperty(it.value.value.date) }
        gapAmountColumn.setCellValueFactory { SimpleStringProperty(it.value.value.amount) }
        gapTree.root = TreeItem(GapRow(""))

        overviewDateColumn.setCellValueFactory { SimpleStringProperty(it.value.date) }
        overviewNeededColumn.setCellValueFactory { SimpleStringProperty(it.value.needed) }
        overviewAvailableColumn.setCellValueFactory { SimpleStringProperty(it.value.available) }
        overviewDifferenceColumn.setCellValueFactory { SimpleStringProperty(it.value.difference) }

        needPoolColumn.setCellValueFactory { SimpleStringProperty(it.value.pool) }
        needAccountColumn.setCellValueFactory { SimpleStringProperty(it.value.account) }
        needPriorityColumn.setCellValueFactory { SimpleStringProperty(it.value.priority) }
        needDateColumn.setCellValueFactory { SimpleStringProperty(it.value.date) }
        needAmountColumn.setCellValueFactory { SimpleStringProperty(it.value.amount) }
        needTagsColumn.setCellValueFactory { SimpleStringProperty(it.value.tags) }

        moneyAccountColumn.setCellValueFactory { SimpleStringProperty(it.value.account) }
        moneySubaccountColumn.setCellValueFactory { SimpleStringProperty(it.value.subaccount) }
        moneyAvailableFromColumn.setCellValueFactory { SimpleStringProperty(it.value.availableFrom) }
        moneyEarlyColumn.setCellValueFactory { SimpleStringProperty(it.value.early) }
        moneyAmountColumn.setCellValueFactory { SimpleStringProperty(it.value.amount) }

        addCoverageMenu(gapTree) { gapTree.selectionModel.selectedItem?.value?.account }
        addCoverageMenu(needsTable) { needsTable.selectionModel.selectedItem?.accountContent }
        addCoverageMenu(moneyTable) { moneyTable.selectionModel.selectedItem?.accountContent }
    }

    private fun addCoverageMenu(control: Control, selected: () -> AccountContent?) {
        val item = MenuItem("Обеспечение счёта...")
        item.setOnAction { selected()?.let { editCoverage(it) } }
        control.contextMenu = ContextMenu(item).apply { setOnShowing { item.isDisable = selected() == null } }
    }

    private fun editCoverage(account: AccountContent) {
        // the row can be older than the account
        val current = accountService.accounts[account.uuid]?.content ?: return
        val changed = editCoverageSettings(gapTree.scene?.window, current) ?: return
        val session = dbService.session ?: return
        runAndShowError { session.accountDao.save(changed) }
    }

    private fun reload() {
        val session = dbService.session
        val target = targetCurrencyComboBox.value
        if (session == null || target == null) {
            lastInput = null
            show(null, target)
            return
        }
        val today = LocalDate.now()
        todayLabel.text = "на ${today.toKotlinLocalDate().formatDate()}"

        val accounts = accountService.accounts.map { it.content }
        val rests = runAndShowError {
            session.transactionDao.accountRest(accounts.mapTo(mutableSetOf()) { it.id }, today.toEndOfDayInstant())
        }.getOrDefault(emptyMap())
        val rates = runAndShowError {
            session.simpleObjectDao<CurrenciesExchangeRatesContent>(ObjectKind.CURRENCY_EXCHANGE_RATE)
                .getAll(withHidden = true)
                .filter { !it.date.isAfter(today) }
                .maxByOrNull { it.date }
        }.getOrNull()

        val input = CoverageInput(
            today = today.toKotlinLocalDate(),
            accounts = accounts.map { CoverageAccount(it, rests[it.id] ?: RawMoney.ZERO) },
            subaccounts = subaccountService.subaccounts.map { it.content },
            pools = coveragePoolService.pools.map { it.content },
            tagGroups = tagGroupService.groups.map { it.content },
            targetCurrency = target.id,
            converter = ratesConverter(currencyService.currencies.map { it.content }, rates),
        )
        lastInput = input
        show(runAndShowError { calculateCoverage(input) }.getOrNull(), target)
    }

    private fun show(result: CoverageResult?, target: CurrencyContent?) {
        lastResult = result
        showCharts()
        val variants = result?.variants.orEmpty()
        strictLabel.text = variantText(variants[CoverageVariant.STRICT], result != null)
        strictEarlyLabel.text = variantText(variants[CoverageVariant.STRICT_EARLY], result != null)
        exchangeLabel.text = variantText(variants[CoverageVariant.EXCHANGE], result != null)
        exchangeEarlyLabel.text = variantText(variants[CoverageVariant.EXCHANGE_EARLY], result != null)
        freeLabel.text = variants[CoverageVariant.STRICT]?.let { "Свободно: " + amounts(it.free) } ?: ""
        statusLabel.text = statusText(result)

        showWarnings(result?.warnings.orEmpty())

        showGaps(result?.gapGroups, result != null)
        val targetId = target?.id
        overviewNeededColumn.text = "Нужно к дате" + (target?.let { ", ${it.label()}" } ?: "")
        overviewTable.items.setAll(result?.overview.orEmpty().map { row ->
            OverviewRow(
                row.date.formatDate(),
                targetId?.let { money(row.needed, it, withCurrency = false) } ?: "",
                targetId?.let { money(row.available, it, withCurrency = false) } ?: "",
                targetId?.let { money(row.difference, it, withCurrency = false) } ?: "",
            )
        })
        needsTable.items.setAll(result?.needs.orEmpty().sortedBy { it.date }.map { need ->
            NeedRow(poolName(need), needAccountName(need), priorityText(need), need.date.formatDate(),
                money(need.amount, need.currency), need.allowedTags.joinToString(", "), need.account)
        })
        moneyTable.items.setAll(result?.money.orEmpty().sortedBy { it.availableFrom }.map { item ->
            MoneyRow(item.account.name, item.subaccount?.name ?: "", item.availableFrom.formatDate(),
                if (item.earlyWithdrawal) "да" else "", money(item.amount, item.currency), item.account)
        })
    }

    /** The total in the target currency first, then every currency: with a shortage first, then by name. */
    private fun showCharts() {
        val result = lastResult
        val input = lastInput
        if (result == null || input == null) {
            chartsBox.children.clear()
            return
        }
        val early = earlyChartsCheckbox.isSelected
        val today = input.today
        val byCurrency = coverageTimelinesByCurrency(result, today, early)
        val total = coverageTimeline(result.needs, result.money, today, early) { amount, currency ->
            input.converter.convert(amount, currency, input.targetCurrency)?.value ?: 0L
        }
        val lastDate = (byCurrency.values.flatten() + total).maxOfOrNull { it.date } ?: today
        val to = maxOf(lastDate, today).plus(1, DateTimeUnit.MONTH)

        fun currency(id: CurrencyId) = currencyService.currencies[id.uuid]?.content
        fun title(name: String, rows: List<CoverageOverviewRow>): String {
            val short = rows.firstOrNull { it.difference.value < 0 } ?: return name
            return "$name - не хватает с ${short.date.formatDate()}"
        }

        val charts = mutableListOf<LineChart<Number, Number>>()
        val target = currency(input.targetCurrency)
        val noRate = result.warnings.any { it is CoverageWarning.NoRate }
        charts += coverageChart(title("Итого в ${target.label()}" + if (noRate) " (без валют без курса)" else "", total),
            total, target?.digitsAfterPoint ?: 2, target.label(), today, to)
        byCurrency.entries
            .sortedWith(compareBy({ (_, rows) -> rows.none { it.difference.value < 0 } }, { (id, _) -> currency(id)?.name ?: "" }))
            .forEach { (id, rows) ->
                val content = currency(id)
                charts += coverageChart(title("${content?.name ?: "?"}, ${content.label()}", rows), rows,
                    content?.digitsAfterPoint ?: 2, content.label(), today, to)
            }
        chartsBox.children.setAll(charts)
    }

    private fun statusText(result: CoverageResult?): String {
        val strict = result?.variants?.get(CoverageVariant.STRICT) ?: return ""
        if (strict.gap.isEmpty()) return "Бюджет обеспечен"
        val early = result.variants[CoverageVariant.STRICT_EARLY]
        val hint = if (early != null && early.gap.isEmpty()) " Можно закрыть досрочным снятием вкладов." else ""
        return "Не хватает: ${amounts(strict.gap)}.$hint"
    }

    private fun variantText(variant: CoverageVariantResult?, calculated: Boolean): String = when {
        !calculated -> ""
        variant == null -> "нет курса"
        variant.gap.isEmpty() -> "разрыва нет"
        else -> amounts(variant.gap) +
            (variant.gapInTarget?.takeIf { variant.gap.size > 1 }?.let { " (всего ${money(it, targetCurrencyComboBox.value.id)})" } ?: "")
    }

    private fun showGaps(groups: List<CoverageGapGroup>?, calculated: Boolean) {
        val root = TreeItem(GapRow(""))
        if (calculated && groups.isNullOrEmpty()) root.children += TreeItem(GapRow("Разрывов нет"))
        // the first date when money is short
        fun firstDate(group: CoverageGapGroup) = group.needs.minOfOrNull { it.date }
        groups.orEmpty().sortedWith(compareBy(nullsLast()) { firstDate(it) }).forEach { group ->
            val item = TreeItem(
                GapRow(
                    "Не хватает: потребностям группы нужно ${money(group.needAmount, group.currency)}, " +
                        "подходящих денег ${money(group.moneyAmount, group.currency)}",
                    date = firstDate(group)?.formatDate() ?: "",
                    amount = money(group.shortage, group.currency),
                )
            )
            val short = TreeItem(GapRow("Не хватает (${group.needs.size})"))
            group.needs.forEach { gapNeed ->
                val need = gapNeed.need
                short.children += TreeItem(GapRow("${needName(need)}, нужно ${money(need.amount, need.currency)}",
                    need.date.formatDate(), money(gapNeed.shortage, need.currency), need.account))
            }
            short.isExpanded = group.needs.size <= MAX_EXPANDED_NEEDS
            item.children += short
            if (group.covered.isNotEmpty()) {
                item.children += needsItem("Обеспечены, заняли эти деньги (${group.covered.size})", group.covered)
            }
            val money = TreeItem(GapRow("Подходящие деньги"))
            if (group.money.isEmpty()) money.children += TreeItem(GapRow("нет"))
            group.money.forEach { m ->
                money.children += TreeItem(GapRow(moneyName(m), m.availableFrom.formatDate(), money(m.amount, m.currency),
                    m.account))
            }
            money.isExpanded = group.money.size <= MAX_EXPANDED_NEEDS
            item.children += money
            item.isExpanded = true
            root.children += item
        }
        gapTree.root = root
    }

    private fun needsItem(name: String, needs: List<CoverageNeed>): TreeItem<GapRow> {
        val item = TreeItem(GapRow(name))
        needs.forEach { need ->
            item.children += TreeItem(GapRow(needName(need), need.date.formatDate(), money(need.amount, need.currency),
                need.account))
        }
        return item
    }

    private fun needName(need: CoverageNeed): String {
        val priority = if (need.kind == CoverageNeedKind.BUDGET) ", приоритет ${need.priority}" else ""
        return "${poolName(need)} / ${needAccountName(need)}$priority"
    }

    private fun priorityText(need: CoverageNeed) =
        if (need.kind == CoverageNeedKind.DEBT) "долг" else need.priority.toString()

    private fun poolName(need: CoverageNeed): String = when (need.kind) {
        CoverageNeedKind.DEBT -> "Долг"
        CoverageNeedKind.BUDGET -> need.pool?.name ?: "без пула"
    }

    private fun needAccountName(need: CoverageNeed) = need.account.name

    private fun moneyName(money: CoverageMoney) =
        money.account.name + (money.subaccount?.let { " / ${it.name}" } ?: "")

    /** One red link for every kind of warning with their count, the list opens by a click. */
    private fun showWarnings(warnings: List<CoverageWarning>) {
        val links = warnings.groupBy { warningKind(it) }.map { (kind, list) ->
            Hyperlink("$kind: ${list.size}").apply {
                style = "-fx-text-fill: #c62828; -fx-underline: true;"
                setOnAction {
                    isVisited = false
                    showWarningList(kind, list.map { warningText(it) })
                }
            }
        }
        warningsPane.children.setAll(links)
        warningsPane.isVisible = links.isNotEmpty()
        warningsPane.isManaged = links.isNotEmpty()
    }

    private fun showWarningList(title: String, lines: List<String>) {
        val list = ListView(FXCollections.observableArrayList(lines)).apply { prefWidth = 600.0; prefHeight = 300.0 }
        Dialog<ButtonType>().apply {
            initOwner(warningsPane.scene?.window)
            this.title = title
            dialogPane.content = list
            dialogPane.buttonTypes.add(ButtonType.CLOSE)
            isResizable = true
        }.showAndWait()
    }

    private fun warningKind(warning: CoverageWarning): String = when (warning) {
        is CoverageWarning.AccountInSeveralPools -> "Счёт в нескольких пулах"
        is CoverageWarning.SubaccountsExceedRest -> "Субсчета больше остатка"
        is CoverageWarning.NoRate -> "Нет курса"
        is CoverageWarning.DepositExpired -> "Срок вклада прошёл"
        is CoverageWarning.Overspend -> "Перерасход"
        is CoverageWarning.NotAccumulated -> "Не накоплено"
    }

    private fun warningText(warning: CoverageWarning): String = when (warning) {
        is CoverageWarning.AccountInSeveralPools ->
            "Счёт \"${warning.account.name}\" в нескольких пулах: ${warning.pools.joinToString { it.name }}. Учитывается первый."
        is CoverageWarning.SubaccountsExceedRest ->
            "Субсчета счёта \"${warning.account.name}\" больше его остатка на ${money(warning.excess, warning.account.currency)}."
        is CoverageWarning.NoRate -> "Нет курса для валюты ${currencyName(warning.currency)}."
        is CoverageWarning.DepositExpired ->
            "Срок вклада \"${warning.account.name} / ${warning.subaccount.name}\" прошёл" +
                "${warning.subaccount.deposit?.let { " (${it.endDate.formatDate()})" } ?: ""}, проверьте в банке."
        is CoverageWarning.Overspend ->
            "Перерасход по счёту \"${warning.account.name}\": ${money(warning.amount, warning.account.currency)}."
        is CoverageWarning.NotAccumulated ->
            "Пул \"${warning.pool.name}\": не накоплено ${money(warning.amount, warning.currency)}."
    }

    private fun amounts(map: Map<CurrencyId, RawMoney>): String =
        if (map.isEmpty()) "0" else map.entries.joinToString(", ") { (currency, amount) -> money(amount, currency) }

    private fun currencyName(id: CurrencyId) = currencyService.currencies[id.uuid]?.content.label()

    private fun money(amount: RawMoney, currency: CurrencyId, withCurrency: Boolean = true): String {
        val content = currencyService.currencies[currency.uuid]?.content
        val text = amount.format(content?.digitsAfterPoint ?: 2)
        return if (withCurrency) "$text ${content.label()}" else text
    }
}
