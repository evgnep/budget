package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.beans.binding.Bindings
import javafx.collections.transformation.FilteredList
import javafx.collections.transformation.SortedList
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Button
import javafx.scene.control.CheckBox
import javafx.scene.control.SplitPane
import javafx.scene.control.TableColumn
import javafx.scene.control.TableView
import javafx.scene.control.TextField
import javafx.stage.Stage
import su.nepom.budget.desktop.model.DashboardObservable
import su.nepom.budget.desktop.service.DashboardService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.MasterDetailFormDriver
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.table.CheckBoxTableCell
import java.net.URL
import java.util.*

@Suppress("unused")
class DashboardsController @Inject constructor(
    private val dashboardService: DashboardService,
    private val localSettingsService: LocalSettingsService,
) : Controller, Initializable, StageAwareController {

    private companion object {
        const val NAME = "dashboards"
    }

    private val dashboards = FilteredList(dashboardService.dashboards) { !it.content.isHidden }
    private val dashboardsSorted = SortedList(dashboards)
    private lateinit var masterDetailFormDriver: MasterDetailFormDriver<DashboardObservable, DashboardObservable>

    @FXML private lateinit var dashboardDetailController: DashboardDetailController

    @FXML private lateinit var dashboardsSplitter: SplitPane

    @FXML private lateinit var createNewButton: Button

    @FXML private lateinit var dashboardsTableView: TableView<DashboardObservable>

    @FXML private lateinit var ownerColumn: TableColumn<DashboardObservable, String>

    @FXML private lateinit var nameColumn: TableColumn<DashboardObservable, String>

    @FXML private lateinit var orderColumn: TableColumn<DashboardObservable, Int>

    @FXML private lateinit var showEverywhereColumn: TableColumn<DashboardObservable, Boolean>

    @FXML private lateinit var showAtPlacesColumn: TableColumn<DashboardObservable, String>

    @FXML private lateinit var hideAtPlacesColumn: TableColumn<DashboardObservable, String>

    @FXML private lateinit var hiddenColumn: TableColumn<DashboardObservable, Boolean>

    @FXML private lateinit var nameFilterTextField: TextField

    @FXML private lateinit var showHiddenCheckbox: CheckBox

    @FXML private lateinit var resetFilterButton: Button

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        dashboardsTableView.items = dashboardsSorted
        dashboardsSorted.comparatorProperty().bind(dashboardsTableView.comparatorProperty())

        ownerColumn.setCellValueFactory { it.value.owner }
        nameColumn.sortType = TableColumn.SortType.ASCENDING
        nameColumn.setCellValueFactory { it.value.name }
        orderColumn.setCellValueFactory { it.value.order }
        showEverywhereColumn.setCellValueFactory { it.value.showEverywhere }
        showEverywhereColumn.cellFactory = CheckBoxTableCell.forTableColumn(showEverywhereColumn)
        showAtPlacesColumn.setCellValueFactory {
            Bindings.createStringBinding({ it.value.content.showAtPlaces.joinToString(", ") }, it.value.contentProperty)
        }
        hideAtPlacesColumn.setCellValueFactory {
            Bindings.createStringBinding({ it.value.content.hideAtPlaces.joinToString(", ") }, it.value.contentProperty)
        }
        hiddenColumn.setCellValueFactory { it.value.hidden }
        hiddenColumn.cellFactory = CheckBoxTableCell.forTableColumn(hiddenColumn)

        nameFilterTextField.textProperty().addListener { _, _, _ -> updateFilter() }
        showHiddenCheckbox.selectedProperty().addListener { _, _, _ -> updateFilter() }
        resetFilterButton.setOnAction {
            nameFilterTextField.clear()
            showHiddenCheckbox.isSelected = false
        }

        masterDetailFormDriver = MasterDetailFormDriver(
            dashboardsTableView.selectionModel,
            dashboardDetailController.formDriver,
            createNewButton
        )
    }

    override fun initialize(stage: Stage) {
        localSettingsService.bindSplitPane(stage, NAME, dashboardsSplitter)
        localSettingsService.bindTableColumns(NAME, dashboardsTableView)
        // dashboardDetailController is a nested fx:include controller - FxmlService.load only
        // calls initialize(stage) on the root controller of the loaded fxml, so it has to be
        // forwarded explicitly here.
        dashboardDetailController.initialize(stage)
    }

    private fun updateFilter() {
        val nameFilter = nameFilterTextField.text.trim().lowercase()
        val showHidden = showHiddenCheckbox.isSelected
        dashboards.setPredicate { dashboard ->
            (showHidden || !dashboard.content.isHidden) &&
                (nameFilter.isEmpty() ||
                    dashboard.content.name.lowercase().contains(nameFilter) ||
                    dashboard.content.owner.lowercase().contains(nameFilter))
        }
    }
}
