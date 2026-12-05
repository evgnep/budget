package su.nepom.budget.desktop.ui.transaction.detail

import su.nepom.budget.desktop.ui.transaction.AccountPicker
import jakarta.inject.Inject
import javafx.application.Platform
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleObjectProperty
import javafx.beans.property.SimpleStringProperty
import javafx.collections.FXCollections
import javafx.collections.ListChangeListener
import javafx.fxml.FXML
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.TableCell
import javafx.scene.control.TableColumn
import javafx.scene.control.TableView
import javafx.scene.control.cell.CheckBoxTableCell
import javafx.scene.control.cell.TextFieldTableCell
import javafx.scene.paint.Color
import javafx.stage.Stage
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toRawMoneyOrNull
import java.time.LocalDate

// the "Проводки" tab, loaded via fx:include (see itemsTableEditor.fxml / transactionDetail.fxml):
// a raw editable table of transaction items, plus the balance-per-currency check. Structured tabs
// (see OperationTabsPanel) write into the same itemsProperty; this class only cares about keeping
// itemRows <-> itemsProperty in sync and validating/summing them. itemsProperty and everything
// else not available through DI is pushed in by TransactionDetailController via [configure].
class ItemsTableEditor @Inject constructor(
  private val accountService: AccountService,
  private val currencyService: CurrencyService,
  private val accountPicker: AccountPicker,
  private val localSettingsService: LocalSettingsService,
) : Controller {

  private companion object {
    const val NAME = "transactionDetail"
  }

  @FXML
  private lateinit var itemsTable: TableView<ItemRow>
  @FXML
  private lateinit var itemAccountColumn: TableColumn<ItemRow, String>
  @FXML
  private lateinit var itemCurrencyColumn: TableColumn<ItemRow, String>
  @FXML
  private lateinit var itemKindColumn: TableColumn<ItemRow, String>
  @FXML
  private lateinit var itemAmountColumn: TableColumn<ItemRow, String>
  @FXML
  private lateinit var itemDescriptionColumn: TableColumn<ItemRow, String>
  @FXML
  private lateinit var itemFlagColumn: TableColumn<ItemRow, Boolean>
  @FXML
  private lateinit var itemReservedUntilColumn: TableColumn<ItemRow, String>
  @FXML
  private lateinit var addItemButton: Button
  @FXML
  private lateinit var removeItemButton: Button

  // not available through DI - pushed in by TransactionDetailController.configure(), see class doc
  private lateinit var itemsProperty: SimpleObjectProperty<List<TransactionContentItem>>
  private lateinit var balanceLabel: Label
  private lateinit var stageProvider: () -> Stage
  private lateinit var viewOnlyProvider: () -> Boolean
  // extra validation problems that only the structured tabs know about (currently: unresolved
  // currency-exchange-pair rate on the "Валютный перевод" tab) - empty when not applicable
  private lateinit var extraValidationProblems: () -> List<String>
  // called after itemsProperty is rebuilt from an external write (a structured tab, form load, ...)
  private lateinit var onExternalItemsChange: () -> Unit

  class ItemRow(
    account: AccountObservable?,
    amount: String,
    description: String,
    flag: Boolean,
    reservedUntil: LocalDate? = null,
  ) {
    val account = SimpleObjectProperty<AccountObservable?>(this, "account", account)
    val amount = SimpleStringProperty(this, "amount", amount)
    val description = SimpleStringProperty(this, "description", description)
    val flag = SimpleBooleanProperty(this, "flag", flag)
    val reservedUntil = SimpleObjectProperty<LocalDate?>(this, "reservedUntil", reservedUntil)
  }

  val itemRows = FXCollections.observableArrayList<ItemRow> { row ->
    arrayOf(row.account, row.amount, row.description, row.flag, row.reservedUntil)
  }
  private var rebuildingRows = false
  private var syncingFromRows = false

  @FXML
  private fun initialize() {
    localSettingsService.bindTableColumns(NAME, itemsTable)
    itemsTable.items = itemRows
    itemsTable.isEditable = true

    itemAccountColumn.setCellValueFactory {
      SimpleStringProperty(it.value.account.get()?.content?.name ?: "(не выбран)")
    }
    itemAccountColumn.setCellFactory {
      object : TableCell<ItemRow, String>() {
        init {
          setOnMouseClicked { e ->
            if (e.clickCount == 2) tableRow?.item?.let { pickAccountForRow(it) }
          }
        }

        override fun updateItem(item: String?, empty: Boolean) {
          super.updateItem(item, empty)
          text = if (empty) null else item
        }
      }
    }
    itemCurrencyColumn.setCellValueFactory {
      SimpleStringProperty(it.value.account.get()?.let { acc -> currencyName(acc, currencyService) } ?: "")
    }
    itemKindColumn.setCellValueFactory {
      SimpleStringProperty(it.value.account.get()?.content?.kind?.label ?: "")
    }
    itemAmountColumn.setCellValueFactory { it.value.amount }
    itemAmountColumn.cellFactory = TextFieldTableCell.forTableColumn()
    // evaluate an arithmetic formula in the cell and store the rounded result
    itemAmountColumn.setOnEditCommit { e ->
      val row = e.rowValue ?: return@setOnEditCommit
      row.amount.set(evaluateAmountFormula(e.newValue.orEmpty(), digitsOf(row.account.get(), currencyService)))
      syncItemsFromRows()
    }
    itemDescriptionColumn.setCellValueFactory { it.value.description }
    itemDescriptionColumn.cellFactory = TextFieldTableCell.forTableColumn()
    itemFlagColumn.setCellValueFactory { it.value.flag as javafx.beans.value.ObservableValue<Boolean> }
    itemFlagColumn.cellFactory = CheckBoxTableCell.forTableColumn(itemFlagColumn)

    // reserved-until date as ISO text, empty = not reserved (see docs/budget.md)
    itemReservedUntilColumn.setCellValueFactory {
      SimpleStringProperty(it.value.reservedUntil.get()?.toString() ?: "")
    }
    itemReservedUntilColumn.cellFactory = TextFieldTableCell.forTableColumn()
    itemReservedUntilColumn.setOnEditCommit { e ->
      val row = e.rowValue ?: return@setOnEditCommit
      val text = e.newValue.orEmpty().trim()
      row.reservedUntil.set(if (text.isEmpty()) null else runCatching { LocalDate.parse(text) }.getOrNull())
      syncItemsFromRows()
    }

    addItemButton.setOnAction { addItemRow() }
    removeItemButton.setOnAction {
      itemsTable.selectionModel.selectedItem?.let { itemRows.remove(it) }
    }

    itemRows.addListener(ListChangeListener { if (!rebuildingRows) syncItemsFromRows() })
  }

  // wires this fragment to the rest of the "Операция" screen - must run after every fx:include on
  // that screen has finished loading (this fragment's own @FXML fields are already set by then).
  fun configure(
    itemsProperty: SimpleObjectProperty<List<TransactionContentItem>>,
    balanceLabel: Label,
    stageProvider: () -> Stage,
    viewOnlyProvider: () -> Boolean,
    extraValidationProblems: () -> List<String>,
    onExternalItemsChange: () -> Unit,
  ) {
    this.itemsProperty = itemsProperty
    this.balanceLabel = balanceLabel
    this.stageProvider = stageProvider
    this.viewOnlyProvider = viewOnlyProvider
    this.extraValidationProblems = extraValidationProblems
    this.onExternalItemsChange = onExternalItemsChange

    itemsProperty.addListener { _, _, value ->
      if (!syncingFromRows) rebuildRows(value ?: emptyList())
      updateBalanceLabel()
      onExternalItemsChange()
    }
  }

  private fun rebuildRows(items: List<TransactionContentItem>) {
    rebuildingRows = true
    itemRows.setAll(items.map { it.toRow() })
    rebuildingRows = false
  }

  private fun syncItemsFromRows() {
    syncingFromRows = true
    itemsProperty.set(rowsToItems())
    syncingFromRows = false
    updateBalanceLabel()
  }

  private fun TransactionContentItem.toRow(): ItemRow {
    val acc = accountService.accounts[account.uuid]
    return ItemRow(acc, money.format(digitsOf(acc, currencyService)), description, flag, reservedUntil?.toJavaLocalDate())
  }

  private fun rowsToItems(): List<TransactionContentItem> =
    itemRows.mapNotNull { row ->
      val acc = row.account.get() ?: return@mapNotNull null
      val money = row.amount.get().toRawMoneyOrNull(digitsOf(acc, currencyService)) ?: RawMoney.ZERO
      TransactionContentItem(
        account = AccountId(acc.uuid),
        money = money,
        description = row.description.get(),
        flag = row.flag.get(),
        reservedUntil = row.reservedUntil.get()?.toKotlinLocalDate(),
      )
    }

  fun addItemRow() {
    val picked = accountPicker.pick(stageProvider(), emptySet(), multi = false) ?: return
    val account = picked.firstOrNull()?.let { accountService.accounts[it.uuid] } ?: return
    val row = ItemRow(account, "", "", false)
    itemRows.add(row)
    Platform.runLater { itemsTable.selectionModel.select(row) }
  }

  private fun pickAccountForRow(row: ItemRow) {
    if (viewOnlyProvider()) return
    val pre = row.account.get()?.let { setOf(AccountId(it.uuid)) } ?: emptySet()
    val picked = accountPicker.pick(stageProvider(), pre, multi = false) ?: return
    val id = picked.firstOrNull() ?: return
    row.account.set(accountService.accounts[id.uuid])
    syncItemsFromRows()
    // forced refresh: table does not repaint the row while we are still
    // inside the double-click handler that opened the modal picker
    Platform.runLater { itemsTable.refresh() }
  }

  fun validateItems(): List<String> {
    val extraProblems = extraValidationProblems()
    if (extraProblems.isNotEmpty()) return extraProblems
    val problems = mutableListOf<String>()
    if (itemRows.isEmpty()) {
      problems.add("Добавьте хотя бы одну строку")
      return problems
    }
    itemRows.forEachIndexed { i, row ->
      val acc = row.account.get()
      if (acc == null) problems.add("Строка ${i + 1}: выберите счёт")
      else if (row.amount.get().toRawMoneyOrNull(digitsOf(acc, currencyService)) == null)
        problems.add("Строка ${i + 1}: некорректная сумма")
    }
    if (problems.isEmpty()) {
      computeBalance().forEach { (currencyId, sums) ->
        if (sums.first != sums.second) {
          val name = currencyService.currencies[currencyId.uuid]?.content?.name ?: "?"
          problems.add("Не сходится по валюте $name")
        }
      }
    }
    return problems
  }

  private fun computeBalance(): Map<CurrencyId, Pair<Long, Long>> {
    val sums = mutableMapOf<CurrencyId, LongArray>()
    itemRows.forEach { row ->
      val acc = row.account.get() ?: return@forEach
      val raw = row.amount.get().toRawMoneyOrNull(digitsOf(acc, currencyService))?.value ?: return@forEach
      val arr = sums.getOrPut(acc.content.currency) { LongArray(2) }
      when (acc.content.kind) {
        AccountKind.MONEY -> arr[0] += raw
        AccountKind.BUDGET -> arr[1] += raw
      }
    }
    return sums.mapValues { it.value[0] to it.value[1] }
  }

  private fun updateBalanceLabel() {
    val balance = computeBalance()
    if (balance.isEmpty()) {
      balanceLabel.text = ""
      return
    }
    var allBalanced = true
    val text = balance.entries.joinToString("\n") { (currencyId, sums) ->
      val cur = currencyService.currencies[currencyId.uuid]
      val digits = cur?.content?.digitsAfterPoint ?: 2
      val name = cur?.content?.name ?: "?"
      val balanced = sums.first == sums.second
      if (!balanced) allBalanced = false
      val mark = if (balanced) "✓" else "✗"
      "$name: деньги ${RawMoney(sums.first).format(digits)} / бюджет ${RawMoney(sums.second).format(digits)} $mark"
    }
    balanceLabel.text = text
    balanceLabel.textFill = if (allBalanced) Color.GREEN else Color.RED
  }

  // used by TransactionDetailController to send Shift+Tab focus here from descriptionEditField
  // when the DETAILS tab is active
  val focusTarget: Button get() = addItemButton

  // history / read-only view: hide every control this fragment owns that lets the user edit
  fun applyReadOnly() {
    itemsTable.isEditable = false
    listOf(addItemButton, removeItemButton).forEach {
      it.isVisible = false
      it.isManaged = false
    }
  }
}
