package su.nepom.budget.desktop.ui.taggroup

import jakarta.inject.Inject
import javafx.application.Platform
import javafx.beans.property.ReadOnlyStringWrapper
import javafx.collections.FXCollections
import javafx.collections.ListChangeListener
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.scene.control.CheckBox
import javafx.scene.control.ComboBox
import javafx.scene.control.Dialog
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.ListView
import javafx.scene.control.SelectionMode
import javafx.scene.control.SplitPane
import javafx.scene.control.TableColumn
import javafx.scene.control.TableView
import javafx.scene.control.TextField
import javafx.scene.control.TextInputDialog
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import javafx.scene.layout.VBox
import javafx.stage.Stage
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.service.TagGroupService
import su.nepom.budget.desktop.ui.filter.TagGroupFilterWidget
import su.nepom.budget.desktop.ui.transaction.AccountPicker
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.event.TagGroupValueFilter
import su.nepom.budget.event.tagGroupDao
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.TagGroupDraft
import su.nepom.budget.utils.TagGroupPlan
import su.nepom.budget.utils.saveTagGroupPlan
import su.nepom.budget.utils.sharedTagError
import java.net.URL
import java.util.ResourceBundle

/**
 * Window of tag groups, see docs/tag-groups.md. All not saved changes are in [draft], the UI only calls
 * its operations and paints from it.
 */
