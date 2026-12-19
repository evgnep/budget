package su.nepom.budget.desktop.ui

import jakarta.inject.Inject
import jakarta.inject.Singleton
import javafx.scene.Parent
import javafx.scene.Scene
import javafx.scene.control.Menu
import javafx.scene.control.MenuBar
import javafx.scene.control.MenuItem
import javafx.scene.layout.BorderPane
import javafx.stage.Stage
import javafx.stage.WindowEvent
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.ui.deposit.DepositsController
import su.nepom.budget.desktop.ui.history.HistoryController
import su.nepom.budget.desktop.ui.subaccount.SubaccountsController
import su.nepom.budget.desktop.ui.transaction.AccountPicker
import su.nepom.budget.desktop.ui.transaction.TransactionController
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.FxmlService
import su.nepom.budget.desktop.util.fx.setIcon
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid

/**
 * Opens standalone windows. Every call creates a new instance, so the same screen can be
 * open several times at once. Windows have no owner - each one is independent in z-order.
 */
@Singleton
class WindowManager @Inject constructor(
    private val fxmlService: FxmlService,
    private val localSettingsService: LocalSettingsService,
    private val accountPicker: AccountPicker,
) {
    private class OpenWindow(val stage: Stage, val titleBase: String)

    private val openWindows = mutableListOf<OpenWindow>()

    private var changesStage: Stage? = null

    // the window with changes from AI is the only one which can't be opened twice
    fun openChanges() {
        changesStage?.let {
            it.isIconified = false
            it.toFront()
            return
        }
        val stage = open("Изменения от AI", "changes") { stage, collect ->
            stage.setIcon("app")
            fxmlService.load<Parent>("ai/changes.fxml", stage, null, collect)
        }
        stage.addEventHandler(WindowEvent.WINDOW_HIDDEN) { changesStage = null }
        changesStage = stage
    }

    fun openTransactions(initialFilter: TransactionController.InitialFilter? = null) {
        val filter = initialFilter ?: run {
            val picked = accountPicker.pick(null) ?: return
            TransactionController.InitialFilter(picked, null, null)
        }
        open("Операции", TransactionController.NAME) { stage, collect ->
            stage.setIcon("operations")
            fxmlService.load<Parent>("transaction/transactions.fxml", stage, null) { controller ->
                collect(controller)
                if (controller is TransactionController) {
                    controller.setInitialFilter(filter)
                }
            }
        }
    }

    fun openBalances() {
        open("Остатки и обороты", "balances") { stage, collect ->
            stage.setIcon("accounts")
            val content = fxmlService.load<Parent>("balance/balances.fxml", stage, null, collect)
            BorderPane().apply {
                top = MenuBar(
                    Menu(
                        "Окно", null,
                        MenuItem("Новое окно").apply { setOnAction { openBalances() } },
                        MenuItem("Закрыть").apply { setOnAction { stage.close() } },
                    )
                )
                center = content
            }
        }
    }

    fun openMoney() {
        open("Деньги", "money") { stage, collect ->
            stage.setIcon("accounts")
            val content = fxmlService.load<Parent>("money/money.fxml", stage, null, collect)
            BorderPane().apply {
                top = MenuBar(
                    Menu(
                        "Окно", null,
                        MenuItem("Новое окно").apply { setOnAction { openMoney() } },
                        MenuItem("Закрыть").apply { setOnAction { stage.close() } },
                    )
                )
                center = content
            }
        }
    }

    fun openSlices() {
        open("Разрезы", "slices") { stage, collect ->
            stage.setIcon("accounts")
            fxmlService.load<Parent>("slices/slices.fxml", stage, null, collect)
        }
    }

    fun openCoverage() {
        open("Обеспеченность", "coverage") { stage, collect ->
            stage.setIcon("accounts")
            fxmlService.load<Parent>("coverage/coverage.fxml", stage, null, collect)
        }
    }

    fun openCashFlow() {
        open("Денежный поток", "cashFlow") { stage, collect ->
            stage.setIcon("accounts")
            fxmlService.load<Parent>("cashflow/cashflow.fxml", stage, null, collect)
        }
    }

    fun openDeposits(selected: Uuid? = null) {
        open("Вклады", "deposits") { stage, collect ->
            stage.setIcon("accounts")
            fxmlService.load<Parent>("deposit/deposits.fxml", stage, null) { controller ->
                collect(controller)
                if (controller is DepositsController) controller.configure(selected)
            }
        }
    }

    fun openInterestDistribution() {
        open("Распределение процентов", "interestDistribution") { stage, collect ->
            stage.setIcon("accounts")
            fxmlService.load<Parent>("interest/distribution.fxml", stage, null, collect)
        }
    }

    fun openDistribution() {
        open("Распределение бюджета", "distribution") { stage, collect ->
            stage.setIcon("accounts")
            fxmlService.load<Parent>("distribution/distribution.fxml", stage, null, collect)
        }
    }

    fun openEvents() {
        open("События", "events") { stage, collect ->
            stage.setIcon("history")
            val content = fxmlService.load<Parent>("event/events.fxml", stage, null, collect)
            BorderPane().apply {
                top = MenuBar(
                    Menu(
                        "Окно", null,
                        MenuItem("Новое окно").apply { setOnAction { openEvents() } },
                        MenuItem("Закрыть").apply { setOnAction { stage.close() } },
                    )
                )
                center = content
            }
        }
    }

    fun openSubaccounts(accountId: AccountId, accountName: String) {
        open("Субсчета: $accountName", SubaccountsController.NAME) { stage, collect ->
            stage.setIcon("accounts")
            fxmlService.load("subaccount/subaccounts.fxml", stage, null) { controller ->
                collect(controller)
                if (controller is SubaccountsController) controller.configure(accountId)
            }
        }
    }

    fun openHistory(uuid: Uuid, kind: ObjectKind, title: String) {
        open(title, null) { stage, collect ->
            stage.setIcon("history")
            fxmlService.load("history/history.fxml", stage, null) { controller ->
                collect(controller)
                if (controller is HistoryController) controller.configure(uuid, kind)
            }
        }
    }

    private fun open(
        titleBase: String,
        stateKey: String?,
        buildRoot: (Stage, (Controller) -> Unit) -> Parent,
    ): Stage {
        val disposables = mutableListOf<Disposable>()
        val stage = Stage()
        stage.title = nextTitle(titleBase)
        stage.scene = Scene(buildRoot(stage) { if (it is Disposable) disposables += it })
        if (stateKey != null) localSettingsService.bindWindowBounds(stage, stateKey)
        val window = OpenWindow(stage, titleBase)
        openWindows += window
        stage.setOnHidden {
            openWindows -= window
            disposables.forEach(Disposable::dispose)
        }
        stage.show()
        return stage
    }

    private fun nextTitle(titleBase: String): String {
        val same = openWindows.count { it.titleBase == titleBase }
        return if (same == 0) titleBase else "$titleBase (${same + 1})"
    }
}
