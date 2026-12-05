package su.nepom.budget.desktop.ui.ai

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.inject.Inject
import javafx.application.Platform
import javafx.beans.property.SimpleStringProperty
import javafx.beans.value.ChangeListener
import javafx.collections.FXCollections
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.Node
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.Label
import javafx.scene.control.SplitPane
import javafx.scene.control.TableColumn
import javafx.scene.control.TableRow
import javafx.scene.control.TableView
import javafx.scene.control.ToggleButton
import javafx.scene.control.ToggleGroup
import javafx.scene.layout.HBox
import javafx.stage.Stage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.EventStoreService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.service.McpService
import su.nepom.budget.desktop.ui.transaction.detail.TransactionDetailController
import su.nepom.budget.desktop.ui.transaction.detail.digitsOf
import su.nepom.budget.desktop.util.formatDate
import su.nepom.budget.desktop.util.formatDateTime
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.desktop.util.toLocalDate
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.mcp.proposal.BalanceEffect
import su.nepom.budget.mcp.proposal.ChangeType
import su.nepom.budget.mcp.proposal.ProposalState
import su.nepom.budget.mcp.proposal.ProposedChange
import su.nepom.budget.mcp.proposal.applyChanges
import su.nepom.budget.mcp.proposal.balanceEffects
import su.nepom.budget.mcp.proposal.staleReasons
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.format
import java.net.URL
import java.util.*
import kotlin.jvm.optionals.getOrNull
import kotlin.math.abs

private val logger = KotlinLogging.logger {}

/**
 * The window where the user checks changes proposed by AI agents and accepts them all or rejects.
 */
