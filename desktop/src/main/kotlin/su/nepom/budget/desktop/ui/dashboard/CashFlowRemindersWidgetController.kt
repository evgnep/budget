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
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.service.CashFlowService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.SubaccountService
import su.nepom.budget.desktop.ui.WindowManager
import su.nepom.budget.desktop.ui.coverage.formatDate
import su.nepom.budget.desktop.ui.coverage.label
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.desktop.util.fx.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.event.CashFlowRemindersWidget
import su.nepom.budget.event.Widget
import su.nepom.budget.utils.CashFlowInput
import su.nepom.budget.utils.calculateCashFlow
import su.nepom.budget.utils.format
import su.nepom.budget.utils.reminders
import java.time.LocalDate

/** Dashboard card with rows of a cash flow plan which have the flag "remind". See docs/cash-flow.md. */
class CashFlowRemindersWidgetController @Inject constructor(
    private val dbService: DbService,
    private val currencyService: CurrencyService,
    private val subaccountService: SubaccountService,
    private val cashFlowService: CashFlowService,
    private val windowManager: WindowManager,
) : Controller, Disposable, WidgetController {
    override var isEditMode: Boolean = false

    class Row(
        val date: String,
        val description: String,
        val account: String,
        val amount: String,
        val daysLeft: String,
    )

    @FXML private lateinit var root: VBox
    @FXML private lateinit var nameLabel: Label
    @FXML private lateinit var emptyLabel: Label
    @FXML private lateinit var remindersTable: TableView<Row>
    @FXML private lateinit var dateColumn: TableColumn<Row, String>
    @FXML private lateinit var descriptionColumn: TableColumn<Row, String>
    @FXML private lateinit var accountColumn: TableColumn<Row, String>
    @FXML private lateinit var amountColumn: TableColumn<Row, String>
    @FXML private lateinit var daysLeftColumn: TableColumn<Row, String>

    private val weakListeners = WeakListeners()
    private var widget: CashFlowRemindersWidget? = null

    override fun setWidget(widget: Widget) {
        this.widget = widget as CashFlowRemindersWidget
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
            dateColumn to Row::date,
            descriptionColumn to Row::description,
            accountColumn to Row::account,
            amountColumn to Row::amount,
            daysLeftColumn to Row::daysLeft,
        ).forEach { (column, value) ->
            column.isSortable = false
            column.setCellValueFactory { SimpleStringProperty(value(it.value)) }
        }
        remindersTable.setRowFactory {
            TableRow<Row>().apply {
                setOnMouseClicked {
                    if (item != null && !isEditMode && it.button == MouseButton.PRIMARY) windowManager.openCashFlow()
                }
            }
        }
    }

    private fun updateWidget(widget: CashFlowRemindersWidget) {
        val plan = cashFlowService.plans.firstOrNull { it.content.uuid == widget.planId }?.content
        nameLabel.text = widget.name ?: plan?.name?.let { "Напоминания: $it" } ?: "Напоминания потока"
        val session = dbService.session
        if (session == null || plan == null || plan.isHidden) {
            return render(emptyList(), "План потока не найден")
        }
        val today = LocalDate.now()
        val result = runAndShowError {
            calculateCashFlow(
                CashFlowInput(
                    today = today.toKotlinLocalDate(),
                    plan = plan,
                    accounts = cashFlowService.accountsWithRests(session, today),
                    subaccounts = subaccountService.subaccounts.map { it.content },
                    rows = cashFlowService.rows.map { it.content },
                    converter = cashFlowService.converter(session, today),
                    horizon = today.toKotlinLocalDate().plus(widget.days, DateTimeUnit.DAY),
                )
            )
        }.getOrNull() ?: return render(emptyList(), "Не удалось рассчитать поток")

        val rows = result.reminders(widget.days).map { line ->
            val currency = currencyService.currencies[line.currency.uuid]?.content
            val days = result.today.daysUntil(line.ownDate)
            Row(
                line.ownDate.formatDate(),
                line.description,
                line.account?.name ?: "",
                "${line.amount.format(currency?.digitsAfterPoint ?: 2)} ${currency.label()}",
                when {
                    days < 0 -> "просрочена"
                    days == 0 -> "сегодня"
                    else -> "$days дн."
                },
            )
        }
        render(rows, "Нет напоминаний на ближайшие ${widget.days} дн.")
    }

    private fun render(rows: List<Row>, emptyText: String) {
        remindersTable.items.setAll(rows)
        emptyLabel.text = emptyText
        emptyLabel.isVisible = rows.isEmpty()
        emptyLabel.isManaged = rows.isEmpty()
        remindersTable.isVisible = rows.isNotEmpty()
        remindersTable.isManaged = rows.isNotEmpty()
    }
}
