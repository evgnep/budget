package su.nepom.budget.desktop.ui.deposit

import jakarta.inject.Inject
import javafx.animation.PauseTransition
import javafx.application.Platform
import javafx.beans.binding.Bindings
import javafx.beans.property.ReadOnlyObjectWrapper
import javafx.collections.ListChangeListener
import javafx.collections.transformation.FilteredList
import javafx.collections.transformation.SortedList
import javafx.css.PseudoClass
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.SplitPane
import javafx.scene.control.TableCell
import javafx.scene.control.TableColumn
import javafx.scene.control.TableRow
import javafx.scene.control.TableView
import javafx.scene.layout.FlowPane
import javafx.stage.Stage
import javafx.util.Callback
import javafx.util.Duration
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.db.Db
import su.nepom.budget.desktop.model.SubaccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.service.SubaccountService
import su.nepom.budget.desktop.service.TagGroupService
import su.nepom.budget.desktop.ui.coverage.formatDate
import su.nepom.budget.desktop.ui.coverage.label
import su.nepom.budget.desktop.ui.filter.AccountsFilterWidget
import su.nepom.budget.desktop.ui.filter.BooleanFilterWidget
import su.nepom.budget.desktop.ui.filter.CurrencyFilterWidget
import su.nepom.budget.desktop.ui.filter.FiltersPaneController
import su.nepom.budget.desktop.ui.filter.SelectFilterWidget
import su.nepom.budget.desktop.ui.filter.TagGroupFilterWidget
import su.nepom.budget.desktop.ui.filter.TextFilterWidget
import su.nepom.budget.desktop.ui.subaccount.SubaccountDetailController
import su.nepom.budget.desktop.ui.transaction.AccountPicker
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.MasterDetailFormDriver
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.DepositInfo
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.plus
import su.nepom.budget.utils.daysLeft
import su.nepom.budget.utils.expectedIncome
import su.nepom.budget.utils.format
import su.nepom.budget.utils.withAutoRests
import java.net.URL
import java.util.*

