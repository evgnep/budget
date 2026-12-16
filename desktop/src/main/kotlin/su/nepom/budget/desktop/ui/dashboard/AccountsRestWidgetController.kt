package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.application.Platform
import javafx.css.PseudoClass
import javafx.fxml.FXML
import javafx.geometry.Pos
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.ContextMenu
import javafx.scene.control.Label
import javafx.scene.control.MenuItem
import javafx.scene.control.ProgressBar
import javafx.scene.input.MouseButton
import javafx.scene.input.MouseEvent
import javafx.scene.layout.HBox
import javafx.scene.layout.VBox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.db.Session
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrenciesExchangeRatesAppService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.ui.WindowManager
import su.nepom.budget.desktop.ui.transaction.TransactionController
import su.nepom.budget.desktop.util.formatDate
import su.nepom.budget.desktop.util.formatDateTime
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.desktop.util.fx.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow
import su.nepom.budget.desktop.util.fx.confirmAndMarkRevisionChecked
import su.nepom.budget.desktop.util.fx.confirmAndUndoRevisionChecked
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.desktop.util.toLocalDate
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.event.AccountsRestWidget
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.Widget
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.ReservedAmount
import su.nepom.budget.utils.calculateDailyBalance
import su.nepom.budget.utils.dailyAllowanceOn
import su.nepom.budget.utils.format
import su.nepom.budget.utils.lastScheduledOnOrBefore
import su.nepom.budget.utils.needsCheck
import su.nepom.budget.utils.nextScheduledAfter
import su.nepom.budget.utils.toBigDecimal
import su.nepom.budget.utils.toLocalDate as scheduleLocalDate
import kotlin.math.roundToLong

/**
 * Renders either one account's current balance card (legacy mode, [setAccount] - shown inside
 * AccountRestsController's FlowPane, see accountRests.fxml, and the dashboard-home FlowPane built in
 * BudgetApplication.buildDashboardContent), or a dashboard "AccountsRestWidget" ([setWidget]) - a group of accounts,
 * aggregated by (kind, currency), with an optional "Итого" row converted to [AccountsRestWidget.totalCurrency]
 * using the latest available exchange rate. When the widget has exactly one account, it is rendered
 * exactly like the single-account card (including credit limit / daily allowance).
 *
 * [setAccount]/[setWidget] are called by the host right after the card is created, from the
 * FXMLLoader's controller factory - before @FXML fields are injected - so the actual binding
 * happens in [initialize] instead, same as AccountPickerController.configure()/initialize().
 */
