package su.nepom.budget.desktop.ui.cashflow

import jakarta.inject.Inject
import javafx.collections.transformation.FilteredList
import javafx.collections.transformation.SortedList
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Button
import javafx.scene.control.CheckBox
import javafx.scene.control.SplitPane
import javafx.scene.control.TableColumn
import javafx.scene.control.TableView
import javafx.stage.Stage
import su.nepom.budget.desktop.model.CashFlowPlanObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CashFlowService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.ui.coverage.label
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.MasterDetailFormDriver
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.table.CheckBoxTableCell
import java.net.URL
import java.util.*

// Rules are in docs/cash-flow.md
@Suppress("unused")
class CashFlowPlansController @Inject constructor(
    cashFlowService: CashFlowService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val localSettingsService: LocalSettingsService,
) : Controller, Initializable, StageAwareController {

    private companion object {
        const val NAME = "cashFlowPlans"
    }

    private val plans = FilteredList(cashFlowService.plans) { !it.content.isHidden }
    private val plansSorted = SortedList(plans, compareBy({ it.content.orderNo }, { it.content.name.lowercase() }))
    private lateinit var masterDetailFormDriver: MasterDetailFormDriver<CashFlowPlanObservable, CashFlowPlanObservable>

    @FXML private lateinit var planDetailController: CashFlowPlanDetailController
    @FXML private lateinit var plansSplitter: SplitPane
    @FXML private lateinit var createNewButton: Button
    @FXML private lateinit var showHiddenCheckbox: CheckBox
    @FXML private lateinit var plansTableView: TableView<CashFlowPlanObservable>
    @FXML private lateinit var orderColumn: TableColumn<CashFlowPlanObservable, Int>
    @FXML private lateinit var nameColumn: TableColumn<CashFlowPlanObservable, String>
    @FXML private lateinit var currencyColumn: TableColumn<CashFlowPlanObservable, String>
    @FXML private lateinit var accountsColumn: TableColumn<CashFlowPlanObservable, String>
    @FXML private lateinit var hiddenColumn: TableColumn<CashFlowPlanObservable, Boolean>

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        plansTableView.items = plansSorted
        orderColumn.setCellValueFactory { it.value.orderNo }
        nameColumn.setCellValueFactory { it.value.name }
        currencyColumn.setCellValueFactory {
            it.value.contentProperty.map { content -> currencyService.currencies[content.currency.uuid]?.content.label() }
        }
        accountsColumn.setCellValueFactory {
            it.value.contentProperty.map { content ->
                content.accounts.joinToString(", ") { id -> accountService.accounts[id.uuid]?.content?.name ?: "?" }
            }
        }
        hiddenColumn.setCellValueFactory { it.value.hidden }
        hiddenColumn.cellFactory = CheckBoxTableCell.forTableColumn(hiddenColumn)
        hiddenColumn.visibleProperty().bind(showHiddenCheckbox.selectedProperty())
        showHiddenCheckbox.selectedProperty().addListener { _, _, show ->
            plans.setPredicate { show || !it.content.isHidden }
        }

        masterDetailFormDriver = MasterDetailFormDriver(
            plansTableView.selectionModel,
            planDetailController.formDriver,
            createNewButton
        )
    }

    override fun initialize(stage: Stage) {
        localSettingsService.bindSplitPane(stage, NAME, plansSplitter)
        localSettingsService.bindTableColumns(NAME, plansTableView)
        // FxmlService.load calls initialize(stage) only on the root controller, so nested ones get it from here
        planDetailController.initialize(stage)
    }
}
