package su.nepom.budget.desktop.ui.main

import jakarta.inject.Inject
import javafx.animation.PauseTransition
import javafx.application.Platform
import javafx.collections.ListChangeListener
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.Cursor
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.input.MouseButton
import javafx.scene.layout.FlowPane
import javafx.stage.Stage
import javafx.util.Duration
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.db.Db
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.ui.dashboard.AccountRestWidgetController
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.ui.WindowManager
import su.nepom.budget.desktop.ui.transaction.TransactionController
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.FxmlService
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.ReservedAmount
import su.nepom.budget.utils.calculateDailyBalance
import su.nepom.budget.utils.dailyAllowanceOn
import java.net.URL
import java.time.LocalDate
import java.util.ResourceBundle

@Suppress("unused")
class MainAccountsController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val windowManager: WindowManager,
    private val fxmlService: FxmlService,
) : Controller, Initializable, StageAwareController, Disposable {

    private val weakListeners = WeakListeners()
    private lateinit var stage: Stage
    private val cards = mutableListOf<AccountRestWidgetController>()
    private val refreshPause = PauseTransition(Duration.millis(200.0)).apply { setOnFinished { reload() } }
    private val midnightRefreshTimer = PauseTransition().apply {
        setOnFinished {
            reload()
            scheduleMidnightRefresh()
        }
    }

    @FXML private lateinit var cardsPane: FlowPane
    @FXML private lateinit var emptyLabel: Label

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        emptyLabel.isManaged = false
        emptyLabel.isVisible = false

        weakListeners.addListenerAndCallNow(dbService.sessionProperty) { _, _, session ->
            if (session != null) {
                weakListeners.subscribe(session.db, Db.SubscribeKind.TRANSACTION, Db.SubscribeKind.ACCOUNT) {
                    Platform.runLater { refreshPause.playFromStart() }
                }
            }
            reload()
        }
        accountService.accounts.addListener(ListChangeListener { refreshPause.playFromStart() })
        scheduleMidnightRefresh()
    }

    // buildCard() needs the stage (via FxmlService.load), which is only known once this fires -
    // FXMLLoader always calls Initializable.initialize() before StageAwareController.initialize(),
    // so the first reload() has to happen here rather than from the session listener above.
    override fun initialize(stage: Stage) {
        this.stage = stage
        reload()
    }

    override fun dispose() {
        weakListeners.dispose()
        clearCards()
    }

    private fun scheduleMidnightRefresh() {
        val now = java.time.LocalDateTime.now()
        val nextRun = now.toLocalDate().plusDays(1).atTime(0, 1)
        val delay = java.time.Duration.between(now, nextRun)
        midnightRefreshTimer.duration = Duration.millis(delay.toMillis().toDouble())
        midnightRefreshTimer.playFromStart()
    }

    private fun clearCards() {
        cards.forEach { it.dispose() }
        cards.clear()
        cardsPane.children.clear()
    }

    private fun reload() {
        // buildCard() needs the stage, only known once StageAwareController.initialize() has run
        // (FXMLLoader always calls it after Initializable.initialize(), which triggers this via
        // the session listener) - skip that premature first call, initialize(stage) retriggers it.
        if (!::stage.isInitialized) return
        val session = dbService.session
        clearCards()

        val accounts = if (session == null) emptyList()
        else accountService.accounts
            .filter { it.content.showOnMain && !it.content.hidden }
            .sortedBy { it.content.name.lowercase() }

        showEmpty(accounts.isEmpty())
        if (session == null || accounts.isEmpty()) return

        val today = LocalDate.now().toKotlinLocalDate()
        val budgetIds = accounts.filter { it.content.kind == AccountKind.BUDGET }
            .mapTo(mutableSetOf()) { it.content.id }
        val reservedSums = if (budgetIds.isEmpty()) emptyMap()
        else runAndShowError {
            session.transactionDao.sumReservedByAccount(budgetIds, today)
        }.getOrDefault(emptyMap())

        accounts.forEach { account ->
            val id = account.content.id
            val rest = account.restProperty.get()
            val daily = if (account.content.kind == AccountKind.BUDGET)
                dailyBalanceOf(account, rest, reservedSums[id], today) else null
            val norm = if (account.content.kind == AccountKind.BUDGET)
                dailyAllowanceOn(today, account.content.budget) else null
            cardsPane.children.add(buildCard(account, daily, norm))
        }
    }

    private fun buildCard(account: AccountObservable, daily: RawMoney?, norm: RawMoney?): Node {
        lateinit var cardController: AccountRestWidgetController
        val card: Node = fxmlService.load("dashboard/accountRestWidget.fxml", stage, null) { controller ->
            cardController = controller as AccountRestWidgetController
            cardController.setAccount(account, daily, norm)
        }
        cards.add(cardController)
        card.cursor = Cursor.HAND
        card.setOnMouseClicked { event ->
            if (event.button == MouseButton.PRIMARY && event.clickCount == 1) openTransactionsFor(account.content.id)
        }
        return card
    }

    private fun dailyBalanceOf(
        account: AccountObservable,
        rest: RawMoney,
        reserved: RawMoney?,
        today: kotlinx.datetime.LocalDate,
    ): RawMoney? {
        val reservedItems = if (reserved != null && reserved.value != 0L)
            listOf(ReservedAmount(reserved, today.plus(1, DateTimeUnit.DAY))) else emptyList()
        return calculateDailyBalance(rest, today, account.content.budget, reservedItems)
    }

    private fun openTransactionsFor(id: AccountId) {
        windowManager.openTransactions(TransactionController.InitialFilter(setOf(id), null, null))
    }

    private fun showEmpty(empty: Boolean) {
        emptyLabel.isManaged = empty
        emptyLabel.isVisible = empty
    }

}
