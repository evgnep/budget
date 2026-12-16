package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.beans.property.SimpleStringProperty
import javafx.fxml.FXML
import javafx.scene.control.Label
import javafx.scene.control.TableColumn
import javafx.scene.control.TableRow
import javafx.scene.control.TableView
import javafx.scene.input.MouseButton
import javafx.scene.layout.VBox
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.plus
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.ui.WindowManager
import su.nepom.budget.desktop.ui.coverage.formatDate
import su.nepom.budget.desktop.ui.coverage.label
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.desktop.util.fx.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.event.DepositsWidget
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.event.Widget
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.daysLeft
import su.nepom.budget.utils.format
import su.nepom.budget.utils.withAutoRests

/** Dashboard card with deposits which end soon or have ended already. See docs/deposits.md. */
class DepositsWidgetController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val windowManager: WindowManager,
) : Controller, Disposable, WidgetController {
    override var isEditMode: Boolean = false

    class Row(
        val uuid: Uuid,
        val account: String,
        val name: String,
        val rest: String,
        val endDate: String,
        val daysLeft: String,
        val autoRenewal: String,
    )

    @FXML private lateinit var root: VBox
    @FXML private lateinit var nameLabel: Label
    @FXML private lateinit var emptyLabel: Label
    @FXML private lateinit var depositsTable: TableView<Row>
    @FXML private lateinit var accountColumn: TableColumn<Row, String>
    @FXML private lateinit var depositColumn: TableColumn<Row, String>
    @FXML private lateinit var restColumn: TableColumn<Row, String>
    @FXML private lateinit var endDateColumn: TableColumn<Row, String>
    @FXML private lateinit var daysLeftColumn: TableColumn<Row, String>
    @FXML private lateinit var autoRenewalColumn: TableColumn<Row, String>

    private val weakListeners = WeakListeners()
    private var widget: DepositsWidget? = null

    override fun setWidget(widget: Widget) {
        this.widget = widget as DepositsWidget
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
        listOf(
            accountColumn to Row::account,
            depositColumn to Row::name,
            restColumn to Row::rest,
            endDateColumn to Row::endDate,
            daysLeftColumn to Row::daysLeft,
            autoRenewalColumn to Row::autoRenewal,
        ).forEach { (column, value) ->
            column.isSortable = false
            column.setCellValueFactory { SimpleStringProperty(value(it.value)) }
        }
        depositsTable.setRowFactory {
            TableRow<Row>().apply {
                setOnMouseClicked {
                    val row = item ?: return@setOnMouseClicked
                    if (!isEditMode && it.button == MouseButton.PRIMARY) windowManager.openDeposits(row.uuid)
                }
            }
        }
    }

    private fun updateWidget(widget: DepositsWidget) {
        nameLabel.text = widget.name ?: "Вклады"
        val session = dbService.session ?: return render(emptyList())
        val today = java.time.LocalDate.now().toKotlinLocalDate()
        val lastDate = today.plus(widget.days, DateTimeUnit.DAY)
        val subaccounts = runAndShowError {
            val all = session.simpleObjectDao<SubaccountContent>(ObjectKind.SUBACCOUNT).getAll(withHidden = false)
            withAutoRests(all) { session.transactionDao.accountRest(it, null) }
        }.getOrDefault(emptyList())

        val rows = subaccounts
            .mapNotNull { subaccount -> subaccount.deposit?.let { subaccount to it } }
            .filter { (_, deposit) -> deposit.endDate <= lastDate }
            .sortedWith(compareBy({ it.second.endDate }, { it.first.name.lowercase() }))
            .mapNotNull { (subaccount, deposit) ->
                val account = accountService.accounts[subaccount.accountId.uuid]?.content ?: return@mapNotNull null
                if (widget.owner != null && account.owner != null && account.owner != widget.owner) {
                    return@mapNotNull null
                }
                val currency = currencyService.currencies[account.currency.uuid]?.content
                val days = deposit.daysLeft(today)
                Row(
                    subaccount.id,
                    account.name,
                    subaccount.name,
                    "${subaccount.rest.format(currency?.digitsAfterPoint ?: 2)} ${currency.label()}",
                    deposit.endDate.formatDate(),
                    if (days < 0) "проверьте" else "$days дн.",
                    if (deposit.autoRenewal) "автопрод." else "",
                )
            }
        render(rows)
    }

    private fun render(rows: List<Row>) {
        depositsTable.items.setAll(rows)
        emptyLabel.isVisible = rows.isEmpty()
        emptyLabel.isManaged = rows.isEmpty()
        depositsTable.isVisible = rows.isNotEmpty()
        depositsTable.isManaged = rows.isNotEmpty()
    }
}
