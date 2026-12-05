package su.nepom.budget.desktop.ui.interest

import jakarta.inject.Inject
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleStringProperty
import javafx.collections.FXCollections
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.DatePicker
import javafx.scene.control.Label
import javafx.scene.control.TableColumn
import javafx.scene.control.TableView
import javafx.scene.control.TextField
import javafx.scene.control.cell.CheckBoxTableCell
import javafx.scene.control.cell.TextFieldTableCell
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.db.Session
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.desktop.util.fx.setupFlexibleDateFormat
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.InterestRole
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.SecondsClock
import su.nepom.budget.utils.balanceWeights
import su.nepom.budget.utils.defaultInterestPeriodStart
import su.nepom.budget.utils.distribute
import su.nepom.budget.utils.format
import su.nepom.budget.utils.lastInterestDistributionDate
import su.nepom.budget.utils.periodDays
import su.nepom.budget.utils.restAtEndOf
import su.nepom.budget.utils.toEndOfDayInstant
import su.nepom.budget.utils.toRawMoneyOrNull
import java.net.URL
import java.time.LocalDate
import java.util.*
import kotlin.jvm.optionals.getOrNull

private const val NAME = "interestDistribution"
private const val DEFAULT_DESCRIPTION = "Распределение процентов"
private const val ROW_HEIGHT = 26.0

/**
 * Distribution of interest from one source account. Nothing is saved until the button is pressed,
 * choice of the participants is used only here and is not written to accounts.
 */
