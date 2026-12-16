package su.nepom.budget.desktop.ui.balance

import jakarta.inject.Inject
import javafx.animation.PauseTransition
import javafx.beans.property.SimpleStringProperty
import javafx.collections.transformation.FilteredList
import javafx.css.PseudoClass
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.ContextMenu
import javafx.scene.control.MenuItem
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeTableCell
import javafx.scene.control.TreeTableColumn
import javafx.scene.control.TreeTableRow
import javafx.scene.control.TreeTableView
import javafx.scene.input.MouseButton
import javafx.scene.layout.FlowPane
import javafx.stage.Stage
import javafx.util.Duration
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.plus
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.db.Session
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.model.CurrencyObservable
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.service.SubaccountService
import su.nepom.budget.desktop.ui.WindowManager
import su.nepom.budget.desktop.ui.filter.BooleanFilterWidget
import su.nepom.budget.desktop.ui.filter.CurrencyFilterWidget
import su.nepom.budget.desktop.ui.filter.DateRangeFilterWidget
import su.nepom.budget.desktop.ui.filter.FiltersPaneController
import su.nepom.budget.desktop.ui.filter.SelectFilterWidget
import su.nepom.budget.desktop.ui.filter.TagFilterWidget
import su.nepom.budget.desktop.ui.filter.TagGroupFilterWidget
import su.nepom.budget.desktop.service.TagGroupService
import su.nepom.budget.desktop.ui.filter.TextFilterWidget
import su.nepom.budget.desktop.ui.transaction.TransactionController
import su.nepom.budget.desktop.util.formatDate
import su.nepom.budget.desktop.util.formatDateTime
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.desktop.util.fx.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow
import su.nepom.budget.desktop.util.fx.confirmAndMarkRevisionChecked
import su.nepom.budget.desktop.util.fx.confirmAndUndoRevisionChecked
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.RawTurnover
import su.nepom.budget.utils.ReservedAmount
import su.nepom.budget.utils.calculateDailyBalance
import su.nepom.budget.utils.format
import su.nepom.budget.utils.nextScheduledAfter
import su.nepom.budget.utils.toEndOfDayInstant
import su.nepom.budget.utils.toStartOfDayInstant
import su.nepom.budget.utils.withAutoRest
import java.net.URL
import java.time.LocalDate
import java.util.*

