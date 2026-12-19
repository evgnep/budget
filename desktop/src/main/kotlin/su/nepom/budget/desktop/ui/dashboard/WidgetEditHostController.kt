package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.collections.FXCollections
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.Node
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.ComboBox
import javafx.scene.layout.VBox
import javafx.stage.Stage
import javafx.util.StringConverter
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.FxmlService
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.event.AccountRevisionTasksWidget
import su.nepom.budget.event.AccountsRestWidget
import su.nepom.budget.event.CashFlowRemindersWidget
import su.nepom.budget.event.CurrencyRatesWidget
import su.nepom.budget.event.DepositsWidget
import su.nepom.budget.event.Widget
import java.net.URL
import java.util.*

/**
 * Hosts the "widget type" picker and swaps in the matching per-type edit form (implementing
 * [WidgetEditController]) into [typeContentBox]. Delegates validation/building the result to
 * that form via [WidgetEditController.getWidget].
 */
@Suppress("unused")
class WidgetEditHostController @Inject constructor(
    private val fxmlService: FxmlService,
) : Controller, Initializable, StageAwareController {

    enum class WidgetType(val label: String, val fxmlPath: String, val matches: (Widget) -> Boolean) {
        ACCOUNTS_REST(
            "Остатки по счетам",
            "dashboard/accountsRestWidgetEdit.fxml",
            { it is AccountsRestWidget },
        ),
        CURRENCIES_RATES(
            "Курс валют",
            "dashboard/currencyRatesWidgetEdit.fxml",
            { it is CurrencyRatesWidget },
        ),
        ACCOUNT_REVISION_TASKS(
            "Задачи по проверке счетов",
            "dashboard/accountRevisionTasksWidgetEdit.fxml",
            { it is AccountRevisionTasksWidget },
        ),
        DEPOSITS(
            "Вклады",
            "dashboard/depositsWidgetEdit.fxml",
            { it is DepositsWidget },
        ),
        CASH_FLOW_REMINDERS(
            "Напоминания потока",
            "dashboard/cashFlowRemindersWidgetEdit.fxml",
            { it is CashFlowRemindersWidget },
        ),
    }

    private lateinit var stage: Stage
    private var onDone: ((Widget?) -> Unit)? = null
    private var initialWidget: Widget? = null
    private var activeController: WidgetEditController? = null

    @FXML private lateinit var typeComboBox: ComboBox<WidgetType>
    @FXML private lateinit var typeContentBox: VBox
    @FXML private lateinit var okButton: Button
    @FXML private lateinit var cancelButton: Button

    private val typeConverter = object : StringConverter<WidgetType>() {
        override fun toString(type: WidgetType?) = type?.label ?: ""
        override fun fromString(string: String?): WidgetType? = null
    }

    // called by the FXMLLoader's controller factory, before @FXML fields are injected - see
    // FxmlService.load. The actual population of fields happens in initialize().
    fun configure(existing: Widget?, onDone: (Widget?) -> Unit) {
        this.onDone = onDone
        this.initialWidget = existing
    }

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        typeComboBox.items = FXCollections.observableArrayList(*WidgetType.entries.toTypedArray())
        typeComboBox.converter = typeConverter
        typeComboBox.isDisable = WidgetType.entries.size <= 1

        val initialWidget = this.initialWidget
        val initialType = WidgetType.entries.firstOrNull { initialWidget != null && it.matches(initialWidget) }
            ?: WidgetType.ACCOUNTS_REST
        // set the value before attaching the listener, so it does not fire here - loadTypeContent
        // needs stage, which is only set later, from initialize(stage: Stage) below
        typeComboBox.value = initialType
        typeComboBox.valueProperty().addListener { _, _, type -> loadTypeContent(type) }

        okButton.setOnAction { onOk() }
        cancelButton.setOnAction { finish(null) }
    }

    override fun initialize(stage: Stage) {
        this.stage = stage
        loadTypeContent(typeComboBox.value)
    }

    private fun loadTypeContent(type: WidgetType?) {
        type ?: return
        val matchingExisting = initialWidget?.takeIf { type.matches(it) }
        lateinit var controller: WidgetEditController
        val content: Node = fxmlService.load(type.fxmlPath, stage, null) { c ->
            controller = c as WidgetEditController
            controller.configure(matchingExisting)
        }
        activeController = controller
        typeContentBox.children.setAll(content)
    }

    private fun onOk() {
        val widget = activeController?.getWidget()
        if (widget == null) {
            Alert(Alert.AlertType.ERROR, "Заполните форму виджета", ButtonType.OK).showAndWait()
            return
        }
        finish(widget)
    }

    private fun finish(result: Widget?) {
        onDone?.invoke(result)
    }
}
