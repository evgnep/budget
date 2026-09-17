package su.nepom.budget.desktop.ui.transaction.detail

import jakarta.inject.Inject
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.scene.control.ToggleButton
import javafx.scene.control.ToggleGroup
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import javafx.scene.layout.VBox
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.OperationType

// which operation tab is active; DETAILS is the raw item list ("Проводки"), always available
enum class OperationTab { INCOME, EXPENSE, TRANSFER, EXCHANGE, CURRENCY_TRANSFER, DETAILS }

private val SIMPLE_TABS = setOf(OperationTab.INCOME, OperationTab.EXPENSE, OperationTab.TRANSFER)

// owns tab switching between the five structured operation-type forms (see OperationTypeForm) and
// "Проводки" - each form's own fields/logic live in its own controller, this class only knows how
// to pick one, carry values when the user switches tabs, and delegate item building/syncing to
// whichever form is active. Not itself an fx:include Controller: transactionDetail.fxml owns the
// view-mode/type toggle buttons and the content panes directly, TransactionDetailController wires
// them here via [configure] once every fx:include on that screen has finished loading.
class OperationFormCoordinator @Inject constructor(
  private val accountService: AccountService,
) {

  private lateinit var itemsProperty: SimpleObjectProperty<List<TransactionContentItem>>
  private lateinit var viewModeNormalButton: ToggleButton
  private lateinit var viewModeEntriesButton: ToggleButton
  private lateinit var typeSwitchBox: HBox
  private lateinit var operationContentPane: Region
  private lateinit var typeButtons: Map<OperationTab, ToggleButton>
  private lateinit var panes: Map<OperationTab, Node>
  private lateinit var controllers: Map<OperationTab, OperationTypeForm>

  val operationTabProperty = SimpleObjectProperty(this, "operationTab", OperationTab.EXPENSE)

  // last operation-type tab visited - restored when switching the view mode back from
  // "Проводки" to "Обычная операция"
  private var lastTypeTab = OperationTab.EXPENSE
  private lateinit var viewModeGroup: ToggleGroup
  private lateinit var typeGroup: ToggleGroup

  // guards against feedback while we push tab field values / selection programmatically
  private var syncingTab = false

  // account from a single-account list filter, pre-selected as the first account of a new operation
  var pendingFirstAccount: AccountObservable? = null

  // read-only mode: which operation-type tab to keep next to DETAILS (null = not read-only)
  var viewOnlyTypeTab: OperationTab? = null

  fun configure(
    itemsProperty: SimpleObjectProperty<List<TransactionContentItem>>,
    viewModeNormalButton: ToggleButton,
    viewModeEntriesButton: ToggleButton,
    typeSwitchBox: HBox,
    operationContentPane: Region,
    typeIncomeButton: ToggleButton,
    typeExpenseButton: ToggleButton,
    typeTransferButton: ToggleButton,
    typeExchangeButton: ToggleButton,
    typeCurrencyTransferButton: ToggleButton,
    incomePane: Node,
    expensePane: Node,
    transferPane: Node,
    exchangePane: Node,
    currencyTransferPane: Node,
    entriesPane: Node,
    income: SimpleAmountFormController,
    expense: SimpleAmountFormController,
    transfer: TransferFormController,
    exchange: ExchangeFormController,
    currencyTransfer: CurrencyTransferFormController,
  ) {
    this.itemsProperty = itemsProperty
    this.viewModeNormalButton = viewModeNormalButton
    this.viewModeEntriesButton = viewModeEntriesButton
    this.typeSwitchBox = typeSwitchBox
    this.operationContentPane = operationContentPane
    typeButtons = mapOf(
      OperationTab.INCOME to typeIncomeButton,
      OperationTab.EXPENSE to typeExpenseButton,
      OperationTab.TRANSFER to typeTransferButton,
      OperationTab.EXCHANGE to typeExchangeButton,
      OperationTab.CURRENCY_TRANSFER to typeCurrencyTransferButton,
    )
    panes = mapOf(
      OperationTab.INCOME to incomePane,
      OperationTab.EXPENSE to expensePane,
      OperationTab.TRANSFER to transferPane,
      OperationTab.EXCHANGE to exchangePane,
      OperationTab.CURRENCY_TRANSFER to currencyTransferPane,
      OperationTab.DETAILS to entriesPane,
    )
    controllers = mapOf(
      OperationTab.INCOME to income,
      OperationTab.EXPENSE to expense,
      OperationTab.TRANSFER to transfer,
      OperationTab.EXCHANGE to exchange,
      OperationTab.CURRENCY_TRANSFER to currencyTransfer,
    )
    controllers.forEach { (tab, controller) ->
      controller.onChanged = {
        controllers.values.forEach { it.refreshLabels() }
        if (operationTabProperty.value == tab) writeItemsFromTab(tab)
      }
    }

    operationTabProperty.addListener { _, _, tab ->
      tab ?: return@addListener
      syncingTab = true
      selectButtonsFor(tab)
      syncingTab = false
      applyTabChrome(tab)
    }

    // two independent segmented controls: view mode (Обычная операция / Проводки) and, only
    // meaningful in the "Обычная операция" mode, the operation type
    viewModeGroup = ToggleGroup()
    listOf(viewModeNormalButton, viewModeEntriesButton).forEach { it.toggleGroup = viewModeGroup }
    preventDeselection(viewModeGroup)
    viewModeGroup.selectedToggleProperty().addListener { _, old, new ->
      if (syncingTab || new == null || new === old) return@addListener
      val from = operationTabProperty.value
      val to = if (new === viewModeEntriesButton) OperationTab.DETAILS else lastTypeTab
      operationTabProperty.value = to
      onUserTabSwitch(from, to)
    }

    typeGroup = ToggleGroup()
    typeButtons.values.forEach { it.toggleGroup = typeGroup }
    preventDeselection(typeGroup)
    typeGroup.selectedToggleProperty().addListener { _, old, new ->
      if (syncingTab || new == null || new === old) return@addListener
      val from = operationTabProperty.value
      val to = typeButtons.entries.first { it.value === new }.key
      operationTabProperty.value = to
      onUserTabSwitch(from, to)
    }

    // the property starts on EXPENSE while the buttons still show their FXML-default selection -
    // align them
    syncingTab = true
    selectButtonsFor(operationTabProperty.value)
    syncingTab = false
    applyTabChrome(operationTabProperty.value)
  }

  // a ToggleGroup normally allows deselecting its only selected toggle by clicking it again,
  // leaving selectedToggle null - not wanted here, one of the two/five buttons must stay active
  private fun preventDeselection(group: ToggleGroup) {
    group.selectedToggleProperty().addListener { _, old, new -> if (new == null) group.selectToggle(old) }
  }

  private fun selectButtonsFor(tab: OperationTab) {
    if (tab == OperationTab.DETAILS) {
      viewModeEntriesButton.isSelected = true
    } else {
      viewModeNormalButton.isSelected = true
      lastTypeTab = tab
      typeButtons.getValue(tab).isSelected = true
    }
    typeSwitchBox.isVisible = tab != OperationTab.DETAILS
    typeSwitchBox.isManaged = tab != OperationTab.DETAILS
    // the segmented type control should be a single Tab stop, not five - only the selected
    // button stays reachable via Tab (clicking with the mouse still switches between them)
    typeButtons.forEach { (t, button) -> button.isFocusTraversable = t == tab }
    panes.forEach { (t, pane) ->
      pane.isVisible = t == tab
      pane.isManaged = t == tab
    }
    // only "Проводки" should stretch to fill the window (its table needs the room) - the five
    // structured forms stay at their natural height so footerGrid sits right below the last field
    VBox.setVgrow(operationContentPane, if (tab == OperationTab.DETAILS) Priority.ALWAYS else Priority.NEVER)
  }

  fun typeButtonFor(tab: OperationTab): ToggleButton = typeButtons.getValue(tab)

  fun tabForType(type: OperationType): OperationTab = when (type) {
    OperationType.INCOME -> OperationTab.INCOME
    OperationType.EXPENSE -> OperationTab.EXPENSE
    OperationType.TRANSFER -> OperationTab.TRANSFER
    OperationType.CURRENCY_TRANSFER -> OperationTab.CURRENCY_TRANSFER
    OperationType.CURRENCY_EXCHANGE -> OperationTab.EXCHANGE
    OperationType.MIXED -> OperationTab.DETAILS
  }

  private fun operationType(items: List<TransactionContentItem>): OperationType =
    OperationType.calculate(items, accountService.accounts.observableEntitiesByKey)

  fun tabFor(items: List<TransactionContentItem>): OperationTab = tabForType(operationType(items))

  // the last field before descriptionEditField in Tab order, for the given tab - used to send
  // focus backwards with Shift+Tab out of the description field
  fun fieldBeforeDescriptionForTab(tab: OperationTab): Node? =
    if (tab == OperationTab.DETAILS) null else controllers[tab]?.lastFieldBeforeDescription()

  fun applyTabChrome(activeTab: OperationTab) {
    // the bold header follows the operation type of the current rows, not the open tab -
    // so it stays put when the user visits DETAILS. Empty / mixed rows fall back to the open tab.
    val highlightTab = tabForType(operationType(itemsProperty.get() ?: emptyList()))
      .takeIf { it != OperationTab.DETAILS } ?: activeTab
    typeButtons.forEach { (t, button) ->
      button.style = if (t == highlightTab) "-fx-font-weight: bold;" else ""
    }
    val typeTab = viewOnlyTypeTab
    if (typeTab != null) {
      // history / read-only: keep only the type button matching the operation type visible,
      // alongside the two view-mode buttons and the "Проводки" pane.
      typeButtons.forEach { (t, button) ->
        val show = t == typeTab
        button.isVisible = show
        button.isManaged = show
      }
    }
  }

  private fun onUserTabSwitch(from: OperationTab?, to: OperationTab) {
    val src = from?.let { controllers[it] }
    val dst = controllers[to]
    if (src != null && dst != null) {
      when {
        from in SIMPLE_TABS && to in SIMPLE_TABS -> {
          dst.setPrimaryAccount(src.primaryAccount())
          dst.setSecondaryAccount(src.secondaryAccount())
          dst.setAmountText(src.amountText())
        }
        from in SIMPLE_TABS -> dst.setPrimaryAccount(src.primaryAccount())
        to in SIMPLE_TABS -> dst.setPrimaryAccount(src.primaryAccount())
        // EXCHANGE <-> CURRENCY_TRANSFER: no shared field to carry over
      }
    }
    controllers.values.forEach { it.refreshLabels() }
    if (to != OperationTab.DETAILS) writeItemsFromTab(to)
  }

  private fun writeItemsFromTab(tab: OperationTab) {
    val items = controllers[tab]?.buildItems() ?: return
    if (itemsProperty.value != items) itemsProperty.set(items)
  }

  fun applyPendingFirstAccount() {
    val account = pendingFirstAccount ?: return
    pendingFirstAccount = null
    controllers[operationTabProperty.value]?.setPrimaryAccount(account)
  }

  fun syncTabFieldsFrom(items: List<TransactionContentItem>) {
    controllers.values.forEach { it.reset() }
    val type = operationType(items)
    val tab = tabForType(type)
    controllers[tab]?.syncFrom(items)
    operationTabProperty.value = tab
  }

  // starts a new, empty operation on the EXPENSE tab, pre-selecting firstAccount if given (from a
  // single-account list filter)
  fun startNewOperation(firstAccount: AccountObservable?) {
    controllers.values.forEach { it.reset() }
    // force EXPENSE before applyPendingFirstAccount so it has a simple tab to put the account into
    operationTabProperty.value = OperationTab.EXPENSE
    pendingFirstAccount = firstAccount
    applyPendingFirstAccount()
  }

  // extra validation problems only the currently active structured tab knows about (currently:
  // unresolved currency-exchange rate on the "Валютный перевод" tab) - empty when not applicable
  fun activeValidationProblems(): List<String> = controllers[operationTabProperty.value]?.validationProblems() ?: emptyList()

  // history / read-only view: hide every control every structured form owns that lets the user edit
  fun applyReadOnly() {
    controllers.values.forEach { it.applyReadOnly() }
  }
}