@Suppress("unused")
class TagGroupsController @Inject constructor(
    private val tagGroupService: TagGroupService,
    private val accountService: AccountService,
    private val dbService: DbService,
    private val accountPicker: AccountPicker,
    private val localSettingsService: LocalSettingsService,
) : Controller, Initializable, StageAwareController {

    private companion object {
        const val NAME = "tagGroups"
        const val MAX_NAMES_IN_CONFIRMATION = 20
        const val NOT_SPECIFIED = "не указан"
        const val TWO_VALUES = "два значения"
    }

    private sealed interface Row {
        data class OfValue(val value: TagGroupDraft.Value) : Row
        data object NotSpecified : Row
        data object TwoValues : Row
    }

    private lateinit var stage: Stage
    private var draft: TagGroupDraft? = null
    private var updating = 0
    private var nextSelection: Row? = null
    private val counts = mutableMapOf<Row, Int>()
    private val kindBoxes = linkedMapOf<AccountKind, CheckBox>()

    @FXML private lateinit var tagGroupsSplitter: SplitPane
    @FXML private lateinit var groupsListView: ListView<TagGroupContent>
    @FXML private lateinit var addGroupButton: Button
    @FXML private lateinit var deleteGroupButton: Button
    @FXML private lateinit var groupUpButton: Button
    @FXML private lateinit var groupDownButton: Button
    @FXML private lateinit var groupNameTextField: TextField
    @FXML private lateinit var accountKindsBox: VBox

    @FXML private lateinit var valuesListView: ListView<Row>
    @FXML private lateinit var addValueButton: Button
    @FXML private lateinit var renameValueButton: Button
    @FXML private lateinit var deleteValueButton: Button
    @FXML private lateinit var valueUpButton: Button
    @FXML private lateinit var valueDownButton: Button

    @FXML private lateinit var showHiddenCheckbox: CheckBox
    @FXML private lateinit var accountsTableView: TableView<AccountObservable>
    @FXML private lateinit var nameColumn: TableColumn<AccountObservable, String>
    @FXML private lateinit var ownerColumn: TableColumn<AccountObservable, String>
    @FXML private lateinit var currencyColumn: TableColumn<AccountObservable, String>
    @FXML private lateinit var wasColumn: TableColumn<AccountObservable, String>
    @FXML private lateinit var addAccountButton: Button
    @FXML private lateinit var removeAccountButton: Button

    @FXML private lateinit var summaryLabel: Label
    @FXML private lateinit var cancelButton: Button
    @FXML private lateinit var saveButton: Button

    private val session get() = dbService.session

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        initGroupsColumn()
        initValuesColumn()
        initAccountsColumn()

        tagGroupService.groups.addListener(ListChangeListener { onGroupsChanged() })
        accountService.accounts.addListener(ListChangeListener { refreshAll() })

        draft = savedGroups().firstOrNull()?.let { TagGroupDraft(it) }
        refreshAll()
    }

    override fun initialize(stage: Stage) {
        this.stage = stage
        localSettingsService.bindSplitPane(stage, NAME, tagGroupsSplitter)
    }

    private fun initGroupsColumn() {
        groupsListView.selectionModel.selectionMode = SelectionMode.SINGLE
        groupsListView.setCellFactory {
            object : ListCell<TagGroupContent>() {
                override fun updateItem(item: TagGroupContent?, empty: Boolean) {
                    super.updateItem(item, empty)
                    text = if (empty || item == null) null else {
                        val shown = displayed(item)
                        "${shown.name.ifBlank { "Новая группа" }} (${shown.tags.size})"
                    }
                }
            }
        }
        groupsListView.selectionModel.selectedItemProperty().addListener { _, _, item ->
            if (updating == 0 && item != null) Platform.runLater { switchGroup(groupsListView.selectionModel.selectedItem) }
        }

        AccountKind.entries.forEach { kind ->
            val box = CheckBox(kind.label)
            box.selectedProperty().addListener { _, _, _ -> if (updating == 0) onKindsChanged() }
            kindBoxes[kind] = box
            accountKindsBox.children.add(box)
        }
        groupNameTextField.textProperty().addListener { _, _, text ->
            if (updating == 0) {
                draft?.name = text
                groupsListView.refresh()
                refreshSummary()
            }
        }

        addGroupButton.setOnAction { addGroup() }
        deleteGroupButton.setOnAction { deleteGroup() }
        groupUpButton.setOnAction { moveGroup(-1) }
        groupDownButton.setOnAction { moveGroup(1) }
        cancelButton.setOnAction { cancelChanges() }
        saveButton.setOnAction { save() }
    }

    private fun initValuesColumn() {
        valuesListView.selectionModel.selectionMode = SelectionMode.SINGLE
        valuesListView.setCellFactory {
            object : ListCell<Row>() {
                override fun updateItem(item: Row?, empty: Boolean) {
                    super.updateItem(item, empty)
                    if (empty || item == null) {
                        graphic = null
                        text = null
                        return
                    }
                    val name = Label(rowTitle(item))
                    if (item == Row.TwoValues) name.style = "-fx-text-fill: #c62828;"
                    val spacer = Region().also { HBox.setHgrow(it, Priority.ALWAYS) }
                    graphic = HBox(5.0, name, spacer, Label((counts[item] ?: 0).toString()))
                }
            }
        }
        valuesListView.selectionModel.selectedItemProperty().addListener { _, _, _ ->
            if (updating == 0) {
                refreshAccounts()
                updateButtons()
            }
        }

        addValueButton.setOnAction { addValue() }
        renameValueButton.setOnAction { renameValue() }
        deleteValueButton.setOnAction { deleteValue() }
        valueUpButton.setOnAction { moveValue(-1) }
        valueDownButton.setOnAction { moveValue(1) }
    }

    private fun initAccountsColumn() {
        accountsTableView.selectionModel.selectionMode = SelectionMode.MULTIPLE
        accountsTableView.items = FXCollections.observableArrayList()
        nameColumn.setCellValueFactory { it.value.name }
        ownerColumn.setCellValueFactory { it.value.owner.map { owner -> owner ?: "" } }
        currencyColumn.setCellValueFactory { it.value.currencyName }
        wasColumn.setCellValueFactory { ReadOnlyStringWrapper(wasText(it.value.content)) }
        accountsTableView.selectionModel.selectedItems.addListener(ListChangeListener { updateButtons() })
        showHiddenCheckbox.selectedProperty().addListener { _, _, _ ->
            refreshRows()
            refreshAccounts()
        }

        addAccountButton.setOnAction { addAccounts() }
        removeAccountButton.setOnAction { removeAccounts() }
    }

    // ---- model helpers

    private fun accountContents(): List<AccountContent> = accountService.accounts.map { it.content }

    private fun groupContents(): List<TagGroupContent> = tagGroupService.groups.map { it.content }

    private fun savedGroups(): List<TagGroupContent> =
        groupContents().filter { !it.isHidden }.sortedWith(compareBy({ it.orderNo }, { it.name }))

    private fun plan(): TagGroupPlan? = draft?.plan(accountContents(), groupContents())

    private fun hasChanges(): Boolean = plan()?.isEmpty == false

    private fun displayed(item: TagGroupContent): TagGroupContent {
        val d = draft
        return if (d != null && d.group().id == item.id) d.group() else item
    }

    private fun selectedRow(): Row? = valuesListView.selectionModel.selectedItem

    private fun rowTitle(row: Row): String = when (row) {
        is Row.OfValue -> {
            val others = row.value.origin?.let { origin ->
                groupContents().filter { !it.isHidden && it.id != draft?.group()?.id && origin in it.tags }
            }.orEmpty()
            row.value.name +
                (if (row.value.isRenamed) " (было ${row.value.origin})" else "") +
                (if (others.isNotEmpty()) " (также в: ${others.joinToString { it.name }})" else "")
        }
        Row.NotSpecified -> NOT_SPECIFIED
        Row.TwoValues -> TWO_VALUES
    }

    private fun visibleAccounts(): List<AccountObservable> =
        accountService.accounts.filter { showHiddenCheckbox.isSelected || !it.content.hidden }

    private fun belongs(row: Row, account: AccountContent): Boolean {
        val d = draft ?: return false
        if (!d.appliesTo(account)) return false
        val values = d.valuesOf(account)
        return when (row) {
            is Row.OfValue -> row.value in values
            Row.NotSpecified -> values.isEmpty()
            Row.TwoValues -> values.size > 1
        }
    }

    private fun wasText(account: AccountContent): String {
        val d = draft ?: return ""
        val original = d.original ?: return ""
        if (!d.appliesTo(account)) return ""
        val before = original.valueOf(account)
        val now = d.valuesOf(account).firstOrNull()?.name
        return if (before == now) "" else before ?: NOT_SPECIFIED
    }

    private fun changesText(plan: TagGroupPlan): String {
        if (plan.accounts.isEmpty()) return ""
        val parts = listOf(
            "переименование" to plan.accounts.count { it.renamed },
            "удаление тега" to plan.accounts.count { it.removed },
            "перенос" to plan.accounts.count { it.assigned },
        ).filter { it.second > 0 }.joinToString(", ") { "${it.first} (${it.second})" }
        return "Будет изменено ${plan.accounts.size} ${accountsWord(plan.accounts.size)}: $parts"
    }

    private fun accountsWord(n: Int): String = when {
        n % 100 in 11..19 -> "счетов"
        n % 10 == 1 -> "счёт"
        n % 10 in 2..4 -> "счёта"
        else -> "счетов"
    }

    private inline fun quietly(block: () -> Unit) {
        updating++
        try {
            block()
        } finally {
            updating--
        }
    }

    private fun alert(type: Alert.AlertType, text: String, vararg buttons: ButtonType): ButtonType? =
        Alert(type, text, *buttons).apply { if (::stage.isInitialized) initOwner(stage) }
            .showAndWait().orElse(null)

    /** Runs a draft operation: its message for the user is shown, the screen is repainted from the draft. */
    private fun op(block: () -> Unit) {
        try {
            block()
        } catch (e: IllegalArgumentException) {
            alert(Alert.AlertType.ERROR, e.message ?: "Ошибка", ButtonType.OK)
        }
        refreshAll()
    }

    // ---- repaint

    private fun refreshAll() {
        refreshGroups()
        refreshProps()
        refreshRows()
        refreshAccounts()
    }

    private fun refreshGroups() {
        val d = draft
        val items = savedGroups().toMutableList()
        if (d != null && !d.isHidden) {
            val own = d.group()
            if (items.none { it.id == own.id }) items += own
        }
        quietly {
            groupsListView.items = FXCollections.observableArrayList(items)
            val index = items.indexOfFirst { it.id == d?.group()?.id }
            if (index >= 0) groupsListView.selectionModel.select(index) else groupsListView.selectionModel.clearSelection()
        }
    }

    private fun refreshProps() {
        val d = draft
        quietly {
            val name = d?.name ?: ""
            if (groupNameTextField.text != name) groupNameTextField.text = name
            kindBoxes.forEach { (kind, box) -> box.isSelected = d != null && kind in d.accountKinds }
        }
    }

    private fun refreshRows() {
        val d = draft
        val previous = nextSelection ?: selectedRow()
        val previousIndex = valuesListView.selectionModel.selectedIndex
        nextSelection = null

        val rows = mutableListOf<Row>()
        counts.clear()
        if (d != null) {
            val accounts = visibleAccounts().map { it.content }.filter { d.appliesTo(it) }
            val valuesOfAccounts = accounts.map { d.valuesOf(it) }
            d.values.forEach { value ->
                val row = Row.OfValue(value)
                rows += row
                counts[row] = valuesOfAccounts.count { value in it }
            }
            rows += Row.NotSpecified
            counts[Row.NotSpecified] = valuesOfAccounts.count { it.isEmpty() }
            val two = valuesOfAccounts.count { it.size > 1 }
            if (two > 0) {
                rows += Row.TwoValues
                counts[Row.TwoValues] = two
            }
        }
        quietly {
            valuesListView.items = FXCollections.observableArrayList(rows)
            if (rows.isNotEmpty()) {
                val index = rows.indexOf(previous).takeIf { it >= 0 } ?: previousIndex.coerceIn(0, rows.size - 1)
                valuesListView.selectionModel.select(index)
            }
        }
    }

    private fun refreshAccounts() {
        val row = selectedRow()
        val items = if (row == null) emptyList() else
            visibleAccounts().filter { belongs(row, it.content) }.sortedBy { it.content.name }
        accountsTableView.items.setAll(items)
        accountsTableView.refresh()
        refreshSummary()
    }

    private fun refreshSummary() {
        val plan = plan()
        summaryLabel.text = if (plan == null) "" else
            listOf(changesText(plan), if (plan.isEmpty) "" else "Есть несохранённые изменения")
                .filter { it.isNotEmpty() }.joinToString("\n")
        saveButton.isDisable = plan == null || plan.isEmpty
        cancelButton.isDisable = plan == null || plan.isEmpty
        updateButtons()
    }

    private fun updateButtons() {
        val noGroup = draft == null
        val valueRow = selectedRow() is Row.OfValue
        deleteGroupButton.isDisable = noGroup
        groupUpButton.isDisable = noGroup
        groupDownButton.isDisable = noGroup
        groupNameTextField.isDisable = noGroup
        accountKindsBox.isDisable = noGroup
        addValueButton.isDisable = noGroup
        renameValueButton.isDisable = !valueRow
        deleteValueButton.isDisable = !valueRow
        valueUpButton.isDisable = !valueRow
        valueDownButton.isDisable = !valueRow
        addAccountButton.isDisable = !valueRow
        removeAccountButton.isDisable = !valueRow || accountsTableView.selectionModel.selectedItems.isEmpty()
    }

    // ---- groups

    private fun onGroupsChanged() {
        val d = draft
        if (d == null) {
            draft = savedGroups().firstOrNull()?.let { TagGroupDraft(it) }
        } else if (d.original != null && !hasChanges()) {
            val id = d.group().id
            val fresh = tagGroupService.groups[id]?.content
            if (fresh == null || fresh.isHidden) {
                draft = nextDraftAfter(id)
            } else if (fresh != d.original) {
                draft = TagGroupDraft(fresh)
            }
        }
        refreshAll()
    }

    private fun nextDraftAfter(id: Uuid): TagGroupDraft? {
        val list = savedGroups()
        val index = list.indexOfFirst { it.id == id }
        val others = list.filter { it.id != id }
        return others.getOrNull(index.coerceAtLeast(0).coerceAtMost(others.size - 1))?.let { TagGroupDraft(it) }
    }

    private fun switchGroup(item: TagGroupContent?) {
        if (item == null || item.id == draft?.group()?.id) return
        if (!confirmLeave()) {
            refreshGroups()
            return
        }
        draft = TagGroupDraft(tagGroupService.groups[item.id]?.content ?: item)
        nextSelection = null
        refreshAll()
    }

    private fun onKindsChanged() {
        val d = draft ?: return
        d.accountKinds = kindBoxes.filterValues { it.isSelected }.keys
        refreshRows()
        refreshAccounts()
    }

    private fun addGroup() {
        if (!confirmLeave()) return
        val order = (groupContents().maxOfOrNull { it.orderNo } ?: -1) + 1
        draft = TagGroupDraft(null).also { it.orderNo = order }
        refreshAll()
        groupNameTextField.requestFocus()
    }

    private fun deleteGroup() {
        val d = draft ?: return
        val original = d.original
        var text = "Удалить группу \"${d.name.ifBlank { "Новая группа" }}\"? Её значения станут тегами без группы."
        if (original != null && hasChanges()) text += "\nНесохранённые изменения будут потеряны."
        if (alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL) != ButtonType.OK) return
        val id = d.group().id
        if (original != null) {
            val hidden = TagGroupDraft(original).also { it.isHidden = true }
            val plan = hidden.plan(accountContents(), groupContents())
            if (!savePlan(plan)) return
        }
        draft = nextDraftAfter(id)
        refreshAll()
    }

    private fun moveGroup(delta: Int) {
        val d = draft ?: return
        if (hasChanges()) {
            alert(Alert.AlertType.INFORMATION, "Сначала сохраните или отмените изменения", ButtonType.OK)
            return
        }
        val session = session ?: return
        val list = savedGroups()
        val from = list.indexOfFirst { it.id == d.group().id }
        val to = from + delta
        if (from < 0 || to !in list.indices) return
        val a = list[from]
        val b = list[to]
        val changed = if (a.orderNo != b.orderNo) {
            listOf(a.copy(orderNo = b.orderNo), b.copy(orderNo = a.orderNo))
        } else {
            // the same numbers: the order is by name, so number all groups
            val reordered = list.toMutableList().also { it[from] = b; it[to] = a }
            reordered.mapIndexed { index, group -> group.copy(orderNo = index) }.filter { new ->
                list.first { it.id == new.id }.orderNo != new.orderNo
            }
        }
        runAndShowError {
            session.inTransaction { changed.forEach { session.tagGroupDao.save(it) } }
        }
    }

    private fun cancelChanges() {
        val d = draft ?: return
        val id = d.group().id
        val fresh = tagGroupService.groups[id]?.content ?: d.original
        draft = if (fresh != null && !fresh.isHidden) TagGroupDraft(fresh) else nextDraftAfter(id)
        refreshAll()
    }

    // ---- saving

    /** Asks about unsaved changes before the app is closed. True if it can be closed. */
    fun canClose(): Boolean = confirmLeave()

    /** True if the current group can be left: it has no changes, they are saved or not needed. */
    private fun confirmLeave(): Boolean {
        if (!hasChanges()) return true
        val yes = ButtonType("Да", ButtonBar.ButtonData.YES)
        val no = ButtonType("Нет", ButtonBar.ButtonData.NO)
        val cancel = ButtonType("Отмена", ButtonBar.ButtonData.CANCEL_CLOSE)
        return when (alert(Alert.AlertType.CONFIRMATION, "Есть несохранённые изменения. Сохранить?", yes, no, cancel)) {
            yes -> save()
            no -> true
            else -> false
        }
    }

    private fun save(): Boolean {
        val plan = plan() ?: return true
        if (plan.isEmpty) return true
        if (!savePlan(plan)) return false
        draft = TagGroupDraft(plan.group)
        refreshAll()
        return true
    }

    /** Checks and saves the plan, shows problems. True if saved. */
    private fun savePlan(plan: TagGroupPlan): Boolean {
        if (plan.errors.isNotEmpty()) {
            alert(Alert.AlertType.ERROR, plan.errors.joinToString("\n"), ButtonType.OK)
            return false
        }
        if (plan.accounts.isNotEmpty()) {
            val names = plan.accounts.map { it.before.name }
            val shown = names.take(MAX_NAMES_IN_CONFIRMATION).joinToString("\n")
            val more = if (names.size > MAX_NAMES_IN_CONFIRMATION) "\nи ещё ${names.size - MAX_NAMES_IN_CONFIRMATION}" else ""
            val text = changesText(plan) + "\n\n" + shown + more + "\n\nСохранить?"
            if (alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL) != ButtonType.OK) return false
        }
        val session = session ?: return false
        return runAndShowError { session.saveTagGroupPlan(plan) }.isSuccess
    }

    // ---- values

    private fun addValue() {
        val d = draft ?: return
        val candidates = accountService.tags.filter { d.value(it) == null }
        val combo = ComboBox(FXCollections.observableArrayList(candidates)).apply {
            isEditable = true
            prefWidth = 300.0
        }
        val dialog = Dialog<String>().apply {
            initOwner(stage)
            title = "Новое значение"
            headerText = "Выберите тег или введите новое название"
            dialogPane.content = combo
            dialogPane.buttonTypes.addAll(ButtonType.OK, ButtonType.CANCEL)
            setResultConverter { if (it == ButtonType.OK) combo.editor.text else null }
        }
        val name = dialog.showAndWait().orElse(null) ?: return
        op { nextSelection = Row.OfValue(d.addValue(name)) }
    }

    private fun renameValue() {
        val d = draft ?: return
        val value = (selectedRow() as? Row.OfValue)?.value ?: return
        val shared = value.origin?.let { origin -> d.otherGroupWith(origin, groupContents()) }
        if (shared != null) {
            alert(Alert.AlertType.INFORMATION, sharedTagError(value.origin!!, shared, "переименовать"))
            return
        }
        val dialog = TextInputDialog(value.name).apply {
            initOwner(stage)
            title = "Переименование"
            headerText = null
            contentText = "Новое название"
        }
        val name = dialog.showAndWait().orElse(null)?.trim() ?: return
        if (name != value.name && d.value(name) == null && name in accountService.tags) {
            val text = "Тег \"$name\" уже есть у счетов. Они получат это значение. Продолжить?"
            if (alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL) != ButtonType.OK) return
        }
        op { d.renameValue(value, name) }
    }

    private fun deleteValue() {
        val d = draft ?: return
        val value = (selectedRow() as? Row.OfValue)?.value ?: return
        val origin = value.origin
        val used = origin != null && accountService.accounts.any { origin in it.content.tags }
        if (!used) {
            op { d.removeValue(value, removeFromAccounts = true) }
            return
        }
        val remove = ButtonType("Убрать тег со счетов", ButtonBar.ButtonData.YES)
        val keep = ButtonType("Оставить как тег без группы", ButtonBar.ButtonData.NO)
        val cancel = ButtonType("Отмена", ButtonBar.ButtonData.CANCEL_CLOSE)
        val shared = d.otherGroupWith(origin!!, groupContents())
        val answer = if (shared == null) {
            alert(Alert.AlertType.CONFIRMATION, "Тег \"$origin\" есть у счетов. Что с ним сделать?", remove, keep, cancel)
        } else {
            val text = "Тег \"$origin\" есть у счетов и в группе \"${shared.name}\", он останется на счетах. Удалить значение?"
            if (alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL) == ButtonType.OK) keep else cancel
        }
        when (answer) {
            remove -> op { d.removeValue(value, removeFromAccounts = true) }
            keep -> op { d.removeValue(value, removeFromAccounts = false) }
        }
    }

    private fun moveValue(delta: Int) {
        val d = draft ?: return
        val row = selectedRow() as? Row.OfValue ?: return
        op {
            d.moveValue(row.value, delta)
            nextSelection = row
        }
    }

    // ---- accounts

    private fun addAccounts() {
        val d = draft ?: return
        val value = (selectedRow() as? Row.OfValue)?.value ?: return
        // the filter of this group shows not saved values, and starts with accounts without a value
        val groupFilter = AccountPicker.GroupFilter(
            TagGroupFilterWidget.Source(d.group(), d::appliesTo) { account -> d.valuesOf(account).map { it.name } },
            TagGroupValueFilter.NotSpecified,
        )
        val picked = accountPicker.pick(
            stage, emptySet(), multi = true, kind = d.accountKinds.singleOrNull(), groupFilter = groupFilter
        ) ?: return
        val accounts = picked.mapNotNull { accountService.accounts[it.uuid]?.content }
        val (fit, skipped) = accounts.partition { d.appliesTo(it) }
        op { fit.forEach { d.assign(it.id, value) } }
        if (skipped.isNotEmpty()) {
            alert(
                Alert.AlertType.INFORMATION,
                "Группа не относится к виду этих счетов, они не добавлены:\n" + skipped.joinToString("\n") { it.name },
                ButtonType.OK
            )
        }
    }

    private fun removeAccounts() {
        val d = draft ?: return
        val value = (selectedRow() as? Row.OfValue)?.value ?: return
        val accounts = accountsTableView.selectionModel.selectedItems.map { it.content }
        // an account with two values keeps the other one
        op { accounts.forEach { account -> d.assign(account.id, d.valuesOf(account).firstOrNull { it !== value }) } }
    }
}