@Suppress("unused")
class BalanceController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val subaccountService: SubaccountService,
    private val windowManager: WindowManager,
    private val localSettingsService: LocalSettingsService,
    private val tagGroupService: TagGroupService,
) : Controller, Initializable, StageAwareController, Disposable {

    private class BalanceRow(
        val accounts: Set<AccountId>,
        val name: String,
        val kind: String,
        val currency: String,
        val start: String,
        val income: String,
        val expense: String,
        val end: String,
        val dailyBalance: String,
        val isGroup: Boolean = false,
        val markEnd: Boolean = false,
        // MONEY account leaf row only - lets the row factory offer the "Субсчета" context menu item
        val moneyAccount: AccountId? = null,
        // set when the account's rest doesn't match the sum of its non-hidden subaccounts
        val subaccountsMismatch: String = "",
        // "credit limit + rest", only for accounts that have a credit limit set
        val creditLimitRest: String = "",
        // revision (balance check), MONEY accounts with an active schedule only, see docs/account-check.md
        val previousRevision: String = "",
        val nextRevision: String = "",
        val revisionChecked: Boolean = false,
        val revisionScheduleActive: Boolean = false,
    )

    private val weakListeners = WeakListeners()
    private val visibleCurrencies = FilteredList(currencyService.currencies) { !it.content.hidden }

    private val refreshPause = PauseTransition(Duration.millis(200.0)).apply { setOnFinished { reload() } }

    private lateinit var filtersPaneController: FiltersPaneController
    private lateinit var dateRangeFilterWidget: DateRangeFilterWidget
    private lateinit var nameFilterWidget: TextFilterWidget
    private lateinit var ownerFilterWidget: TextFilterWidget
    private lateinit var currencyFilterWidget: CurrencyFilterWidget
    private lateinit var tagFilterWidget: TagFilterWidget
    private lateinit var kindFilterWidget: SelectFilterWidget<AccountKind>
    private lateinit var showHiddenFilterWidget: BooleanFilterWidget
    private lateinit var showSubaccountsFilterWidget: BooleanFilterWidget
    private var tagGroupFilterWidgets: List<TagGroupFilterWidget> = emptyList()

    @FXML private lateinit var filtersFlowPane: FlowPane

    // list
    @FXML private lateinit var balancesTable: TreeTableView<BalanceRow>
    @FXML private lateinit var nameColumn: TreeTableColumn<BalanceRow, String>
    @FXML private lateinit var kindColumn: TreeTableColumn<BalanceRow, String>
    @FXML private lateinit var currencyColumn: TreeTableColumn<BalanceRow, String>
    @FXML private lateinit var startColumn: TreeTableColumn<BalanceRow, String>
    @FXML private lateinit var incomeColumn: TreeTableColumn<BalanceRow, String>
    @FXML private lateinit var expenseColumn: TreeTableColumn<BalanceRow, String>
    @FXML private lateinit var endColumn: TreeTableColumn<BalanceRow, String>
    @FXML private lateinit var creditLimitRestColumn: TreeTableColumn<BalanceRow, String>
    @FXML private lateinit var dailyBalanceColumn: TreeTableColumn<BalanceRow, String>
    @FXML private lateinit var subaccountsMismatchColumn: TreeTableColumn<BalanceRow, String>
    @FXML private lateinit var previousRevisionColumn: TreeTableColumn<BalanceRow, String>
    @FXML private lateinit var nextRevisionColumn: TreeTableColumn<BalanceRow, String>

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        setupFilterPanel()
        setupTable()

        weakListeners.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow(
            dbService,
            { refreshPause.playFromStart() },
            { reload() })
    }

    override fun initialize(stage: Stage) {
        localSettingsService.bindTreeTableColumns(NAME, balancesTable)
    }

    override fun dispose() {
        weakListeners.dispose()
        refreshPause.stop()
        filtersPaneController.dispose()
    }

    private fun setupFilterPanel() {
        dateRangeFilterWidget = DateRangeFilterWidget(id = "dateRange")
        nameFilterWidget = TextFilterWidget(id = "name", label = "Название")
        ownerFilterWidget = TextFilterWidget(id = "owner", label = "Владелец")
        currencyFilterWidget = CurrencyFilterWidget(id = "currency", items = visibleCurrencies)
        tagFilterWidget = TagFilterWidget(id = "tag", items = tagGroupService.ungroupedTags)
        kindFilterWidget = SelectFilterWidget(id = "kind", label = "Тип", items = AccountKind.entries, toLabel = { it.label })
        showHiddenFilterWidget = BooleanFilterWidget(id = "showHidden", label = "Скрытые")
        showSubaccountsFilterWidget = BooleanFilterWidget(id = "showSubaccounts", label = "Показывать субсчета")
        // groups added later get their filter when the window is opened again
        tagGroupFilterWidgets = TagGroupFilterWidget.forGroups(tagGroupService.groups.map { it.content })

        filtersPaneController = FiltersPaneController(
            filtersFlowPane,
            listOf(
                dateRangeFilterWidget,
                nameFilterWidget,
                ownerFilterWidget,
                currencyFilterWidget,
                tagFilterWidget,
                kindFilterWidget,
            ) + tagGroupFilterWidgets + listOf(
                showHiddenFilterWidget,
                showSubaccountsFilterWidget,
            ),
        )
        filtersPaneController.filtersProperty.addListener { _, _, _ -> reload() }
        showHiddenFilterWidget.conditionProperty.addListener { _, _, condition ->
            visibleCurrencies.setPredicate { condition.value || !it.content.hidden }
        }
    }

    private fun setupTable() {
        balancesTable.isShowRoot = false
        balancesTable.root = TreeItem(groupRow("", emptySet()))
        listOf(nameColumn, kindColumn, currencyColumn, startColumn, incomeColumn, expenseColumn, endColumn,
            creditLimitRestColumn, dailyBalanceColumn, subaccountsMismatchColumn, previousRevisionColumn, nextRevisionColumn)
            .forEach { it.isSortable = false }
        nameColumn.setCellValueFactory { SimpleStringProperty(it.value.value.name) }
        kindColumn.setCellValueFactory { SimpleStringProperty(it.value.value.kind) }
        currencyColumn.setCellValueFactory { SimpleStringProperty(it.value.value.currency) }
        startColumn.setCellValueFactory { SimpleStringProperty(it.value.value.start) }
        incomeColumn.setCellValueFactory { SimpleStringProperty(it.value.value.income) }
        expenseColumn.setCellValueFactory { SimpleStringProperty(it.value.value.expense) }
        endColumn.setCellValueFactory { SimpleStringProperty(it.value.value.end) }
        creditLimitRestColumn.setCellValueFactory { SimpleStringProperty(it.value.value.creditLimitRest) }
        dailyBalanceColumn.setCellValueFactory { SimpleStringProperty(it.value.value.dailyBalance) }
        subaccountsMismatchColumn.setCellValueFactory { SimpleStringProperty(it.value.value.subaccountsMismatch) }
        previousRevisionColumn.setCellValueFactory { SimpleStringProperty(it.value.value.previousRevision) }
        nextRevisionColumn.setCellValueFactory { SimpleStringProperty(it.value.value.nextRevision) }

        // pale-red background when the account's "Пометка остатка" condition is met
        endColumn.setCellFactory {
            object : TreeTableCell<BalanceRow, String>() {
                private val rowItemListener = javafx.beans.value.ChangeListener<Any?> { _, _, _ -> updateMark() }

                init {
                    tableRowProperty().addListener { _, old, new ->
                        old?.itemProperty()?.removeListener(rowItemListener)
                        new?.itemProperty()?.addListener(rowItemListener)
                        updateMark()
                    }
                }

                override fun updateItem(item: String?, empty: Boolean) {
                    super.updateItem(item, empty)
                    text = if (empty) null else item
                    updateMark()
                }

                private fun updateMark() {
                    val mark = !isEmpty && (tableRow?.item as? BalanceRow)?.markEnd == true
                    pseudoClassStateChanged(MARK_REST, mark)
                }
            }
        }

        // pale-red background on the "Расхождение с субсчетами" cell whenever it has text
        subaccountsMismatchColumn.setCellFactory {
            object : TreeTableCell<BalanceRow, String>() {
                override fun updateItem(item: String?, empty: Boolean) {
                    super.updateItem(item, empty)
                    text = if (empty) null else item
                    pseudoClassStateChanged(MARK_REST, !empty && !item.isNullOrEmpty())
                }
            }
        }

        balancesTable.setRowFactory {
            object : TreeTableRow<BalanceRow>() {
                override fun updateItem(item: BalanceRow?, empty: Boolean) {
                    super.updateItem(item, empty)
                    pseudoClassStateChanged(GROUP_ROW, !empty && item?.isGroup == true)
                    contextMenu = if (!empty && item?.moneyAccount != null) accountContextMenu(item) else null
                }
            }
        }

        balancesTable.setOnMouseClicked { event ->
            if (event.button == MouseButton.PRIMARY && event.clickCount == 2) {
                balancesTable.selectionModel.selectedItem?.value?.let(::openTransactionsFor)
            }
        }
    }

    private fun accountContextMenu(row: BalanceRow): ContextMenu {
        val accountId = requireNotNull(row.moneyAccount)
        val menu = ContextMenu()
        menu.items.add(MenuItem("Субсчета").apply {
            setOnAction { windowManager.openSubaccounts(accountId, row.name) }
        })
        if (row.revisionScheduleActive) {
            menu.items.add(MenuItem("Отметить проверенным").apply {
                setOnAction { markRevisionChecked(accountId, row.name) }
            })
            menu.items.add(MenuItem("Отменить проверку").apply {
                isDisable = !row.revisionChecked
                setOnAction { cancelRevisionChecked(accountId, row.name) }
            })
        }
        return menu
    }

    // see docs/account-check.md
    private fun markRevisionChecked(accountId: AccountId, accountName: String) {
        val session = dbService.session ?: return
        confirmAndMarkRevisionChecked(revisionStateDao(session), accountId, accountName)
    }

    private fun cancelRevisionChecked(accountId: AccountId, accountName: String) {
        val session = dbService.session ?: return
        confirmAndUndoRevisionChecked(revisionStateDao(session), accountId, accountName)
    }

    private fun revisionStateDao(session: Session) =
        session.simpleObjectDao<AccountRevisionStateContent>(ObjectKind.ACCOUNT_REVISION_STATE)

    private fun openTransactionsFor(row: BalanceRow) {
        if (row.accounts.isEmpty()) return
        val (from, to) = dateRangeFilterWidget.currentRange()
        windowManager.openTransactions(
            TransactionController.InitialFilter(row.accounts, from, to)
        )
    }

    private fun visibleAccounts(): List<AccountObservable> {
        val nameFilter = nameFilterWidget.conditionProperty.value.text.lowercase()
        val ownerFilter = ownerFilterWidget.conditionProperty.value.text.lowercase()
        val currencyFilter = currencyFilterWidget.conditionProperty.value.currency
        val tagFilter = tagFilterWidget.conditionProperty.value.tag
        val kindFilter = kindFilterWidget.conditionProperty.value.value
        val showHidden = showHiddenFilterWidget.conditionProperty.value.value
        return accountService.accounts
            .filter { account ->
                (showHidden || !account.content.hidden) &&
                    (nameFilter.isEmpty() || account.content.name.lowercase().contains(nameFilter)) &&
                    (ownerFilter.isEmpty() || account.content.owner.orEmpty().lowercase().contains(ownerFilter)) &&
                    (currencyFilter == null || account.content.currency == currencyFilter) &&
                    (tagFilter == null || tagFilter in account.content.tags) &&
                    (kindFilter == null || account.content.kind == kindFilter) &&
                    tagGroupFilterWidgets.all { it.matches(account.content) }
            }
            .sortedBy { it.content.name.lowercase() }
    }

    private fun reload() {
        val session = dbService.session
        balancesTable.root.children.clear()
        if (session == null) return

        val accounts = visibleAccounts()
        if (accounts.isEmpty()) return

        val ids = accounts.mapTo(mutableSetOf()) { it.content.id }
        val (fromDate, toDate) = dateRangeFilterWidget.currentRange()
        val range = turnoverRange(fromDate, toDate)
        val forDate = toDate?.toEndOfDayInstant()

        val endRest = runAndShowError {
            session.transactionDao.accountRest(ids, forDate)
        }.getOrDefault(emptyMap())
        val turnover = runAndShowError {
            session.transactionDao.accountTurnover(ids, range)
        }.getOrDefault(emptyMap())

        val today = LocalDate.now().toKotlinLocalDate()
        val budgetIds = accounts.filter { it.content.kind == AccountKind.BUDGET }
            .mapTo(mutableSetOf()) { it.content.id }
        val reservedSums = if (budgetIds.isEmpty()) emptyMap()
        else runAndShowError {
            session.transactionDao.sumReservedByAccount(budgetIds, today)
        }.getOrDefault(emptyMap())

        // current revision (balance check) state per account - see docs/account-check.md
        val revisionStates = runAndShowError {
            revisionStateDao(session).getAll(withHidden = false)
        }.getOrDefault(emptyList()).associateBy { it.accountId }

        // non-hidden subaccounts per MONEY account - used both for the mismatch column and the nested rows
        val subaccountsByAccount: Map<AccountId, List<SubaccountContent>> = accounts
            .filter { it.content.kind == AccountKind.MONEY }
            .associate { account ->
                val id = account.content.id
                val visible = subaccountService.subaccounts.map { it.content }
                    .filter { it.accountId == id && !it.isHidden }
                id to withAutoRest(visible, endRest[id] ?: RawMoney.ZERO)
            }

        val accountData = accounts.map { account ->
            val id = account.content.id
            val currency = currencyService.currencies[account.content.currency.uuid]
            val end = endRest[id] ?: RawMoney.ZERO
            val subs = subaccountsByAccount[id].orEmpty()
            // a negative automatic rest is not counted, so it is shown as a mismatch
            val subaccountsSum = RawMoney(subs.sumOf { if (it.autoRest) maxOf(it.rest.value, 0) else it.rest.value })
            // the check only makes sense for a running (undated) rest - see the "Субсчета" feature
            val mismatch = forDate == null && subs.isNotEmpty() && subaccountsSum.value != end.value
            val schedule = account.content.revisionSchedule
            val revisionState = revisionStates[id]
            val row = makeRow(
                accounts = setOf(id),
                name = account.content.name,
                kind = account.content.kind.label,
                currencyName = currency?.content?.name ?: "-",
                currency = currency,
                end = end,
                turnover = turnover[id] ?: RawTurnover(RawMoney.ZERO, RawMoney.ZERO),
                dailyBalance = dailyBalanceText(account, end, reservedSums[id], today, currency),
                markEnd = account.content.restMark.matches(end.value),
                moneyAccount = if (account.content.kind == AccountKind.MONEY) id else null,
                subaccountsMismatch = if (mismatch) formatMoney(RawMoney(subaccountsSum.value - end.value), currency) else "",
                creditLimit = account.content.creditLimit,
                previousRevision = if (schedule.isActive) revisionState?.checkedAt?.formatDateTime() ?: "" else "",
                nextRevision = if (schedule.isActive) nextScheduledAfter(today, schedule)?.formatDate() ?: "" else "",
                revisionChecked = revisionState?.checkedAt != null,
                revisionScheduleActive = schedule.isActive,
            )
            val children = if (showSubaccountsFilterWidget.conditionProperty.value.value && forDate == null)
                subs.sortedBy { it.name.lowercase() }.map { subaccountRow(it, currency) }
            else emptyList()
            Triple(account, row, children)
        }
        val accountRows = accountData.map { (account, row, _) -> account to row }
        val subaccountChildRows = accountData.associate { (account, _, children) -> account.content.id to children }
            .filterValues { it.isNotEmpty() }

        // one row per currency used by the filtered accounts, added before the account rows
        val currencyIds = accounts.mapTo(mutableSetOf()) { it.content.currency }
        val accountsByCurrency = accounts.groupBy { it.content.currency }
        val currencyEndRest = runAndShowError {
            session.transactionDao.currencyRest(currencyIds, forDate)
        }.getOrDefault(emptyMap())
        val currencyTurnover = runAndShowError {
            session.transactionDao.currencyTurnover(currencyIds, range)
        }.getOrDefault(emptyMap())

        val currencyRows = currencyIds
            .map { currencyService.currencies[it.uuid] to it }
            .sortedBy { (currency, _) -> currency?.content?.name?.lowercase() ?: "" }
            .map { (currency, currencyId) ->
                makeRow(
                    accounts = accountsByCurrency[currencyId].orEmpty().mapTo(mutableSetOf()) { it.content.id },
                    name = currency?.content?.name ?: "-",
                    kind = "Валюта",
                    currencyName = "",
                    currency = currency,
                    end = currencyEndRest[currencyId] ?: RawMoney.ZERO,
                    turnover = currencyTurnover[currencyId] ?: RawTurnover(RawMoney.ZERO, RawMoney.ZERO),
                )
            }

        val root = balancesTable.root
        currencyRows.forEach { root.children.add(TreeItem(it)) }
        buildGroupTree(accountRows, subaccountChildRows).forEach { root.children.add(it) }
    }

    // build the account rows into a tree of groups (see the "Остатки" grouping rules)
    private fun buildGroupTree(
        accountRows: List<Pair<AccountObservable, BalanceRow>>,
        subaccountChildRows: Map<AccountId, List<BalanceRow>>,
    ): List<TreeItem<BalanceRow>> {
        val root = GroupNode("")
        for ((account, row) in accountRows) {
            val path = account.content.groupPath.ifEmpty { listOf(OTHER_GROUP) }
            var node = root
            for (name in path) node = node.children.getOrPut(name) { GroupNode(name) }
            node.accounts += account.content.orderNo to row
        }
        return root.sortedChildren().map { it.toTreeItem(subaccountChildRows) }
    }

    private class GroupNode(val name: String) {
        val children = linkedMapOf<String, GroupNode>()
        val accounts = mutableListOf<Pair<Int, BalanceRow>>() // account orderNo to its row

        // "Прочие" always last; then groups by lowest account orderNo, then by name
        fun sortedChildren(): List<GroupNode> = children.values.sortedWith(
            compareBy({ it.name == OTHER_GROUP }, { it.minOrderNo() }, { it.name.lowercase() })
        )

        private fun minOrderNo(): Int =
            (accounts.map { it.first } + children.values.map { it.minOrderNo() }).minOrNull() ?: Int.MAX_VALUE

        private fun allAccounts(): Set<AccountId> =
            accounts.flatMapTo(mutableSetOf()) { it.second.accounts } +
                children.values.flatMap { it.allAccounts() }

        fun toTreeItem(subaccountChildRows: Map<AccountId, List<BalanceRow>>): TreeItem<BalanceRow> {
            val item = TreeItem(groupRow(name, allAccounts()))
            sortedChildren().forEach { item.children.add(it.toTreeItem(subaccountChildRows)) }
            accounts.forEach { (_, row) ->
                val accountItem = TreeItem(row)
                subaccountChildRows[row.accounts.singleOrNull()]?.forEach { accountItem.children.add(TreeItem(it)) }
                accountItem.isExpanded = true
                item.children.add(accountItem)
            }
            item.isExpanded = true
            return item
        }
    }

    private fun makeRow(
        accounts: Set<AccountId>,
        name: String,
        kind: String,
        currencyName: String,
        currency: CurrencyObservable?,
        end: RawMoney,
        turnover: RawTurnover,
        dailyBalance: String = "",
        markEnd: Boolean = false,
        moneyAccount: AccountId? = null,
        subaccountsMismatch: String = "",
        creditLimit: RawMoney = RawMoney.ZERO,
        previousRevision: String = "",
        nextRevision: String = "",
        revisionChecked: Boolean = false,
        revisionScheduleActive: Boolean = false,
    ): BalanceRow {
        // turnover.income is positive, turnover.expenditure is negative
        val start = RawMoney(end.value - turnover.income.value - turnover.expenditure.value)
        return BalanceRow(
            accounts = accounts,
            name = name,
            kind = kind,
            currency = currencyName,
            start = formatMoney(start, currency),
            income = formatMoney(turnover.income, currency),
            expense = formatMoney(RawMoney(-turnover.expenditure.value), currency),
            end = formatMoney(end, currency),
            dailyBalance = dailyBalance,
            markEnd = markEnd,
            moneyAccount = moneyAccount,
            subaccountsMismatch = subaccountsMismatch,
            creditLimitRest = if (creditLimit.value != 0L)
                formatMoney(RawMoney(creditLimit.value + end.value), currency) else "",
            previousRevision = previousRevision,
            nextRevision = nextRevision,
            revisionChecked = revisionChecked,
            revisionScheduleActive = revisionScheduleActive,
        )
    }

    // a subaccount shown as a nested row under its account (see "Показывать субсчета")
    private fun subaccountRow(subaccount: SubaccountContent, currency: CurrencyObservable?): BalanceRow = BalanceRow(
        accounts = emptySet(),
        name = subaccount.name,
        kind = "",
        currency = "",
        start = "",
        income = "",
        expense = "",
        end = formatMoney(subaccount.rest, currency),
        dailyBalance = "",
        // highlighted like the row of the account
        subaccountsMismatch = if (subaccount.autoRest && subaccount.rest.value < 0) "меньше нуля" else "",
    )

    // "Остаток на день" - only for BUDGET accounts that have a replenish day set
    private fun dailyBalanceText(
        account: AccountObservable,
        end: RawMoney,
        reserved: RawMoney?,
        today: kotlinx.datetime.LocalDate,
        currency: CurrencyObservable?,
    ): String {
        if (account.content.kind != AccountKind.BUDGET) return ""
        val reservedItems = if (reserved != null && reserved.value != 0L)
            listOf(ReservedAmount(reserved, today.plus(1, DateTimeUnit.DAY))) else emptyList()
        return calculateDailyBalance(end, today, account.content.budget, reservedItems)
            ?.let { formatMoney(it, currency) } ?: ""
    }

    private fun turnoverRange(from: LocalDate?, to: LocalDate?): ClosedRange<Instant>? {
        if (from == null && to == null) return null
        val start = from?.toStartOfDayInstant() ?: Instant.DISTANT_PAST
        val end = to?.toEndOfDayInstant() ?: Instant.DISTANT_FUTURE
        return start..end
    }

    private fun formatMoney(raw: RawMoney, currency: CurrencyObservable?): String =
        raw.format(currency?.content?.digitsAfterPoint ?: 2)

    companion object {
        const val NAME = "balances"
        private const val OTHER_GROUP = "Прочие"
        private val GROUP_ROW: PseudoClass = PseudoClass.getPseudoClass("group-row")
        private val MARK_REST: PseudoClass = PseudoClass.getPseudoClass("mark-rest")

        private fun groupRow(name: String, accounts: Set<AccountId>) = BalanceRow(
            accounts = accounts,
            name = name,
            kind = "",
            currency = "",
            start = "",
            income = "",
            expense = "",
            end = "",
            dailyBalance = "",
            isGroup = true,
        )
    }
}
