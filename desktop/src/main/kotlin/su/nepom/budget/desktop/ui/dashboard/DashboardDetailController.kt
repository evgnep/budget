package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.beans.property.SimpleObjectProperty
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.CheckBox
import javafx.scene.control.ContextMenu
import javafx.scene.control.ListView
import javafx.scene.control.MenuItem
import javafx.scene.control.ScrollPane
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.TextField
import javafx.scene.input.ClipboardContent
import javafx.scene.input.TransferMode
import javafx.scene.layout.FlowPane
import javafx.scene.layout.VBox
import javafx.stage.Stage
import su.nepom.budget.desktop.model.DashboardObservable
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.FormDriver
import su.nepom.budget.desktop.util.fx.FxmlService
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.event.AccountsRestWidget
import su.nepom.budget.event.Widget
import su.nepom.budget.model.Place
import java.net.URL
import java.util.*

@Suppress("unused")
class DashboardDetailController @Inject constructor(
    private val dbService: DbService,
    private val fxmlService: FxmlService,
    private val widgetEditor: WidgetEditor,
) : Controller, Initializable, StageAwareController {

    private val factory = DashboardObservable.Factory()

    private lateinit var stage: Stage

    @FXML private lateinit var idTextField: TextField
    @FXML private lateinit var ownerTextField: TextField
    @FXML private lateinit var nameTextField: TextField
    @FXML private lateinit var orderNoField: TextField
    @FXML private lateinit var showEverywhereCheckbox: CheckBox
    @FXML private lateinit var hiddenCheckbox: CheckBox

    @FXML private lateinit var showAtPlacesListView: ListView<String>
    @FXML private lateinit var showAtPlacesInputField: TextField
    @FXML private lateinit var showAtPlacesAddButton: Button
    @FXML private lateinit var showAtPlacesRemoveButton: Button

    @FXML private lateinit var hideAtPlacesListView: ListView<String>
    @FXML private lateinit var hideAtPlacesInputField: TextField
    @FXML private lateinit var hideAtPlacesAddButton: Button
    @FXML private lateinit var hideAtPlacesRemoveButton: Button

    @FXML private lateinit var widgetsScrollPane: ScrollPane
    @FXML private lateinit var widgetsBox: FlowPane

    @FXML private lateinit var cancelButton: Button
    @FXML private lateinit var okButton: Button

    private val showAtPlacesProperty = SimpleObjectProperty<List<String>>(this, "showAtPlaces", emptyList())
    private val hideAtPlacesProperty = SimpleObjectProperty<List<String>>(this, "hideAtPlaces", emptyList())

    // wraps the widgets list with no equals()/hashCode() override (identity equality), so
    // ObjectProperty.set() always fires a change - otherwise two equal lists (e.g. emptyList()
    // to emptyList() for a freshly created dashboard) would be treated as "no change" and the
    // widgets ScrollPane would never get populated.
    private class WidgetsHolder(val widgets: List<Widget>)

    private val widgetsProperty = SimpleObjectProperty<WidgetsHolder>(this, "widgets", WidgetsHolder(emptyList()))

    lateinit var formDriver: FormDriver<*, DashboardObservable>
        private set

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        setupPlacesEditor(showAtPlacesListView, showAtPlacesInputField, showAtPlacesAddButton, showAtPlacesRemoveButton, showAtPlacesProperty)
        setupPlacesEditor(hideAtPlacesListView, hideAtPlacesInputField, hideAtPlacesAddButton, hideAtPlacesRemoveButton, hideAtPlacesProperty)
        widgetsProperty.addListener { _, _, holder -> populateWidgets(holder?.widgets ?: emptyList()) }

        formDriver = FormDriver.builder(okButton, cancelButton, factory, dbService.sessionProperty)
            .idField(idTextField)
            .field(
                "owner",
                ownerTextField,
                ownerTextField.textProperty(),
                { it?.content?.owner ?: "" },
                {},
                alwaysDisabled = true,
            )
            .field(
                "name",
                nameTextField,
                nameTextField.textProperty(),
                { it?.content?.name ?: "" },
                { name = it }) {
                withMethod {
                    if (nameTextField.text.isBlank()) it.error("Название не должно быть пустым")
                }.immediateClear()
            }
            .field(
                "order",
                orderNoField,
                orderNoField.textProperty(),
                { (it?.content?.order ?: 0).toString() },
                { order = it.trim().toIntOrNull() ?: 0 }) {
                withMethod {
                    if (orderNoField.text.trim().toIntOrNull() == null) {
                        it.error("Порядок должен быть целым числом")
                    }
                }.immediateClear()
            }
            .field(
                "showEverywhere",
                showEverywhereCheckbox,
                showEverywhereCheckbox.selectedProperty(),
                { it?.content?.showEverywhere ?: false },
                { showEverywhere = it })
            .field(
                "showAtPlaces",
                showAtPlacesListView,
                showAtPlacesProperty,
                { it?.content?.showAtPlaces?.map { place -> place.code } ?: emptyList() },
                { showAtPlaces = it.map { code -> Place(code) } })
            .field(
                "hideAtPlaces",
                hideAtPlacesListView,
                hideAtPlacesProperty,
                { it?.content?.hideAtPlaces?.map { place -> place.code } ?: emptyList() },
                { hideAtPlaces = it.map { code -> Place(code) } })
            .field(
                "hidden",
                hiddenCheckbox,
                hiddenCheckbox.selectedProperty(),
                { it?.content?.isHidden ?: false },
                { hidden = it })
            .field(
                "widgets",
                widgetsScrollPane,
                widgetsProperty,
                { WidgetsHolder(it?.content?.widgets ?: emptyList()) },
                { widgets = it.widgets })
            .build()
    }

    override fun initialize(stage: Stage) {
        this.stage = stage
    }

    // --- showAtPlaces / hideAtPlaces: free-text list editors (Place is just a string code) ---

    private fun setupPlacesEditor(
        listView: ListView<String>,
        inputField: TextField,
        addButton: Button,
        removeButton: Button,
        property: SimpleObjectProperty<List<String>>,
    ) {
        property.addListener { _, _, value ->
            val wanted = value ?: emptyList()
            if (listView.items.toList() != wanted) listView.items.setAll(wanted)
        }
        addButton.setOnAction {
            val text = inputField.text.trim()
            if (text.isNotEmpty() && text !in listView.items) {
                listView.items.add(text)
                property.set(listView.items.toList())
            }
            inputField.clear()
        }
        removeButton.setOnAction {
            val selected = listView.selectionModel.selectedItem ?: return@setOnAction
            listView.items.remove(selected)
            property.set(listView.items.toList())
        }
        inputField.setOnAction { addButton.fire() }
    }

    // --- widgets: interactive editor, staged in widgetsProperty until the form is saved ---

    // widget cards are rebuilt from scratch on every widgetsProperty change - the previous batch
    // of AccountsRestWidgetController instances has to be disposed explicitly (they subscribe to
    // DB changes via weakListeners), otherwise their subscriptions leak until GC collects the
    // controller, which races with EventsNotifier delivering events to an already-dead listener.
    private val widgetCardDisposables = mutableListOf<Disposable>()

    private fun populateWidgets(widgets: List<Widget>) {
        widgetCardDisposables.forEach { it.dispose() }
        widgetCardDisposables.clear()
        val cards = widgets.mapIndexed { index, widget -> buildWidgetCard(index, widget, widgets.size) }
        widgetsBox.children.setAll(cards + buildCreateCard())
    }

    private fun buildWidgetCard(index: Int, widget: Widget, total: Int): Node {
        lateinit var widgetController: AccountsRestWidgetController
        val node: Node = fxmlService.load("dashboard/accountsRestWidget.fxml", stage, null) { controller ->
            widgetController = controller as AccountsRestWidgetController
            widgetController.isEditMode = true
            if (widget is AccountsRestWidget) widgetController.setWidget(widget)
        }
        widgetCardDisposables.add(widgetController)
        node.setOnContextMenuRequested { event ->
            buildContextMenu(index, total).show(node, event.screenX, event.screenY)
        }
        setupDrag(node, index)
        return node
    }

    private fun buildCreateCard(): Node =
        VBox(Button("Создать").apply { setOnAction { createWidget() } }).apply {
            styleClass.add("widget-create-card")
            alignment = Pos.CENTER
            prefHeight = 120.0
            prefWidth = 160.0
        }

    private fun buildContextMenu(index: Int, total: Int): ContextMenu {
        val editItem = MenuItem("Редактировать").apply { setOnAction { editWidget(index) } }
        val removeItem = MenuItem("Удалить").apply { setOnAction { removeWidget(index) } }
        val backItem = MenuItem("Назад").apply { isDisable = index == 0; setOnAction { swapWidgets(index, index - 1) } }
        val forwardItem = MenuItem("Вперёд").apply { isDisable = index == total - 1; setOnAction { swapWidgets(index, index + 1) } }
        val firstItem = MenuItem("Сделать первым").apply { isDisable = index == 0; setOnAction { moveWidget(index, 0) } }
        val lastItem = MenuItem("Сделать последним").apply { isDisable = index == total - 1; setOnAction { moveWidget(index, total - 1) } }
        return ContextMenu(editItem, removeItem, SeparatorMenuItem(), backItem, forwardItem, firstItem, lastItem)
    }

    private fun setupDrag(node: Node, index: Int) {
        node.setOnDragDetected { event ->
            val db = node.startDragAndDrop(TransferMode.MOVE)
            db.setContent(ClipboardContent().apply { putString(index.toString()) })
            event.consume()
        }
        node.setOnDragOver { event ->
            if (event.gestureSource !== node && event.dragboard.hasString()) {
                event.acceptTransferModes(TransferMode.MOVE)
            }
            event.consume()
        }
        node.setOnDragDropped { event ->
            val fromIndex = event.dragboard.takeIf { it.hasString() }?.string?.toIntOrNull()
            if (fromIndex != null) moveWidget(fromIndex, index)
            event.isDropCompleted = fromIndex != null
            event.consume()
        }
    }

    private fun currentWidgets(): List<Widget> = widgetsProperty.value?.widgets ?: emptyList()

    private fun createWidget() {
        val result = widgetEditor.edit(stage, null) ?: return
        widgetsProperty.set(WidgetsHolder(currentWidgets() + result))
    }

    private fun editWidget(index: Int) {
        val current = currentWidgets()
        val widget = current.getOrNull(index) ?: return
        val result = widgetEditor.edit(stage, widget) ?: return
        widgetsProperty.set(WidgetsHolder(current.toMutableList().also { it[index] = result }))
    }

    private fun removeWidget(index: Int) {
        val current = currentWidgets()
        if (index !in current.indices) return
        widgetsProperty.set(WidgetsHolder(current.toMutableList().also { it.removeAt(index) }))
    }

    private fun swapWidgets(i: Int, j: Int) {
        val current = currentWidgets()
        if (i !in current.indices || j !in current.indices) return
        widgetsProperty.set(WidgetsHolder(current.toMutableList().also { list ->
            val tmp = list[i]
            list[i] = list[j]
            list[j] = tmp
        }))
    }

    private fun moveWidget(from: Int, to: Int) {
        val current = currentWidgets()
        if (from !in current.indices || to !in current.indices || from == to) return
        widgetsProperty.set(WidgetsHolder(current.toMutableList().also { list ->
            val item = list.removeAt(from)
            list.add(to, item)
        }))
    }
}