/** All deposits of all accounts with the form of the selected one. See docs/deposits.md. */
@Suppress("unused")
class DepositsController @Inject constructor(
    private val subaccountService: SubaccountService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val tagGroupService: TagGroupService,
    private val accountPicker: AccountPicker,
    private val localSettingsService: LocalSettingsService,
    private val dbService: DbService,
) : Controller, Initializable, StageAwareController, Disposable {

    private var initialSelection: Uuid? = null

    private val weakListeners = WeakListeners()
    private val refreshPause = PauseTransition(Duration.millis(200.0)).apply { setOnFinished { refreshAutoRests() } }

    // computed rests of automatic subaccounts
    private var autoRests: Map<Uuid, RawMoney> = emptyMap()

    private lateinit var filtersPaneController: FiltersPaneController
    private lateinit var nameFilterWidget: TextFilterWidget
    private lateinit var ownerFilterWidget: TextFilterWidget
    private lateinit var accountsFilterWidget: AccountsFilterWidget
    private lateinit var currencyFilterWidget: CurrencyFilterWidget
    private lateinit var replenishmentFilterWidget: SelectFilterWidget<Boolean>
    private lateinit var freeWithdrawalFilterWidget: SelectFilterWidget<Boolean>
    private lateinit var showPlainFilterWidget: BooleanFilterWidget
    private lateinit var showHiddenFilterWidget: BooleanFilterWidget
    private var tagGroupFilterWidgets: List<TagGroupFilterWidget> = emptyList()

    @FXML private lateinit var depositsSplitter: SplitPane
    @FXML private lateinit var filtersFlowPane: FlowPane
    @FXML private lateinit var createNewButton: Button
    @FXML private lateinit var depositsTableView: TableView<SubaccountObservable>
    @FXML private lateinit var accountColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var nameColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var restColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var currencyColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var rateColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var endDateColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var daysLeftColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var incomeColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var autoRenewalColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var replenishmentColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var freeWithdrawalColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var earlyWithdrawalColumn: TableColumn<SubaccountObservable, SubaccountContent>
    @FXML private lateinit var totalsLabel: Label
    @FXML private lateinit var accountNameLabel: Label
    @FXML private lateinit var subaccountDetailController: SubaccountDetailController

    private lateinit var filtered: FilteredList<SubaccountObservable>
    private val visibleCurrencies = FilteredList(currencyService.currencies) { !it.content.hidden }

    private val today: LocalDate get() = java.time.LocalDate.now().toKotlinLocalDate()

    // set by the window manager before the fxml is fully loaded, so it is ready when initialize() runs
    fun configure(selected: Uuid?) {
        initialSelection = selected
    }

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        setupColumns()
        setupRows()

        filtered = FilteredList(subaccountService.subaccounts)
        val sorted = SortedList(filtered)
        val byEndDate = compareBy<SubaccountObservable, LocalDate?>(nullsLast()) { it.content.deposit?.endDate }
            .thenBy { it.content.name.lowercase() }
        // plain subaccounts are always after deposits, whatever column the table is sorted by
        sorted.comparatorProperty().bind(Bindings.createObjectBinding({
            compareBy<SubaccountObservable> { it.content.deposit == null }
                .then(depositsTableView.comparator ?: byEndDate)
        }, depositsTableView.comparatorProperty()))
        depositsTableView.sortPolicy = Callback { true }
        depositsTableView.items = sorted

        val detail = subaccountDetailController
        // the driver gets its own button: a new deposit needs an account first
        val newItemButton = Button()
        MasterDetailFormDriver(
            depositsTableView.selectionModel,
            detail.formDriver,
            newItemButton,
            sameDetail = { a, b -> a === b },
            onDetailChanged = { item -> showAccountName(item?.content?.accountId) },
        )
        createNewButton.setOnAction { createNew(newItemButton) }
    }

    // filters are set up here: the account picker needs the window
    override fun initialize(stage: Stage) {
        setupFilters(stage)
        filtered.addListener(ListChangeListener { updateTotals() })
        accountService.accounts.addListener(weakListeners(ListChangeListener { onAccountsChanged() }))
        currencyService.currencies.addListener(weakListeners(ListChangeListener { onAccountsChanged() }))
        applyFilter()
        select(initialSelection)

        subaccountService.subaccounts.addListener(
            weakListeners(ListChangeListener<SubaccountObservable> { refreshPause.playFromStart() })
        )
        weakListeners.addListenerAndCallNow(dbService.sessionProperty) { _, _, session ->
            if (session != null) {
                weakListeners.subscribe(session.db, Db.SubscribeKind.TRANSACTION, Db.SubscribeKind.ACCOUNT) {
                    Platform.runLater { refreshPause.playFromStart() }
                }
            }
            refreshAutoRests()
        }

        localSettingsService.bindSplitPane(stage, NAME, depositsSplitter)
        localSettingsService.bindTableColumns(NAME, depositsTableView)
    }

    private fun setupFilters(stage: Stage) {
        // a filter can remove the selected row, so a pending edit is resolved first
        val guard = { subaccountDetailController.formDriver.requestLeaveEdit() }
        nameFilterWidget = TextFilterWidget(id = "name", label = "Название")
        ownerFilterWidget = TextFilterWidget(id = "owner", label = "Владелец")
        accountsFilterWidget = AccountsFilterWidget(
            id = "accounts",
            accountPicker = accountPicker,
            accountService = accountService,
            owner = stage,
            guard = guard,
            kind = AccountKind.MONEY,
        )
        currencyFilterWidget = CurrencyFilterWidget(id = "currency", items = visibleCurrencies)
        replenishmentFilterWidget = permissionFilter("replenishment", "Пополнять")
        freeWithdrawalFilterWidget = permissionFilter("freeWithdrawal", "Снимать")
        tagGroupFilterWidgets = TagGroupFilterWidget.forGroups(
            tagGroupService.groups.map { it.content }.filter { AccountKind.MONEY in it.accountKinds }
        )
        showPlainFilterWidget = BooleanFilterWidget(id = "showPlain", label = "Показывать обычные субсчета")
        showHiddenFilterWidget = BooleanFilterWidget(id = "showHidden", label = "Скрытые")

        filtersPaneController = FiltersPaneController(
            filtersFlowPane,
            listOf(nameFilterWidget, ownerFilterWidget, accountsFilterWidget, currencyFilterWidget) +
                tagGroupFilterWidgets + listOf(
                replenishmentFilterWidget,
                freeWithdrawalFilterWidget,
                showPlainFilterWidget,
                showHiddenFilterWidget,
            ),
            guard = guard,
        )
        filtersPaneController.filtersProperty.addListener { _, _, _ -> applyFilter() }
        showHiddenFilterWidget.conditionProperty.addListener { _, _, condition ->
            visibleCurrencies.setPredicate { condition.value || !it.content.hidden }
        }
    }

    private fun permissionFilter(id: String, label: String) = SelectFilterWidget(
        id = id,
        label = label,
        items = listOf(true, false),
        toLabel = { if (it) "можно" else "нельзя" },
        allLabel = "все равно",
        width = 110.0,
    )

    override fun dispose() {
        weakListeners.dispose()
        refreshPause.stop()
        filtersPaneController.dispose()
    }

    private fun refreshAutoRests() {
        val session = dbService.session ?: return
        val subaccounts = subaccountService.subaccounts.map { it.content }
        autoRests = runAndShowError {
            withAutoRests(subaccounts) { session.transactionDao.accountRest(it, null) }
        }.getOrDefault(emptyList()).filter { it.autoRest }.associate { it.id to it.rest }
        depositsTableView.refresh()
        updateTotals()
    }

    private fun restOf(content: SubaccountContent): RawMoney = autoRests[content.id] ?: content.rest

    private fun select(uuid: Uuid?) {
        uuid ?: return
        val row = depositsTableView.items.firstOrNull { it.uuid == uuid } ?: return
        depositsTableView.selectionModel.select(row)
        depositsTableView.scrollTo(row)
    }

    private fun createNew(newItemButton: Button) {
        // a pending edit must be saved before the account of new subaccounts changes
        if (!subaccountDetailController.formDriver.requestLeaveEdit()) return
        val accountId = accountPicker.pick(createNewButton.scene.window, multi = false, kind = AccountKind.MONEY)
            ?.singleOrNull() ?: return
        subaccountDetailController.configure(accountId, newIsDeposit = true)
        newItemButton.fire()
        showAccountName(accountId)
    }

    private fun showAccountName(accountId: AccountId?) {
        accountNameLabel.text = accountId?.let(::accountOf)?.name ?: ""
    }

    private fun accountOf(accountId: AccountId): AccountContent? = accountService.accounts[accountId.uuid]?.content

    private fun currencyOf(content: SubaccountContent): CurrencyContent? =
        accountOf(content.accountId)?.let { currencyService.currencies[it.currency.uuid]?.content }

    private fun money(amount: RawMoney, currency: CurrencyContent?): String =
        amount.format(currency?.digitsAfterPoint ?: 2)

    private fun setupColumns() {
        setup(accountColumn, { accountOf(it.accountId)?.name?.lowercase() }) { accountOf(it.accountId)?.name ?: "" }
        setup(nameColumn, { it.name.lowercase() }) { it.name }
        setup(restColumn, { restOf(it).value }) { money(restOf(it), currencyOf(it)) }
        setup(currencyColumn, { currencyOf(it).label() }) { currencyOf(it).label() }
        setup(rateColumn, { it.deposit?.rate }) { content ->
            val deposit = content.deposit
            val rate = deposit?.rate?.let(::formatRate) ?: ""
            if (deposit?.floatingRate == true) "$rate плавающая".trim() else rate
        }
        setup(endDateColumn, { it.deposit?.endDate }) { it.deposit?.endDate?.formatDate() ?: "" }
        setup(daysLeftColumn, { it.deposit?.endDate }) { it.deposit?.daysLeft(today)?.toString() ?: "" }
        setup(incomeColumn, { it.deposit?.expectedIncome(restOf(it))?.value }) { content ->
            content.deposit?.expectedIncome(restOf(content))?.let { money(it, currencyOf(content)) } ?: ""
        }
        flag(autoRenewalColumn) { it.autoRenewal }
        flag(replenishmentColumn) { it.replenishment }
        flag(freeWithdrawalColumn) { it.freeWithdrawal }
        flag(earlyWithdrawalColumn) { it.earlyWithdrawal }
    }

    private fun flag(column: TableColumn<SubaccountObservable, SubaccountContent>, value: (DepositInfo) -> Boolean) {
        val text = { content: SubaccountContent -> if (content.deposit?.let(value) == true) "да" else "" }
        setup(column, text, text)
    }

    private fun <K : Comparable<K>> setup(
        column: TableColumn<SubaccountObservable, SubaccountContent>,
        sortKey: (SubaccountContent) -> K?,
        text: (SubaccountContent) -> String,
    ) {
        column.setCellValueFactory { ReadOnlyObjectWrapper(it.value.content) }
        column.setCellFactory {
            object : TableCell<SubaccountObservable, SubaccountContent>() {
                override fun updateItem(item: SubaccountContent?, empty: Boolean) {
                    super.updateItem(item, empty)
                    this.text = if (empty || item == null) "" else text(item)
                }
            }
        }
        column.comparator = Comparator { a, b -> compareValues(sortKey(a), sortKey(b)) }
    }

    private fun setupRows() {
        depositsTableView.setRowFactory {
            object : TableRow<SubaccountObservable>() {
                override fun updateItem(item: SubaccountObservable?, empty: Boolean) {
                    super.updateItem(item, empty)
                    val endDate = if (empty) null else item?.content?.deposit?.endDate
                    pseudoClassStateChanged(EXPIRED, endDate != null && endDate < today)
                }
            }
        }
    }

    private fun onAccountsChanged() {
        applyFilter()
        depositsTableView.refresh()
    }

    private fun applyFilter() {
        val name = nameFilterWidget.conditionProperty.value.text
        val owner = ownerFilterWidget.conditionProperty.value.text
        val accounts = accountsFilterWidget.conditionProperty.value.accounts
        val currency = currencyFilterWidget.conditionProperty.value.currency
        val replenishment = replenishmentFilterWidget.conditionProperty.value.value
        val freeWithdrawal = freeWithdrawalFilterWidget.conditionProperty.value.value
        val showPlain = showPlainFilterWidget.conditionProperty.value.value
        val showHidden = showHiddenFilterWidget.conditionProperty.value.value
        filtered.setPredicate { row ->
            val content = row.content
            (showHidden || !content.isHidden) && (showPlain || content.deposit != null) &&
                content.name.contains(name, ignoreCase = true) &&
                (owner.isEmpty() || accountOf(content.accountId)?.owner.orEmpty().contains(owner, ignoreCase = true)) &&
                (accounts.isEmpty() || content.accountId in accounts) &&
                (currency == null || accountOf(content.accountId)?.currency == currency) &&
                (replenishment == null || content.deposit?.replenishment == replenishment) &&
                (freeWithdrawal == null || content.deposit?.freeWithdrawal == freeWithdrawal) &&
                matchesTagGroups(content.accountId)
        }
        updateTotals()
    }

    private fun matchesTagGroups(accountId: AccountId): Boolean {
        val account = accountOf(accountId) ?: return true
        return tagGroupFilterWidgets.all { it.matches(account) }
    }

    // plain subaccounts are not counted
    private fun updateTotals() {
        val totals = linkedMapOf<CurrencyContent, RawMoney>()
        for (row in filtered) {
            if (row.content.deposit == null) continue
            val currency = currencyOf(row.content) ?: continue
            totals.merge(currency, restOf(row.content)) { a, b -> a + b }
        }
        totalsLabel.text = if (totals.isEmpty()) ""
        else "Итого: " + totals.entries.joinToString(", ") { (currency, sum) ->
            "${money(sum, currency)} ${currency.label()}"
        }
    }

    companion object {
        const val NAME = "deposits"
        private val EXPIRED: PseudoClass = PseudoClass.getPseudoClass("expired")
    }
}