@Suppress("unused")
class ChangesController @Inject constructor(
    private val mcpService: McpService,
    private val dbService: DbService,
    private val eventStoreService: EventStoreService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val localSettingsService: LocalSettingsService,
) : Controller, Initializable, StageAwareController, Disposable {

    private companion object {
        const val NAME = "changes"
    }

    private data class Row(val change: ProposedChange, val staleReason: String?)

    @FXML private lateinit var verticalSplitter: SplitPane
    @FXML private lateinit var changesSplitter: SplitPane
    @FXML private lateinit var changesTable: TableView<Row>
    @FXML private lateinit var noColumn: TableColumn<Row, String>
    @FXML private lateinit var typeColumn: TableColumn<Row, String>
    @FXML private lateinit var dateColumn: TableColumn<Row, String>
    @FXML private lateinit var accountsColumn: TableColumn<Row, String>
    @FXML private lateinit var amountColumn: TableColumn<Row, String>
    @FXML private lateinit var commentColumn: TableColumn<Row, String>
    @FXML private lateinit var removeButton: Button

    @FXML private lateinit var placeholderLabel: Label
    @FXML private lateinit var detailBox: Node
    @FXML private lateinit var commentLabel: Label
    @FXML private lateinit var staleLabel: Label
    @FXML private lateinit var differenceLabel: Label
    @FXML private lateinit var versionBox: HBox
    @FXML private lateinit var afterButton: ToggleButton
    @FXML private lateinit var beforeButton: ToggleButton
    @FXML private lateinit var transactionDetail: Node
    @FXML private lateinit var transactionDetailController: TransactionDetailController

    @FXML private lateinit var effectsTable: TableView<BalanceEffect>
    @FXML private lateinit var effectAccountColumn: TableColumn<BalanceEffect, String>
    @FXML private lateinit var effectNowColumn: TableColumn<BalanceEffect, String>
    @FXML private lateinit var effectAfterColumn: TableColumn<BalanceEffect, String>

    @FXML private lateinit var statusLabel: Label
    @FXML private lateinit var lockButton: Button
    @FXML private lateinit var unlockButton: Button
    @FXML private lateinit var acceptButton: Button
    @FXML private lateinit var rejectButton: Button

    private lateinit var stage: Stage

    private val proposals get() = mcpService.proposals

    private val rows = FXCollections.observableArrayList<Row>()
    private val effects = FXCollections.observableArrayList<BalanceEffect>()

    // revisions of changes which are not new for the user
    private val seen = mutableSetOf<Long>()

    // true while rows are replaced by code, not by the user
    private var updating = false

    // what the detail pane shows now, to not rebuild it without need
    private var shown: Pair<Row?, Boolean>? = null

    private var readError: String? = null

    private val scope = CoroutineScope(Dispatchers.Default)
    private var dbSubscription: Db.Subscription? = null
    private val sessionListener = ChangeListener<Session?> { _, _, _ ->
        subscribeDb()
        refresh()
    }
    private val syncListener = ChangeListener<Boolean> { _, _, _ -> refresh() }

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        setupChangesTable()
        setupEffectsTable()
        setupVersionButtons()
        removeButton.setOnAction { selected()?.let { proposals.remove(it.change.no) } }
        lockButton.setOnAction { proposals.lock() }
        unlockButton.setOnAction { proposals.unlock() }
        acceptButton.setOnAction { accept() }
        rejectButton.setOnAction { reject() }

        seen += proposals.state.value.changes.map { it.revision }
        dbService.sessionProperty.addListener(sessionListener)
        eventStoreService.syncInProgress.addListener(syncListener)
        subscribeDb()
        scope.launch { proposals.state.collect { Platform.runLater(::refresh) } }
        refresh()
    }

    override fun initialize(stage: Stage) {
        this.stage = stage
        transactionDetailController.setStage(stage)
        localSettingsService.bindSplitPane(stage, NAME, verticalSplitter)
        localSettingsService.bindSplitPane(stage, NAME, changesSplitter)
        localSettingsService.bindTableColumns(NAME, changesTable)
        localSettingsService.bindTableColumns(NAME, effectsTable)
    }

    override fun dispose() {
        scope.cancel()
        dbSubscription?.unsubscribe()
        dbSubscription = null
        dbService.sessionProperty.removeListener(sessionListener)
        eventStoreService.syncInProgress.removeListener(syncListener)
        proposals.unlock()
    }

    private fun subscribeDb() {
        dbSubscription?.unsubscribe()
        dbSubscription = dbService.db?.subscribe(Db.SubscribeKind.ALL, { Platform.runLater(::refresh) })
    }

    private fun setupChangesTable() {
        changesTable.items = rows
        changesTable.columns.forEach { it.isSortable = false }
        noColumn.setCellValueFactory { SimpleStringProperty(it.value.change.no.toString()) }
        typeColumn.setCellValueFactory { SimpleStringProperty(typeText(it.value)) }
        dateColumn.setCellValueFactory { SimpleStringProperty(dateText(it.value.change.after)) }
        accountsColumn.setCellValueFactory { SimpleStringProperty(accountsText(it.value.change.after)) }
        amountColumn.setCellValueFactory { SimpleStringProperty(amountText(it.value.change.after)) }
        commentColumn.setCellValueFactory { SimpleStringProperty(it.value.change.comment) }
        changesTable.setRowFactory {
            object : TableRow<Row>() {
                override fun updateItem(item: Row?, empty: Boolean) {
                    super.updateItem(item, empty)
                    style = when {
                        item == null || empty -> ""
                        item.staleReason != null -> "-fx-text-background-color: #c23b32;" + bold(item)
                        else -> bold(item)
                    }
                }

                private fun bold(item: Row) =
                    if (item.change.revision in seen) "" else "-fx-font-weight: bold;"
            }
        }
        changesTable.selectionModel.selectedItemProperty().addListener { _, _, row ->
            if (updating) return@addListener
            if (row != null && seen.add(row.change.revision)) changesTable.refresh()
            showDetail()
        }
        // a click on the row which is already selected also makes it seen
        changesTable.setOnMouseClicked {
            val row = selected() ?: return@setOnMouseClicked
            if (seen.add(row.change.revision)) changesTable.refresh()
        }
    }

    private fun setupEffectsTable() {
        effectsTable.items = effects
        effectAccountColumn.setCellValueFactory { SimpleStringProperty(accountName(it.value.account)) }
        effectNowColumn.setCellValueFactory { SimpleStringProperty(money(it.value.account, it.value.now)) }
        effectAfterColumn.setCellValueFactory { SimpleStringProperty(money(it.value.account, it.value.after)) }
    }

    private fun setupVersionButtons() {
        val group = ToggleGroup()
        afterButton.toggleGroup = group
        beforeButton.toggleGroup = group
        afterButton.isSelected = true
        group.selectedToggleProperty().addListener { _, old, new ->
            if (new == null) group.selectToggle(old) else showDetail()
        }
    }

    private fun refresh() {
        // late calls after the window is closed
        if (!scope.isActive) return
        val state = proposals.state.value
        val changes = state.changes
        val session = dbService.session
        // sync holds the database, old values stay until it ends
        val syncing = eventStoreService.syncInProgress.get()
        var stale: Map<Int, String> = rows.mapNotNull { row -> row.staleReason?.let { row.change.no to it } }.toMap()
        readError = null
        if (session != null && !syncing) {
            try {
                stale = session.staleReasons(changes)
                effects.setAll(session.balanceEffects(changes))
            } catch (e: Exception) {
                logger.error(e) { "Can't check proposed changes" }
                readError = "Не получается проверить изменения: ${e.message}"
            }
        }
        if (changes.isEmpty()) effects.clear()
        showRows(changes.map { Row(it, stale[it.no]) })
        showButtons(state, stale, syncing)
        showDetail()
    }

    private fun showRows(newRows: List<Row>) {
        if (newRows == rows) {
            changesTable.refresh()
            return
        }
        val selectedNo = selected()?.change?.no
        val selectedIndex = changesTable.selectionModel.selectedIndex
        updating = true
        try {
            rows.setAll(newRows)
            val index = rows.indexOfFirst { it.change.no == selectedNo }
                .takeIf { it >= 0 } ?: selectedIndex.coerceIn(0, maxOf(rows.size - 1, 0))
            changesTable.selectionModel.clearSelection()
            if (rows.isNotEmpty()) changesTable.selectionModel.select(index)
        } finally {
            updating = false
        }
    }

    private fun showButtons(state: ProposalState, stale: Map<Int, String>, syncing: Boolean) {
        val empty = state.changes.isEmpty()
        setVisible(lockButton, !state.locked)
        setVisible(unlockButton, state.locked)
        setVisible(acceptButton, state.locked)
        lockButton.isDisable = empty
        rejectButton.isDisable = empty
        acceptButton.isDisable = syncing || stale.isNotEmpty() || readError != null || dbService.session == null
        val error = readError
        statusLabel.text = when {
            empty -> emptyText(state)
            error != null -> error
            syncing -> "Идет синхронизация, принять изменения пока нельзя"
            stale.isNotEmpty() -> "Есть устаревшие изменения: уберите их или попросите агента обновить"
            state.locked -> "Список зафиксирован, агент не может его менять"
            else -> "Чтобы принять изменения, сначала зафиксируйте список"
        }
    }

    private fun emptyText(state: ProposalState): String {
        val previous = state.previousList ?: return "Изменений нет"
        val result = if (previous.accepted) "принят" else "отклонен"
        return "Изменений нет. Прошлый список (${previous.count}) $result ${previous.at.formatDateTime()}"
    }

    private fun selected(): Row? = changesTable.selectionModel.selectedItem

    private fun showDetail() {
        val row = selected()
        removeButton.isDisable = row == null
        val showBefore = beforeButton.isSelected && row?.change?.before != null
        if (shown == row to showBefore) return
        // another change is selected: start from its new version
        if (shown?.first?.change?.revision != row?.change?.revision && beforeButton.isSelected) {
            shown = null
            afterButton.isSelected = true
            return showDetail()
        }
        shown = row to showBefore
        setVisible(placeholderLabel, row == null)
        setVisible(detailBox, row != null)
        if (row == null) return
        val change = row.change
        commentLabel.text = change.comment
        staleLabel.text = row.staleReason?.let { "Устарело: $it" }.orEmpty()
        setVisible(staleLabel, row.staleReason != null)
        differenceLabel.text = change.before?.let { differences(it, change.after) }.orEmpty()
        setVisible(differenceLabel, change.before != null)
        setVisible(versionBox, change.before != null)
        setVisible(transactionDetail, true)
        transactionDetailController.showReadOnly(change.before?.takeIf { showBefore } ?: change.after)
    }

    private fun accept() {
        val changes = proposals.state.value.changes
        if (changes.isEmpty()) return
        val counts = changes.groupingBy { it.type }.eachCount()
        val message = "Добавить операций: ${counts[ChangeType.ADDED] ?: 0}\n" +
                "Изменить: ${counts[ChangeType.CHANGED] ?: 0}\n" +
                "Удалить: ${counts[ChangeType.DELETED] ?: 0}"
        if (!confirm("Принять все изменения?", message)) return
        val state = proposals.state.value
        if (!state.locked || state.changes != changes || eventStoreService.syncInProgress.get()) {
            refresh()
            return
        }
        val session = dbService.session ?: return
        runAndShowError { session.applyChanges(changes) }
            .onSuccess { proposals.accepted() }
            .onFailure { refresh() }
    }

    private fun reject() {
        val count = proposals.state.value.changes.size
        if (count == 0) return
        if (confirm("Отклонить все изменения?", "Изменений в списке: $count. Они будут удалены.")) proposals.reject()
    }

    private fun confirm(header: String, message: String): Boolean {
        val alert = Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL)
        alert.headerText = header
        alert.initOwner(stage)
        return alert.showAndWait().getOrNull() == ButtonType.OK
    }

    private fun typeText(row: Row): String {
        val type = when (row.change.type) {
            ChangeType.ADDED -> "добавлена"
            ChangeType.CHANGED -> "изменена"
            ChangeType.DELETED -> "удалена"
        }
        return if (row.staleReason == null) type else "$type (устарело)"
    }

    private fun dateText(transaction: TransactionContent): String = transaction.date.toLocalDate().formatDate()

    // "from -> to" for transfers, money accounts go first for other operations
    private fun accountsText(transaction: TransactionContent): String {
        val items = transaction.items
        val kinds = items.map { accountService.accounts[it.account.uuid]?.content?.kind }
        return if (items.size == 2 && kinds[0] == kinds[1]) {
            items.sortedBy { it.money.value }.joinToString(" -> ") { accountName(it.account) }
        } else {
            items.sortedBy { accountService.accounts[it.account.uuid]?.content?.kind != AccountKind.MONEY }
                .map { accountName(it.account) }.distinct().joinToString()
        }
    }

    private fun amountText(transaction: TransactionContent): String =
        transaction.items
            .map { money(it.account, RawMoney(abs(it.money.value))) }
            .distinct()
            .joinToString(" / ")

    private fun differences(before: TransactionContent, after: TransactionContent): String = buildList {
        if (before.deleted != after.deleted) add(if (after.deleted) "Операция удаляется" else "Операция восстанавливается")
        if (before.date.toLocalDate() != after.date.toLocalDate()) add("Дата: ${dateText(before)} -> ${dateText(after)}")
        if (before.description != after.description) add("Описание: \"${before.description}\" -> \"${after.description}\"")
        if (before.flag != after.flag) add(if (after.flag) "Ставится пометка" else "Снимается пометка")
        addAll(itemDifferences(before.items, after.items))
    }.joinToString("\n")

    private fun itemDifferences(before: List<TransactionContentItem>, after: List<TransactionContentItem>): List<String> {
        fun text(item: TransactionContentItem) = money(item.account, item.money)
        val added = after.toMutableList()
        val removed = mutableListOf<TransactionContentItem>()
        val changed = mutableListOf<String>()
        before.forEach { old ->
            val index = added.indexOfFirst { it.account == old.account }
            if (index < 0) {
                removed += old
            } else {
                val new = added.removeAt(index)
                if (new.money != old.money) {
                    changed += "${accountName(old.account)}: ${text(old)} -> ${text(new)}"
                }
            }
        }
        return changed +
                removed.map { "Убирается проводка: ${accountName(it.account)} ${text(it)}" } +
                added.map { "Новая проводка: ${accountName(it.account)} ${text(it)}" }
    }

    private fun accountName(id: AccountId): String = accountService.accounts[id.uuid]?.content?.name ?: "?"

    private fun money(id: AccountId, value: RawMoney): String {
        val account = accountService.accounts[id.uuid]
        val currency = account?.let { currencyService.currencies[it.content.currency.uuid]?.content?.name }.orEmpty()
        return "${value.format(digitsOf(account, currencyService))} $currency".trim()
    }

    private fun setVisible(node: Node, visible: Boolean) {
        node.isVisible = visible
        node.isManaged = visible
    }
}