@Suppress("unused")
class DistributionBlockController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val localSettingsService: LocalSettingsService,
) : Controller, Initializable {

    private class TargetRow(val id: AccountId, val name: String, included: Boolean) {
        val included = SimpleBooleanProperty(included)
        val average = SimpleStringProperty("")
        val percent = SimpleStringProperty("")
        val amount = SimpleStringProperty("")

        // amount set by hand, null - calculated by weight
        var fixed: RawMoney? = null
        var share = RawMoney.ZERO
    }

    // data from the db which the calculation is based on
    private data class Snapshot(val sourceRest: RawMoney, val weights: Map<AccountId, Long>)

    private data class Period(val from: kotlinx.datetime.LocalDate, val to: kotlinx.datetime.LocalDate)

    @FXML
    private lateinit var titleLabel: Label

    @FXML
    private lateinit var amountField: TextField

    @FXML
    private lateinit var fromDatePicker: DatePicker

    @FXML
    private lateinit var toDatePicker: DatePicker

    @FXML
    private lateinit var table: TableView<TargetRow>

    @FXML
    private lateinit var includedColumn: TableColumn<TargetRow, Boolean>

    @FXML
    private lateinit var nameColumn: TableColumn<TargetRow, String>

    @FXML
    private lateinit var averageColumn: TableColumn<TargetRow, String>

    @FXML
    private lateinit var percentColumn: TableColumn<TargetRow, String>

    @FXML
    private lateinit var amountColumn: TableColumn<TargetRow, String>

    @FXML
    private lateinit var totalLabel: Label

    @FXML
    private lateinit var messageLabel: Label

    @FXML
    private lateinit var descriptionField: TextField

    @FXML
    private lateinit var resetButton: Button

    @FXML
    private lateinit var createButton: Button

    private val rows = FXCollections.observableArrayList<TargetRow>()
    private lateinit var source: AccountContent
    private var digits = 2

    // including hidden accounts, they could get money earlier
    private var targetsByRole: Set<AccountId> = emptySet()
    private var snapshot: Snapshot? = null
    private var amountEdited = false

    // true while widgets are changed by the controller itself
    private var updating = false

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        table.items = rows
        table.fixedCellSize = ROW_HEIGHT
        includedColumn.setCellValueFactory { it.value.included }
        includedColumn.cellFactory = CheckBoxTableCell.forTableColumn(includedColumn)
        nameColumn.setCellValueFactory { SimpleStringProperty(it.value.name) }
        averageColumn.setCellValueFactory { it.value.average }
        percentColumn.setCellValueFactory { it.value.percent }
        amountColumn.setCellValueFactory { it.value.amount }
        amountColumn.cellFactory = TextFieldTableCell.forTableColumn()
        amountColumn.setOnEditCommit { e -> e.rowValue?.let { fixAmount(it, e.newValue.orEmpty()) } }
        localSettingsService.bindTableColumns(NAME, table)

        fromDatePicker.setupFlexibleDateFormat()
        toDatePicker.setupFlexibleDateFormat()
        fromDatePicker.valueProperty().addListener { _, _, _ -> if (!updating) reload() }
        toDatePicker.valueProperty().addListener { _, _, _ -> if (!updating) reload() }
        amountField.textProperty().addListener { _, _, _ ->
            if (!updating) {
                amountEdited = true
                recalculate()
            }
        }
        resetButton.setOnAction {
            amountEdited = false
            rows.forEach { it.fixed = null }
            showDefaultAmount()
            recalculate()
        }
        createButton.setOnAction { create() }
        descriptionField.text = DEFAULT_DESCRIPTION
    }

    fun configure(source: AccountContent) {
        this.source = source
        val currency = currencyService.currencies[source.currency.uuid]?.content
        digits = currency?.digitsAfterPoint ?: 2
        titleLabel.text = "${source.name} (${currency?.name ?: "-"})"

        rows.setAll(
            accountService.accounts
                .map { it.content }
                .filter {
                    it.kind == AccountKind.BUDGET && !it.hidden && it.uuid != source.uuid &&
                        it.currency.uuid == source.currency.uuid
                }
                .sortedWith(compareBy({ it.interestRole != InterestRole.TARGET }, { it.orderNo }, { it.name }))
                .map { TargetRow(it.id, it.name, it.interestRole == InterestRole.TARGET) }
        )
        targetsByRole = accountService.accounts
            .map { it.content }
            .filter { it.interestRole == InterestRole.TARGET && it.currency.uuid == source.currency.uuid }
            .mapTo(mutableSetOf()) { it.id }
        rows.forEach { row ->
            row.included.addListener { _, _, included ->
                if (!included) row.fixed = null
                recalculate()
            }
        }
        table.prefHeight = ROW_HEIGHT * rows.size.coerceIn(3, 12) + 35
        startNewPeriod()
    }

    // period from the previous distribution till today, with the default amount
    private fun startNewPeriod() {
        val session = dbService.session ?: return
        val today = LocalDate.now()
        val lastDistribution = runAndShowError {
            session.transactionDao.lastInterestDistributionDate(source.id, targetsByRole)
        }.getOrNull()
        val from = defaultInterestPeriodStart(lastDistribution, today.toKotlinLocalDate())
        amountEdited = false
        rows.forEach { it.fixed = null }
        updating = true
        try {
            toDatePicker.value = today
            fromDatePicker.value = from.toJavaLocalDate()
        } finally {
            updating = false
        }
        reload()
    }

    private fun period(): Period? {
        val from = fromDatePicker.value ?: return null
        val to = toDatePicker.value ?: return null
        if (from > to || to > LocalDate.now()) return null
        return Period(from.toKotlinLocalDate(), to.toKotlinLocalDate())
    }

    private fun loadSnapshot(session: Session, period: Period) = Snapshot(
        session.transactionDao.restAtEndOf(source.id, period.to),
        session.transactionDao.balanceWeights(rows.mapTo(mutableSetOf()) { it.id }, period.from, period.to),
    )

    private fun reload() {
        val session = dbService.session
        val period = period()
        snapshot = if (session == null || period == null) null
        else runAndShowError { loadSnapshot(session, period) }.getOrNull()
        if (!amountEdited) showDefaultAmount()
        recalculate()
    }

    private fun showDefaultAmount() {
        val rest = snapshot?.sourceRest ?: return
        updating = true
        try {
            amountField.text = RawMoney(rest.value.coerceAtLeast(0)).format(digits)
        } finally {
            updating = false
        }
    }

    private fun fixAmount(row: TargetRow, text: String) {
        if (text.isBlank()) {
            row.fixed = null
        } else {
            val amount = text.toRawMoneyOrNull(digits)
            if (amount == null || amount.value < 0) {
                Alert(Alert.AlertType.ERROR, "Некорректная сумма: $text", ButtonType.OK).showAndWait()
            } else {
                row.fixed = amount
                // the listener of the property recalculates everything
                if (!row.included.get()) row.included.set(true)
            }
        }
        recalculate()
        // the cell keeps the typed text if the value was not changed
        table.refresh()
    }

    private fun total(): RawMoney? =
        amountField.text.orEmpty().toRawMoneyOrNull(digits)?.takeIf { it.value >= 0 }

    private fun recalculate() {
        val snapshot = snapshot
        val period = period()
        val total = total()
        val included = rows.filter { it.included.get() }
        val fixedSum = RawMoney(included.sumOf { it.fixed?.value ?: 0L })

        val error = when {
            snapshot == null || period == null -> "Укажите период: начало не позже конца, конец не позже сегодня"
            total == null -> "Некорректная сумма для распределения"
            fixedSum.value > total.value -> "Суммы, заданные вручную, больше распределяемой"
            else -> null
        }

        val distribution = if (error != null || total == null || snapshot == null) null
        else distribute(
            total,
            included.map { snapshot.weights[it.id] ?: 0L },
            included.withIndex().mapNotNull { (index, row) -> row.fixed?.let { index to it } }.toMap(),
        )

        rows.forEach { row ->
            val weight = snapshot?.weights?.get(row.id)
            row.average.set(
                if (weight == null || period == null) ""
                else RawMoney(weight / periodDays(period.from, period.to)).format(digits)
            )
            row.share = RawMoney.ZERO
        }
        distribution?.amounts?.forEachIndexed { index, amount -> included[index].share = amount }
        rows.forEach { row ->
            val shown = distribution != null && row.included.get()
            row.amount.set(
                when {
                    shown -> row.share.format(digits)
                    row.included.get() -> row.fixed?.format(digits) ?: ""
                    else -> ""
                }
            )
            row.percent.set(
                if (!shown || total == null || total.value == 0L) ""
                else "%.1f%%".format(100.0 * row.share.value / total.value) + if (row.fixed != null) " *" else ""
            )
        }

        val distributed = RawMoney(distribution?.amounts?.sumOf { it.value } ?: 0L)
        totalLabel.text = if (distribution == null || snapshot == null) "" else
            "Остаток источника: ${snapshot.sourceRest.format(digits)}.  " +
                "Распределяется: ${distributed.format(digits)}.  " +
                "Не распределено: ${distribution.unallocated.format(digits)}"
        messageLabel.text = error
            ?: if (snapshot != null && distributed.value > snapshot.sourceRest.value)
                "Сумма больше остатка источника" else ""
        createButton.isDisable = distributed.value == 0L
    }

    private fun create() {
        val session = dbService.session ?: return
        val period = period() ?: return
        val shown = snapshot ?: return
        val actual = runAndShowError { loadSnapshot(session, period) }.getOrNull() ?: return
        if (actual != shown) {
            snapshot = actual
            if (!amountEdited) showDefaultAmount()
            recalculate()
            Alert(
                Alert.AlertType.INFORMATION,
                "Данные изменились, расчёт обновлён. Проверьте суммы и создайте проводку ещё раз.",
                ButtonType.OK
            ).showAndWait()
            return
        }

        val targets = rows.filter { it.share.value > 0 }
        val distributed = RawMoney(targets.sumOf { it.share.value })
        if (distributed.value == 0L) return
        if (distributed.value > shown.sourceRest.value && !confirm("Сумма больше остатка источника. Создать проводку?")) {
            return
        }

        val transaction = TransactionContent(
            id = Uuid.generate(),
            date = if (toDatePicker.value == LocalDate.now()) SecondsClock.now()
            else toDatePicker.value.toEndOfDayInstant(),
            description = descriptionField.text.orEmpty().trim(),
            items = listOf(TransactionContentItem(source.id, RawMoney(-distributed.value))) +
                targets.map { TransactionContentItem(it.id, it.share) },
        )
        runAndShowError { session.transactionDao.save(transaction) }.onSuccess {
            startNewPeriod()
            messageLabel.text = "Проводка на ${distributed.format(digits)} создана"
        }
    }

    private fun confirm(question: String): Boolean =
        Alert(Alert.AlertType.CONFIRMATION, question, ButtonType.YES, ButtonType.NO)
            .showAndWait().getOrNull() == ButtonType.YES
}
