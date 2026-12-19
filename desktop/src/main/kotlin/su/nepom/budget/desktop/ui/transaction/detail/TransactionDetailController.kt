package su.nepom.budget.desktop.ui.transaction.detail

import jakarta.inject.Inject
import javafx.application.Platform
import javafx.beans.property.SimpleObjectProperty
import javafx.event.ActionEvent
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.Node
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.scene.control.CheckBox
import javafx.scene.control.Hyperlink
import javafx.scene.control.DatePicker
import javafx.scene.control.Label
import javafx.scene.control.TextArea
import javafx.scene.control.TextField
import javafx.scene.control.ToggleButton
import javafx.scene.input.KeyCode
import javafx.scene.input.KeyEvent
import javafx.scene.layout.HBox
import javafx.scene.layout.StackPane
import javafx.scene.layout.VBox
import javafx.scene.shape.Rectangle
import javafx.stage.Stage
import org.controlsfx.control.SearchableComboBox
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.model.TransactionObservable
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.ui.history.History
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.FormDriver
import su.nepom.budget.desktop.util.fx.FormState
import su.nepom.budget.desktop.util.fx.setupFlexibleDateFormat
import su.nepom.budget.desktop.util.formatDateTime
import su.nepom.budget.desktop.util.toLocalDate
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid
import java.net.URL
import java.time.LocalDate
import java.util.*

