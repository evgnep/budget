package su.nepom.budget.desktop.ui.coverage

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
import su.nepom.budget.desktop.model.CoveragePoolObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CoveragePoolService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.MasterDetailFormDriver
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.table.CheckBoxTableCell
import java.net.URL
import java.util.*

// Rules are in docs/coverage.md
@Suppress("unused")
class CoveragePoolsController @Inject constructor(
    private val coveragePoolService: CoveragePoolService,
    private val accountService: AccountService,
    private val localSettingsService: LocalSettingsService,
) : Controller, Initializable, StageAwareController {

    private companion object {
        const val NAME = "coveragePools"
    }

    private val pools = FilteredList(coveragePoolService.pools) { !it.content.isHidden }
    private val poolsSorted = SortedList(pools, compareBy({ it.content.orderNo }, { it.content.name.lowercase() }))
    private lateinit var masterDetailFormDriver: MasterDetailFormDriver<CoveragePoolObservable, CoveragePoolObservable>

    @FXML private lateinit var poolDetailController: CoveragePoolDetailController
    @FXML private lateinit var poolsSplitter: SplitPane
    @FXML private lateinit var createNewButton: Button
    @FXML private lateinit var showHiddenCheckbox: CheckBox
    @FXML private lateinit var poolsTableView: TableView<CoveragePoolObservable>
    @FXML private lateinit var orderColumn: TableColumn<CoveragePoolObservable, Int>
    @FXML private lateinit var nameColumn: TableColumn<CoveragePoolObservable, String>
    @FXML private lateinit var ruleColumn: TableColumn<CoveragePoolObservable, String>
    @FXML private lateinit var accountsColumn: TableColumn<CoveragePoolObservable, String>
    @FXML private lateinit var tagsColumn: TableColumn<CoveragePoolObservable, String>
    @FXML private lateinit var hiddenColumn: TableColumn<CoveragePoolObservable, Boolean>

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        poolsTableView.items = poolsSorted
        orderColumn.setCellValueFactory { it.value.orderNo }
        nameColumn.setCellValueFactory { it.value.name }
        ruleColumn.setCellValueFactory { it.value.contentProperty.map { content -> content.rule.describe() } }
        accountsColumn.setCellValueFactory {
            it.value.contentProperty.map { content ->
                content.accounts.joinToString(", ") { id -> accountService.accounts[id.uuid]?.content?.name ?: "?" }
            }
        }
        tagsColumn.setCellValueFactory { it.value.contentProperty.map { content -> content.allowedTags.joinToString(", ") } }
        hiddenColumn.setCellValueFactory { it.value.hidden }
        hiddenColumn.cellFactory = CheckBoxTableCell.forTableColumn(hiddenColumn)
        hiddenColumn.visibleProperty().bind(showHiddenCheckbox.selectedProperty())
        showHiddenCheckbox.selectedProperty().addListener { _, _, show ->
            pools.setPredicate { show || !it.content.isHidden }
        }

        masterDetailFormDriver = MasterDetailFormDriver(
            poolsTableView.selectionModel,
            poolDetailController.formDriver,
            createNewButton
        )
    }

    override fun initialize(stage: Stage) {
        localSettingsService.bindSplitPane(stage, NAME, poolsSplitter)
        localSettingsService.bindTableColumns(NAME, poolsTableView)
        // FxmlService.load calls initialize(stage) only on the root controller, so nested ones get it from here
        poolDetailController.initialize(stage)
    }
}
