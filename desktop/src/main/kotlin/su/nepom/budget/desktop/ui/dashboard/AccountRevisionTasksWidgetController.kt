package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.property.SimpleStringProperty
import javafx.fxml.FXML
import javafx.scene.control.Button
import javafx.scene.control.Hyperlink
import javafx.scene.control.Label
import javafx.scene.control.TableCell
import javafx.scene.control.TableColumn
import javafx.scene.control.TableView
import javafx.scene.input.MouseEvent
import javafx.scene.layout.VBox
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.db.dao.SimpleObjectDao
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.ui.WindowManager
import su.nepom.budget.desktop.ui.transaction.TransactionController
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.desktop.util.fx.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow
import su.nepom.budget.desktop.util.fx.confirmAndMarkRevisionChecked
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.event.AccountRevisionTasksWidget
import su.nepom.budget.event.Widget
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.utils.format
import su.nepom.budget.utils.needsCheck
import su.nepom.budget.utils.toLocalDate

/**
 * Dashboard card listing MONEY accounts (with an active revision schedule) that need a balance
 * check, optionally filtered by [AccountRevisionTasksWidget.owner]. See docs/account-check.md.
 */
class AccountRevisionTasksWidgetController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val windowManager: WindowManager,
) : Controller, Disposable, WidgetController {
    override var isEditMode: Boolean = false

    @FXML private lateinit var root: VBox
    @FXML private lateinit var nameLabel: Label
    @FXML private lateinit var emptyLabel: Label
    @FXML private lateinit var tasksTable: TableView<AccountObservable>
    @FXML private lateinit var accountColumn: TableColumn<AccountObservable, AccountObservable>
    @FXML private lateinit var restColumn: TableColumn<AccountObservable, String>
    @FXML private lateinit var currencyColumn: TableColumn<AccountObservable, String>
    @FXML private lateinit var actionColumn: TableColumn<AccountObservable, AccountObservable>

    private val weakListeners = WeakListeners()
    private var widget: AccountRevisionTasksWidget? = null
    private var dao: SimpleObjectDao<AccountRevisionStateContent>? = null

    override fun setWidget(widget: Widget) {
        this.widget = widget as AccountRevisionTasksWidget
    }

    @FXML
    private fun initialize() {
        val widget = this.widget ?: return
        setupTable()
        weakListeners.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow(dbService) { updateWidget(widget) }
    }

    override fun dispose() {
        weakListeners.dispose()
    }

    private fun setupTable() {
        accountColumn.isSortable = false
        restColumn.isSortable = false
        currencyColumn.isSortable = false
        actionColumn.isSortable = false

        accountColumn.setCellValueFactory { SimpleObjectProperty(it.value) }
        accountColumn.setCellFactory { AccountLinkCell(::openTransactionsFor) }

        restColumn.setCellValueFactory { SimpleStringProperty(formatRest(it.value)) }
        currencyColumn.setCellValueFactory { SimpleStringProperty(currencyText(it.value)) }

        actionColumn.setCellValueFactory { SimpleObjectProperty(it.value) }
        actionColumn.setCellFactory { CheckButtonCell(isEditModeProvider = { isEditMode }, onCheck = ::onCheck) }
    }

    private fun formatRest(account: AccountObservable): String {
        val currency = account.currency.get()?.content
        return account.restProperty.get().format(currency?.digitsAfterPoint ?: 2)
    }

    private fun currencyText(account: AccountObservable): String {
        val currency = account.currency.get()?.content ?: return ""
        return currency.symbol.takeIf { it.isNotEmpty() } ?: currency.name
    }

    private fun openTransactionsFor(account: AccountObservable) {
        windowManager.openTransactions(TransactionController.InitialFilter(setOf(account.content.id), null, null))
    }

    private fun onCheck(account: AccountObservable) {
        val dao = dao ?: return
        confirmAndMarkRevisionChecked(dao, account.content.id, account.content.name)
    }

    private fun updateWidget(widget: AccountRevisionTasksWidget) {
        nameLabel.text = widget.name ?: "Задачи по проверке счетов"
        val session = dbService.session
        if (session == null) {
            dao = null
            renderTasks(emptyList())
            return
        }

        val today = java.time.LocalDate.now().toKotlinLocalDate()
        val dao = session.simpleObjectDao<AccountRevisionStateContent>(ObjectKind.ACCOUNT_REVISION_STATE)
        this.dao = dao
        val states = runAndShowError { dao.getAll(withHidden = false) }.getOrDefault(emptyList())
            .associateBy { it.accountId }

        val candidates = accountService.accounts
            .filter { account ->
                account.content.kind == AccountKind.MONEY &&
                    account.content.revisionSchedule.isActive &&
                    (widget.owner == null || account.content.owner == widget.owner || account.content.owner == null)
            }
            .filter { account ->
                val lastCheckedDate = states[account.content.id]?.checkedAt?.toLocalDate()
                needsCheck(account.content.revisionSchedule, today, lastCheckedDate)
            }
            .sortedBy { it.content.name.lowercase() }

        renderTasks(candidates)
    }

    private fun renderTasks(tasks: List<AccountObservable>) {
        tasksTable.items.setAll(tasks)
        emptyLabel.isVisible = tasks.isEmpty()
        emptyLabel.isManaged = tasks.isEmpty()
        tasksTable.isVisible = tasks.isNotEmpty()
        tasksTable.isManaged = tasks.isNotEmpty()
    }

    // account name rendered as a link that opens the transactions window filtered by this account
    private class AccountLinkCell(
        private val onOpen: (AccountObservable) -> Unit,
    ) : TableCell<AccountObservable, AccountObservable>() {
        private val link = Hyperlink().apply { isFocusTraversable = false }

        init {
            link.setOnAction { item?.let(onOpen) }
        }

        override fun updateItem(item: AccountObservable?, empty: Boolean) {
            super.updateItem(item, empty)
            if (empty || item == null) {
                graphic = null
            } else {
                link.text = item.content.name
                graphic = link
            }
        }
    }

    // "Отметить" button, hidden while the dashboard is in edit mode
    private class CheckButtonCell(
        private val isEditModeProvider: () -> Boolean,
        private val onCheck: (AccountObservable) -> Unit,
    ) : TableCell<AccountObservable, AccountObservable>() {
        private val button = Button("Отметить").apply {
            addEventFilter(MouseEvent.MOUSE_CLICKED) { it.consume() }
        }

        init {
            button.setOnAction { item?.let(onCheck) }
        }

        override fun updateItem(item: AccountObservable?, empty: Boolean) {
            super.updateItem(item, empty)
            graphic = if (empty || item == null || isEditModeProvider()) null else button
        }
    }
}