class AccountsRestWidgetController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val currenciesExchangeRatesAppService: CurrenciesExchangeRatesAppService,
    private val windowManager: WindowManager,
) : Controller, Disposable, WidgetController {
    override var isEditMode: Boolean = false

    @FXML private lateinit var root: VBox
    @FXML private lateinit var nameLabel: Label
    @FXML private lateinit var kindLabel: Label
    @FXML private lateinit var singleRestBox: HBox
    @FXML private lateinit var restLabel: Label
    @FXML private lateinit var currencyLabel: Label
    @FXML private lateinit var creditLimitRestBox: VBox
    @FXML private lateinit var creditLimitRestLabel: Label
    @FXML private lateinit var creditLimitRestCurrencyLabel: Label
    @FXML private lateinit var dailyBox: VBox
    @FXML private lateinit var dailyLabel: Label
    @FXML private lateinit var dailyCurrencyLabel: Label
    @FXML private lateinit var dailyProgressBar: ProgressBar
    @FXML private lateinit var groupRowsBox: VBox
    @FXML private lateinit var revisionBox: VBox
    @FXML private lateinit var revisionDatesLabel: Label
    @FXML private lateinit var revisionCheckButton: Button
    @FXML private lateinit var revisionUndoButton: Button
    @FXML private lateinit var totalBox: VBox
    @FXML private lateinit var totalLabel: Label
    @FXML private lateinit var totalCurrencyLabel: Label

    private val weakListeners = WeakListeners()
    private val scope = CoroutineScope(Dispatchers.Default)

    private var widget: AccountsRestWidget? = null

    fun setAccount(account: AccountId) {
        setWidget(AccountsRestWidget(accountIds = listOf(account), name = null, totalCurrency = null))
    }

    override fun setWidget(widget: Widget) {
        this.widget = widget as AccountsRestWidget
    }

    @FXML
    private fun initialize() {
        val widget = this.widget ?: return
        val accounts = widget.accountIds.mapNotNull { accountService.accounts[it.uuid] }
        accounts.forEach { acc ->
            weakListeners.addListener(acc.name) { _, _, _ -> updateWidget(widget) }
            weakListeners.addListener(acc.currency) { _, _, _ -> updateWidget(widget) }
            weakListeners.addListener(acc.restProperty) { _, _, _ -> updateWidget(widget) }
            weakListeners.addListener(acc.creditLimit) { _, _, _ -> updateWidget(widget) }
        }
        weakListeners.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow(dbService) { updateWidget(widget) }
        setupClicks(widget.accountIds)
        revisionCheckButton.addEventFilter(MouseEvent.MOUSE_CLICKED) { it.consume() }
        revisionUndoButton.addEventFilter(MouseEvent.MOUSE_CLICKED) { it.consume() }
    }

    override fun dispose() {
        weakListeners.dispose()
        scope.cancel()
    }

    // outside the dashboard editor (isEditMode == false) a click opens the transactions window
    // filtered by this widget's/account's accounts, a right click opens a menu; inside the editor
    // clicks are left for drag-and-drop/the context menu (see DashboardDetailController)
    private fun setupClicks(accountIds: List<AccountId>) {
        if (isEditMode) return
        root.cursor = Cursor.HAND
        root.setOnMouseClicked { event ->
            if (event.button == MouseButton.PRIMARY && event.clickCount == 1) openTransactions(accountIds)
        }
        val menu = buildContextMenu(accountIds)
        root.setOnContextMenuRequested { event ->
            menu.show(root, event.screenX, event.screenY)
            event.consume()
        }
    }

    private fun buildContextMenu(accountIds: List<AccountId>): ContextMenu {
        val transactionsItem = MenuItem("Операции").apply { setOnAction { openTransactions(accountIds) } }
        // only MONEY accounts have subaccounts
        val account = accountIds.singleOrNull()?.let { accountService.accounts[it.uuid] }
            ?.takeIf { it.content.kind == AccountKind.MONEY }
        val subaccountsItem = MenuItem("Субсчета").apply {
            isDisable = account == null
            setOnAction { account?.let { windowManager.openSubaccounts(it.content.id, it.content.name) } }
        }
        return ContextMenu(transactionsItem, subaccountsItem)
    }

    private fun openTransactions(accountIds: List<AccountId>) {
        windowManager.openTransactions(TransactionController.InitialFilter(accountIds.toSet(), null, null))
    }

    // --- dashboard widget mode ---

    private fun updateWidget(widget: AccountsRestWidget) {
        val accounts = widget.accountIds.mapNotNull { accountService.accounts[it.uuid] }
        nameLabel.text = widget.name ?: accounts.firstOrNull()?.content?.name ?: ""

        if (accounts.size == 1) {
            val account = accounts[0]
            kindLabel.isVisible = true
            kindLabel.isManaged = true
            kindLabel.text = account.content.kind.label
            setGroupMode(false)
            val today = java.time.LocalDate.now().toKotlinLocalDate()
            val session = dbService.session
            val daily = if (account.content.isBudgeted && session != null)
                dailyBalanceOf(session, account, today) else null
            val norm = dailyAllowanceOn(today, account.content.budget)
            updateSingleAccount(account, daily, norm)
            updateRevision(account, today, session)
        } else {
            kindLabel.isVisible = false
            kindLabel.isManaged = false
            setGroupMode(true)
            renderGroups(accounts)
            revisionBox.isVisible = false
            revisionBox.isManaged = false
        }
        updateTotal(widget, accounts)
    }

    private fun dailyBalanceOf(session: Session, account: AccountObservable, today: LocalDate): RawMoney? {
        val id = account.content.id
        val reserved = runAndShowError { session.transactionDao.sumReservedByAccount(setOf(id), today) }
            .getOrDefault(emptyMap())[id]
        val rest = account.restProperty.get()
        val reservedItems = if (reserved != null && reserved.value != 0L)
            listOf(ReservedAmount(reserved, today.plus(1, DateTimeUnit.DAY))) else emptyList()
        return calculateDailyBalance(rest, today, account.content.budget, reservedItems)
    }

    private fun setGroupMode(grouped: Boolean) {
        singleRestBox.isVisible = !grouped
        singleRestBox.isManaged = !grouped
        groupRowsBox.isVisible = grouped
        groupRowsBox.isManaged = grouped
        if (grouped) {
            creditLimitRestBox.isVisible = false
            creditLimitRestBox.isManaged = false
            dailyBox.isVisible = false
            dailyBox.isManaged = false
        }
    }

    // one section per account kind (sorted, printed once), each with one value row per currency
    private fun renderGroups(accounts: List<AccountObservable>) {
        val sections = accounts.groupBy { it.content.kind }
            .entries
            .sortedBy { it.key.label }
            .map { (kind, kindAccounts) -> buildKindSection(kind, kindAccounts) }
        groupRowsBox.children.setAll(sections)
    }

    private fun buildKindSection(kind: AccountKind, accounts: List<AccountObservable>): Node {
        val accountsByCurrency = accounts.groupBy { it.content.currency }
        val valueRows = accountsByCurrency.entries
            .sortedBy { currencyService.currencies[it.key.uuid]?.content?.name ?: "" }
            .map { (currencyId, currencyAccounts) ->
                val sum = currencyAccounts.fold(RawMoney.ZERO) { acc, a -> RawMoney(acc.value + a.restProperty.get().value) }
                currencyId to sum
            }.filter { accountsByCurrency.size == 1 || it.second != RawMoney.ZERO }
            .map { (currencyId, sum) ->
                val currency = currencyService.currencies[currencyId.uuid]?.content
                val digits = currency?.digitsAfterPoint ?: 2
                val currencyText = currency?.symbol?.takeIf { it.isNotEmpty() } ?: currency?.name ?: ""
                buildValueRow(sum, digits, currencyText)
            }
        val kindLabel = Label(kind.label).apply { styleClass.add("account-rest-caption") }
        return VBox(2.0, kindLabel, *valueRows.toTypedArray())
    }

    private fun buildValueRow(sum: RawMoney, digits: Int, currencyText: String): Node {
        val value = Label(sum.format(digits)).apply {
            styleClass.add("account-rest-value")
            pseudoClassStateChanged(NEGATIVE, sum.value < 0)
        }
        val currency = Label(currencyText).apply { styleClass.add("account-rest-currency") }
        return HBox(6.0, value, currency).apply { alignment = Pos.BASELINE_LEFT }
    }

    private fun updateTotal(widget: AccountsRestWidget, accounts: List<AccountObservable>) {
        val totalCurrency = widget.totalCurrency?.let { currencyService.currencies[it.uuid]?.content }
        val sumsByCurrency = if (totalCurrency == null) emptyMap() else {
            accounts.groupBy { it.content.currency }
                .mapValues { (_, list) -> list.fold(RawMoney.ZERO) { acc, a -> RawMoney(acc.value + a.restProperty.get().value) } }
                .filter { it.value != RawMoney.ZERO }
        }
        if (sumsByCurrency.size <= 1 || totalCurrency == null) {
            totalBox.isVisible = false
            totalBox.isManaged = false
            return
        }
        scope.launch {
            val rates = currenciesExchangeRatesAppService.ratesFor(java.time.LocalDate.now())
            val total = sumsByCurrency.entries.sumOf { (currencyId, sum) ->
                val currency = currencyService.currencies[currencyId.uuid]?.content ?: return@sumOf 0.0
                convert(sum, currency, totalCurrency, rates)
            }
            Platform.runLater {
                val totalRaw = RawMoney((total * Math.pow(10.0, totalCurrency.digitsAfterPoint.toDouble())).roundToLong())
                totalLabel.text = totalRaw.format(totalCurrency.digitsAfterPoint)
                totalLabel.pseudoClassStateChanged(NEGATIVE, totalRaw.value < 0)
                totalCurrencyLabel.text = totalCurrency.symbol.takeIf { it.isNotEmpty() } ?: totalCurrency.name
                totalBox.isVisible = true
                totalBox.isManaged = true
            }
        }
    }

    private fun convert(raw: RawMoney, from: CurrencyContent, to: CurrencyContent, rates: CurrenciesExchangeRatesContent?): Double {
        if (raw.value == 0L) return 0.0
        if (from.id == to.id) return raw.toBigDecimal(from.digitsAfterPoint).toDouble()
        if (rates == null) return 0.0
        val rateFrom = rates.rates[from.officialCode.lowercase()] ?: return 0.0
        val rateTo = rates.rates[to.officialCode.lowercase()] ?: return 0.0
        if (rateFrom == 0.0) return 0.0
        val usd = raw.toBigDecimal(from.digitsAfterPoint).toDouble() / rateFrom
        return usd * rateTo
    }

    // --- shared single-account rendering (legacy card and 1-account widgets) ---

    private fun updateSingleAccount(account: AccountObservable, daily: RawMoney?, norm: RawMoney?) {
        val currency = account.currency.get()?.content
        val digits = currency?.digitsAfterPoint ?: 2
        val currencyText = currency?.symbol?.takeIf { it.isNotEmpty() } ?: currency?.name ?: ""
        val rest = account.restProperty.get()
        currencyLabel.text = currencyText
        restLabel.text = rest.format(digits)
        restLabel.pseudoClassStateChanged(NEGATIVE, rest.value < 0)

        val creditLimit = account.content.creditLimit
        val showCreditLimit = creditLimit.value != 0L
        creditLimitRestBox.isVisible = showCreditLimit
        creditLimitRestBox.isManaged = showCreditLimit
        if (showCreditLimit) {
            val creditLimitRest = RawMoney(creditLimit.value + rest.value)
            creditLimitRestLabel.text = creditLimitRest.format(digits)
            creditLimitRestLabel.pseudoClassStateChanged(NEGATIVE, creditLimitRest.value < 0)
            creditLimitRestCurrencyLabel.text = currencyText
        }

        updateDaily(daily, norm, digits, currencyText)
    }

    // revision (balance check) info, MONEY accounts with an active schedule only, see docs/account-check.md
    private fun updateRevision(account: AccountObservable, today: LocalDate, session: Session?) {
        val schedule = account.content.revisionSchedule
        val show = account.content.kind == AccountKind.MONEY && schedule.isActive && session != null
        revisionBox.isVisible = show
        revisionBox.isManaged = show
        if (!show) return

        val accountId = account.content.id
        val dao = session.simpleObjectDao<AccountRevisionStateContent>(ObjectKind.ACCOUNT_REVISION_STATE)
        val state = runAndShowError { dao.getAll(withHidden = false) }.getOrDefault(emptyList())
            .find { it.accountId == accountId }
        val checked = state?.checkedAt != null

        val previous = state?.checkedAt?.formatDateTime() ?: "-"
        val next =
            (if (checked) nextScheduledAfter(today, schedule) else lastScheduledOnOrBefore(today, schedule))?.formatDate()
                ?: "-"
        revisionDatesLabel.text = "Пред: $previous  След: $next"
        val overdue = needsCheck(schedule, today, state?.checkedAt?.scheduleLocalDate())
        revisionDatesLabel.pseudoClassStateChanged(NEGATIVE, overdue)

        revisionCheckButton.isVisible = !isEditMode
        revisionCheckButton.isManaged = !isEditMode
        revisionCheckButton.setOnAction {
            confirmAndMarkRevisionChecked(dao, accountId, account.content.name)
        }

        revisionUndoButton.isVisible = checked && !isEditMode
        revisionUndoButton.isManaged = checked && !isEditMode
        revisionUndoButton.setOnAction {
            confirmAndUndoRevisionChecked(dao, accountId, account.content.name)
        }
    }

    private fun updateDaily(daily: RawMoney?, norm: RawMoney?, digits: Int, currencyText: String) {
        dailyBox.isVisible = daily != null
        dailyBox.isManaged = daily != null
        if (daily == null) return

        dailyLabel.text = daily.format(digits)
        dailyLabel.pseudoClassStateChanged(NEGATIVE, daily.value < 0)
        dailyCurrencyLabel.text = currencyText

        val showProgress = norm != null && norm.value > 0
        dailyProgressBar.isVisible = showProgress
        dailyProgressBar.isManaged = showProgress
        val normValue = norm
        if (showProgress && normValue != null) {
            val ratio = daily.value.toDouble() / normValue.value.toDouble()
            dailyProgressBar.progress = ratio.coerceIn(0.0, 1.0)
            dailyProgressBar.style = "-fx-accent: ${progressColor(ratio)};"
        }
    }

    private fun progressColor(ratio: Double): String = when {
        ratio >= 1.0 -> "#2e7d32"
        ratio >= 0.0 -> "#ef6c00"
        else -> "#c62828"
    }

    private companion object {
        val NEGATIVE: PseudoClass = PseudoClass.getPseudoClass("negative")
    }
}