// the "Операция" detail screen. Owns the FormDriver wiring and window chrome (shortcuts, focus
// ring, meta panel, delete/copy buttons, event info); date/description/flag are single physical
// controls declared once (dateGrid/footerGrid) and never move - only the middle content switches,
// via fx:include per operation type (see OperationFormCoordinator, OperationTypeForm) and
// ItemsTableEditor ("Проводки"). Everything those need that isn't available through Dagger
// (itemsProperty, stage, ...) is pushed in from initialize() via their configure() methods.
@Suppress("unused", "UNCHECKED_CAST")
class TransactionDetailController @Inject constructor(
  private val dbService: DbService,
  private val history: History,
  private val coordinator: OperationFormCoordinator,
) : Controller, Initializable {

  private lateinit var stage: Stage
  private var viewOnly = false
  // mirrors the "Разрешить редактирование" master switch (off by default) - toggling the
  // deleted checkbox programmatically does not by itself move FormDriver's state to EDIT
  // unless editing is allowed, so the delete/restore button must respect it too
  private var editingAllowed = true

  // conflict-resolution dialog: edit in memory, no DB reads (a sync may hold the DB) and no DB write
  private var conflictMode = false

  private val transactionFactory = TransactionObservable.Factory()

  private val itemsProperty = SimpleObjectProperty<List<TransactionContentItem>>(this, "items", emptyList())

  lateinit var formDriver: FormDriver<*, TransactionObservable>
    private set

  val formState: FormState get() = formDriver.state

  // detail form
  @FXML
  private lateinit var root: StackPane
  @FXML
  private lateinit var focusRingOverlay: Rectangle
  @FXML
  private lateinit var idTextField: TextField
  @FXML
  private lateinit var dateEditPicker: DatePicker
  @FXML
  private lateinit var descriptionEditField: TextArea
  @FXML
  private lateinit var flagCheckbox: CheckBox
  @FXML
  private lateinit var deletedCheckbox: CheckBox
  @FXML
  private lateinit var itemsEditorBox: VBox
  @FXML
  private lateinit var viewModeBox: HBox
  @FXML
  private lateinit var viewModeNormalButton: ToggleButton
  @FXML
  private lateinit var viewModeEntriesButton: ToggleButton
  @FXML
  private lateinit var allowEditToggle: ToggleButton
  @FXML
  private lateinit var typeSwitchBox: HBox
  @FXML
  private lateinit var typeIncomeButton: ToggleButton
  @FXML
  private lateinit var typeExpenseButton: ToggleButton
  @FXML
  private lateinit var typeTransferButton: ToggleButton
  @FXML
  private lateinit var typeExchangeButton: ToggleButton
  @FXML
  private lateinit var typeCurrencyTransferButton: ToggleButton
  @FXML
  private lateinit var operationContentPane: StackPane

  // fx:include="<type>Content.fxml" - root node and controller, auto-injected by FXMLLoader from
  // each <fx:include fx:id="..."> tag. incomeContent/expenseContent share the same controller
  // class (SimpleAmountFormController), see its class doc.
  @FXML
  private lateinit var incomeContent: Node
  @FXML
  private lateinit var incomeContentController: SimpleAmountFormController
  @FXML
  private lateinit var expenseContent: Node
  @FXML
  private lateinit var expenseContentController: SimpleAmountFormController
  @FXML
  private lateinit var transferContent: Node
  @FXML
  private lateinit var transferContentController: TransferFormController
  @FXML
  private lateinit var exchangeContent: Node
  @FXML
  private lateinit var exchangeContentController: ExchangeFormController
  @FXML
  private lateinit var currencyTransferContent: Node
  @FXML
  private lateinit var currencyTransferContentController: CurrencyTransferFormController

  @FXML
  private lateinit var entriesPane: VBox
  @FXML
  private lateinit var balanceLabel: Label

  // fx:include="itemsTableEditor.fxml" - root node and its ItemsTableEditor controller, both
  // auto-injected by FXMLLoader from the <fx:include fx:id="itemsEditor"> tag
  @FXML
  private lateinit var itemsEditor: VBox
  @FXML
  private lateinit var itemsEditorController: ItemsTableEditor

  @FXML
  private lateinit var eventInfoLabel: Label
  @FXML
  private lateinit var changedAtLabel: Label
  @FXML
  private lateinit var creatorRowLabel: Label
  @FXML
  private lateinit var creatorLabel: Label
  @FXML
  private lateinit var historyLink: Hyperlink
  @FXML
  private lateinit var metaToggleLabel: Label
  @FXML
  private lateinit var metaPane: javafx.scene.layout.GridPane
  @FXML
  private lateinit var deleteButton: Button
  @FXML
  private lateinit var okButton: Button
  @FXML
  private lateinit var cancelButton: Button
  @FXML
  private lateinit var copyButton: Button

  override fun initialize(location: URL?, resources: ResourceBundle?) {
    dateEditPicker.setupFlexibleDateFormat()
    val stageProvider = { stage }
    incomeContentController.configure(income = true, stageProvider)
    expenseContentController.configure(income = false, stageProvider)
    transferContentController.configure(stageProvider)
    exchangeContentController.configure(stageProvider)
    currencyTransferContentController.configure(stageProvider)
    coordinator.configure(
      itemsProperty,
      viewModeNormalButton, viewModeEntriesButton, typeSwitchBox, operationContentPane,
      typeIncomeButton, typeExpenseButton, typeTransferButton, typeExchangeButton, typeCurrencyTransferButton,
      incomeContent, expenseContent, transferContent, exchangeContent, currencyTransferContent, entriesPane,
      incomeContentController, expenseContentController, transferContentController,
      exchangeContentController, currencyTransferContentController,
    )
    itemsEditorController.configure(
      itemsProperty, balanceLabel, stageProvider, { viewOnly },
      { coordinator.activeValidationProblems() },
      { if (::formDriver.isInitialized) coordinator.applyTabChrome(coordinator.operationTabProperty.value) },
    )
    setupForm()
    setupShortcuts()
    setupMetaToggle()
    setupFooterButtons()
    setupDescriptionTabTraversal()
    setupFocusRingRefresh()
    setupAllowEditToggle()
    updateEventInfo(null)
    updateCopyButton()
  }

  // "Разрешить редактирование" used to be a checkbox next to the master list, now a toggle right
  // beside the "Обычная операция" / "Проводки" switch - off by default, existing operations open
  // read-only until explicitly unlocked
  private fun setupAllowEditToggle() {
    updateAllowEditToggleChrome(allowEditToggle.isSelected)
    allowEditToggle.selectedProperty().addListener { _, _, allowed ->
      updateAllowEditToggleChrome(allowed)
      setEditingAllowed(allowed)
    }
    setEditingAllowed(allowEditToggle.isSelected)
  }

  private fun updateAllowEditToggleChrome(allowed: Boolean) {
    allowEditToggle.text = if (allowed) "Редактирование разрешено" else "Редактирование запрещено, разрешить"
  }

  // Tab-ing onto a SearchableComboBox or flagCheckbox does set its :focused pseudo-class right
  // away, but AtlantaFX's own :focused style for them apparently needs a later repaint (typing, a
  // click, ...) to actually show - a plain CSS ":focused" rule of our own didn't help either.
  // Sidestep the whole CSS pseudo-class path: draw focusRingOverlay (see the FXML/CSS) directly
  // over whichever of those controls currently has focus, positioned in root's own coordinates
  // since it is root's sibling in the StackPane.
  private fun setupFocusRingRefresh() {
    fun bind(scene: javafx.scene.Scene) {
      scene.focusOwnerProperty().addListener { _, _, focused -> updateFocusRing(focused) }
      updateFocusRing(scene.focusOwner)
    }
    root.scene?.let(::bind)
    root.sceneProperty().addListener { _, _, scene -> scene?.let(::bind) }
  }

  private fun updateFocusRing(focused: Node?) {
    if (focused == null || (focused !is SearchableComboBox<*> && focused !== flagCheckbox)) {
      focusRingOverlay.isVisible = false
      return
    }
    val bounds = root.sceneToLocal(focused.localToScene(focused.boundsInLocal))
    focusRingOverlay.x = bounds.minX - 2
    focusRingOverlay.y = bounds.minY - 2
    focusRingOverlay.width = bounds.width + 4
    focusRingOverlay.height = bounds.height + 4
    focusRingOverlay.isVisible = true
  }

  // TextArea's default behavior inserts a tab character instead of moving focus - Tab must follow
  // the same field order as everywhere else: onward to flagCheckbox, back to the active tab's
  // amount field
  private fun setupDescriptionTabTraversal() {
    descriptionEditField.addEventFilter(KeyEvent.KEY_PRESSED) { e ->
      if (e.code != KeyCode.TAB) return@addEventFilter
      e.consume()
      if (e.isShiftDown) fieldBeforeDescription(coordinator.operationTabProperty.value).requestFocus()
      else flagCheckbox.requestFocus()
    }
  }

  private fun fieldBeforeDescription(tab: OperationTab): Node =
    coordinator.fieldBeforeDescriptionForTab(tab) ?: itemsEditorController.focusTarget

  // "Служебные данные" (id / changed at / creator / place) starts collapsed - it's rarely needed
  private fun setupMetaToggle() {
    metaPane.isVisible = false
    metaPane.isManaged = false
    metaToggleLabel.setOnMouseClicked {
      val expand = !metaPane.isVisible
      metaPane.isVisible = expand
      metaPane.isManaged = expand
      metaToggleLabel.text = if (expand) "▾ Служебные данные" else "▸ Служебные данные"
    }
  }

  // "Удалить операцию" / "Восстановить операцию" (footer, left) toggles the "Удалена" checkbox
  // and saves - deleting asks for confirmation first, restoring does not (non-destructive).
  private fun setupFooterButtons() {
    deleteButton.setOnAction { onDeleteButtonClicked() }
    deletedCheckbox.selectedProperty().addListener { _, _, deleted -> updateDeleteButton(deleted) }
    updateDeleteButton(deletedCheckbox.isSelected)
  }

  private fun updateDeleteButton(deleted: Boolean) {
    deleteButton.text = if (deleted) "Восстановить операцию" else "Удалить операцию"
    deleteButton.style = "-fx-background-color: transparent; -fx-text-fill: " +
      if (deleted) "#2e5aac;" else "#c23b32;"
  }

  private fun onDeleteButtonClicked() {
    if (deletedCheckbox.isSelected) {
      deletedCheckbox.isSelected = false
      okButton.fire()
      return
    }
    val alert = Alert(
      Alert.AlertType.CONFIRMATION,
      "Удалить операцию?",
      ButtonType.OK, ButtonType.CANCEL,
    )
    alert.title = "Удаление операции"
    alert.headerText = null
    if (::stage.isInitialized) alert.initOwner(stage)
    if (alert.showAndWait().orElse(null) != ButtonType.OK) return
    deletedCheckbox.isSelected = true
    okButton.fire()
  }

  // Esc - cancel, Shift+Enter - save, Ctrl+Shift+Enter - save and copy.
  // fire() on a disabled button is a no-op, so no extra state checks are needed.
  private fun setupShortcuts() {
    root.addEventFilter(KeyEvent.KEY_PRESSED) { e ->
      when {
        e.code == KeyCode.ESCAPE -> cancelButton.fire()
        e.code == KeyCode.ENTER && e.isShiftDown && e.isShortcutDown -> copyButton.fire()
        e.code == KeyCode.ENTER && e.isShiftDown -> okButton.fire()
        else -> return@addEventFilter
      }
      e.consume()
    }
  }

  fun setStage(stage: Stage) {
    this.stage = stage
  }

  // when off, existing transactions open read-only; new transactions and copying stay available
  fun setEditingAllowed(allowed: Boolean) {
    editingAllowed = allowed
    formDriver.setEditingEnabled(allowed)
    refreshDeleteButtonDisabled()
  }

  fun onMasterSelectionChanged(selected: TransactionObservable?) {
    updateEventInfo(selected)
    if (selected != null) coordinator.pendingFirstAccount = null
    // form state is set by MasterDetailFormDriver on the same selection event - defer so we read it settled
    Platform.runLater {
      updateCopyButton()
      // a NEW operation (freshly started or the copy from "save and copy") keeps its own
      // pre-filled fields - a master reselection must not overwrite them
      if (formDriver.state == FormState.NEW) return@runLater
      // sync from the selected row, not formDriver.item: while a "save changes?" dialog is open
      // formDriver.item is still the previous row (setItem is blocked on the modal)
      coordinator.syncTabFieldsFrom(selected?.content?.items ?: emptyList())
    }
  }

  // new transaction has no events yet - clear the info fields; firstAccount comes from a
  // single-account list filter and is pre-selected as the first account
  fun onNewStarted(firstAccount: AccountObservable? = null) {
    updateEventInfo(null)
    updateCopyButton()
    coordinator.startNewOperation(firstAccount)
    // Tab order starts at the type selector, then walks date -> accounts -> amount -> description
    // -> flag; land the initial focus there instead of wherever the mouse click left it
    Platform.runLater {
      coordinator.typeButtonFor(coordinator.operationTabProperty.value).requestFocus()
    }
  }

  // saved transaction may be outside the current page/filter - keep showing its event info
  fun showEventInfoForCurrentItem() = updateEventInfo(formDriver.item)

  // edit a version inside the conflict-resolution dialog: OK returns the content, no DB write
  fun editForConflict(
    content: TransactionContent,
    onAccept: (TransactionContent) -> Unit,
    onCancel: () -> Unit,
  ) {
    conflictMode = true
    // editing is already forced on for conflict resolution (see formDriver.editItem below) - the
    // "Разрешить редактирование" toggle would be redundant and misleading here
    allowEditToggle.isVisible = false
    allowEditToggle.isManaged = false
    formDriver.contentSink = { onAccept(it as TransactionContent) }
    formDriver.cancelSink = onCancel
    formDriver.editItem(TransactionObservable(content))
    coordinator.syncTabFieldsFrom(content.items)
    coordinator.applyTabChrome(coordinator.operationTabProperty.value)
  }

  // show a past version of a transaction (from the history form), view only
  fun showReadOnly(content: TransactionContent) {
    viewOnly = true
    coordinator.viewOnlyTypeTab = coordinator.tabFor(content.items)
    formDriver.showReadOnly(TransactionObservable(content))
    // keep the tab area usable for selection/copy, just turn off editing and the buttons
    // (FormDriver.applyReadOnly would otherwise disable the whole operationContentPane subtree -
    // re-enable it and gate per-control instead; viewModeBox/typeSwitchBox are never a FormDriver
    // field, so mode/type switching always stays available)
    operationContentPane.isDisable = false
    itemsEditorController.applyReadOnly()
    // eventInfoLabel/changedAtLabel/creatorRowLabel/creatorLabel show the *current* transaction's
    // last event, which would be misleading for a past version shown here - keep them hidden
    // regardless of the meta toggle. The toggle itself (and the id row) stays usable, same as edit.
    listOf(copyButton, deleteButton, eventInfoLabel, changedAtLabel, creatorRowLabel, creatorLabel, historyLink, allowEditToggle)
      .forEach {
        it.isVisible = false
        it.isManaged = false
      }
    coordinator.applyReadOnly()
    coordinator.syncTabFieldsFrom(content.items)
    // syncTabFieldsFrom only re-runs the chrome if the active tab actually changed - force it
    coordinator.applyTabChrome(coordinator.operationTabProperty.value)
  }

  private fun setupForm() {
    formDriver = FormDriver.builder(
      okButton,
      cancelButton,
      transactionFactory,
      dbService.sessionProperty,
    )
      .idField(idTextField)
      .field(
        "date",
        dateEditPicker,
        dateEditPicker.valueProperty(),
        { it?.content?.date?.toLocalDate() ?: LocalDate.now() },
        { date = it },
      ) {
        withMethod { if (dateEditPicker.value == null) it.error("Укажите дату") }.immediateClear()
      }
      .field(
        "description",
        descriptionEditField,
        descriptionEditField.textProperty(),
        { it?.content?.description ?: "" },
        { description = it },
      )
      .field(
        "flag",
        flagCheckbox,
        flagCheckbox.selectedProperty(),
        { it?.content?.flag ?: false },
        { flag = it },
      )
      .field(
        "deleted",
        deletedCheckbox,
        deletedCheckbox.selectedProperty(),
        { it?.content?.deleted ?: false },
        { deleted = it },
      )
      .field(
        // bound to operationContentPane, not itemsEditorBox: the mode/type switch buttons are
        // itemsEditorBox's siblings-in-spirit (viewModeBox/typeSwitchBox), and switching to
        // "Проводки" doesn't change the operation - it must stay clickable even when this field
        // is read-only (history view, or "Разрешить редактирование" off)
        "items",
        operationContentPane,
        itemsProperty,
        { it?.content?.items ?: emptyList() },
        { items = it },
      ) {
        withMethod { ctx -> itemsEditorController.validateItems().forEach { ctx.error(it) } }.immediate()
      }
      .build()

    okButton.disableProperty().addListener { _, _, _ -> updateCopyButton() }
    copyButton.setOnAction { saveAndCopy() }
    formDriver.afterSave = { afterSave?.invoke(it.content) }

    // plain "Сохранить" on a freshly created operation: once it is saved, ask the master list to
    // select it. The filter runs before FormDriver's own handler, so we can see the NEW state.
    okButton.addEventFilter(ActionEvent.ACTION) {
      if (formDriver.state != FormState.NEW) return@addEventFilter
      Platform.runLater {
        if (formDriver.state == FormState.VIEW) formDriver.item?.uuid?.let { onSaved?.invoke(it) }
      }
    }

    // leaving a pending edit (row switch, filter / page change) asks the user instead of the
    // silent auto-save
    formDriver.confirmLeaveEdit = { askLeaveEdit() }

    // Cancel rebuilds the whole form from the master selection (or clears it), including the
    // structured operation tabs that FormDriver does not know about. Consume the event so
    // FormDriver's built-in "revert to VIEW/EMPTY" does not also run. Conflict mode keeps its
    // own cancelSink.
    cancelButton.addEventFilter(ActionEvent.ACTION) { e ->
      if (formDriver.cancelSink != null) return@addEventFilter
      if (formDriver.state != FormState.EDIT && formDriver.state != FormState.NEW) return@addEventFilter
      e.consume()
      revertFormToSelection()
    }
  }

  // called after the transaction is saved to the DB
  var afterSave: ((TransactionContent) -> Unit)? = null

  // callback to read the currently selected master row (null when nothing is selected)
  var masterSelection: (() -> TransactionObservable?)? = null

  private val leaveSaveButton = ButtonType("Сохранить", ButtonBar.ButtonData.YES)
  private val leaveDiscardButton = ButtonType("Отменить изменения", ButtonBar.ButtonData.NO)

  // asked when navigating away from an unsaved operation; dismissing the dialog counts as "save"
  // (safe: if it does not validate, the navigation is aborted and nothing is lost)
  private fun askLeaveEdit(): FormDriver.LeaveEditChoice {
    val alert = Alert(
      Alert.AlertType.CONFIRMATION,
      "В операции есть несохранённые изменения.",
      leaveSaveButton, leaveDiscardButton,
    )
    alert.title = "Несохранённые изменения"
    alert.headerText = null
    if (::stage.isInitialized) alert.initOwner(stage)
    return if (alert.showAndWait().orElse(null) == leaveDiscardButton) FormDriver.LeaveEditChoice.DISCARD
    else FormDriver.LeaveEditChoice.SAVE
  }

  private fun revertFormToSelection() {
    val selected = masterSelection?.invoke()
    formDriver.revertTo(selected)
    coordinator.syncTabFieldsFrom(selected?.content?.items ?: emptyList())
    updateEventInfo(selected)
    updateCopyButton()
  }

  private fun updateCopyButton() {
    val state = formDriver.state
    copyButton.isDisable = state == FormState.EMPTY
    val modified = state == FormState.EDIT || state == FormState.NEW
    copyButton.text = if (modified) "Сохранить и скопировать" else "Скопировать"
    refreshDeleteButtonDisabled()
  }

  private fun refreshDeleteButtonDisabled() {
    deleteButton.isDisable = formDriver.state == FormState.EMPTY || !editingAllowed
  }

  // asks the master list to refresh and move its selection onto the saved transaction. Called
  // synchronously by "save and copy" (before the form switches to the NEW copy, when the async
  // DB-change refresh would be skipped) and, deferred, after a plain save of a new operation.
  var onSaved: ((savedUuid: Uuid) -> Unit)? = null

  /**
   * Optionally saves the current transaction (if it was modified), then, if there were no errors,
   * starts a new unsaved transaction pre-filled as a copy of the current one.
   */
  private fun saveAndCopy() {
    val state = formDriver.state
    if (state == FormState.EMPTY) return
    val saved = state == FormState.EDIT || state == FormState.NEW
    if (saved) {
      okButton.fire()
      if (formDriver.state != FormState.VIEW) return // save failed (validation) - do not copy
    }
    // capture the source before refreshing the master list: the refresh reselects a row there,
    // which would pull formDriver.item off the just-saved transaction
    val source = formDriver.item?.content ?: return
    if (saved) formDriver.item?.uuid?.let { onSaved?.invoke(it) }
    if (!formDriver.newItem()) return
    dateEditPicker.value = source.date.toLocalDate()
    descriptionEditField.text = source.description
    flagCheckbox.isSelected = source.flag
    deletedCheckbox.isSelected = source.deleted
    itemsProperty.set(source.items.toList())
    coordinator.syncTabFieldsFrom(source.items.toList())
    updateEventInfo(null)
    updateCopyButton()
  }

  // modifiedAt/modifiedBy come straight from the loaded transaction (see TransactionObservable) -
  // no separate event-table query needed
  private fun updateEventInfo(tx: TransactionObservable?) {
    if (conflictMode) return
    changedAtLabel.text = tx?.modifiedAt?.formatDateTime() ?: ""
    creatorLabel.text = tx?.modifiedBy ?: ""
    // a NEW, unsaved operation has no history yet
    historyLink.isDisable = tx == null
    historyLink.setOnAction {
      tx?.let { history.show(it.uuid, ObjectKind.TRANSACTION, "История операции") }
    }
  }
}
