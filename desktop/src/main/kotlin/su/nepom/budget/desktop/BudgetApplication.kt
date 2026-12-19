package su.nepom.budget.desktop

import atlantafx.base.theme.PrimerLight
import io.github.oshai.kotlinlogging.KotlinLogging
import javafx.application.Application
import javafx.application.Platform
import javafx.collections.ListChangeListener
import javafx.geometry.Insets
import javafx.geometry.Orientation
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.Menu
import javafx.scene.control.MenuBar
import javafx.scene.control.MenuItem
import javafx.scene.control.ScrollPane
import javafx.scene.control.Separator
import javafx.scene.control.SeparatorMenuItem
import javafx.scene.control.ToggleButton
import javafx.scene.control.ToggleGroup
import javafx.scene.control.ToolBar
import javafx.scene.layout.BorderPane
import javafx.scene.layout.FlowPane
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import javafx.stage.Stage
import javafx.stage.Window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import su.nepom.budget.Global
import su.nepom.budget.desktop.model.DashboardObservable
import su.nepom.budget.desktop.ui.dashboard.WidgetController
import su.nepom.budget.desktop.ui.dashboard.fxmlPath
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.setIcon
import su.nepom.budget.event.isVisible
import su.nepom.budget.model.Uuid

private val logger = KotlinLogging.logger {}

class BudgetApplication : Application() {

    private lateinit var budgetComponent: BudgetComponent
    private lateinit var mainStage: Stage
    private lateinit var rootPane: BorderPane
    private lateinit var toolBar: ToolBar
    private lateinit var nav: ToggleGroup

    private val dashboardButtons = mutableListOf<ToggleButton>()
    private val dashboardCardDisposables = mutableListOf<Disposable>()
    private var activeDashboardId: Uuid? = null
    private var tagGroupsShown = false

    private val uiScope = CoroutineScope(Dispatchers.Default)

    // adds the stylesheet to every window which is shown later: main, detached ones, dialogs and popups
    private fun addToAllWindows(resource: String) {
        val url = requireNotNull(javaClass.getResource(resource)) { "No resource $resource" }.toExternalForm()
        Window.getWindows().addListener(ListChangeListener { change ->
            while (change.next()) {
                change.addedSubList.forEach { window ->
                    window.scene?.stylesheets?.let { if (url !in it) it.add(url) }
                }
            }
        })
    }

    override fun start(stage: Stage) {
        logger.info { "Starting budget desktop application" }

        mainStage = stage
        Application.setUserAgentStylesheet(PrimerLight().userAgentStylesheet)
        addToAllWindows("/css/controlsfx-colors.css")
        createAndLoadComponents(stage)

        stage.title = "Budget!"
        stage.setIcon("app")
        stage.scene = Scene(buildRoot())
        stage.width = 900.0
        stage.height = 640.0
        budgetComponent.localSettingsService().bindWindowBounds(stage, "main")
        // closing the main window quits the app, even if detached windows are still open
        stage.setOnHidden { Platform.exit() }
        stage.setOnCloseRequest { if (!canExit()) it.consume() }
        stage.show()

        budgetComponent.configurationDialog().showOnStartIfNeed()
    }

    override fun stop() {
        uiScope.cancel()
        budgetComponent.mcpService().onStop()
        budgetComponent.eventStoreService().onStop()
        budgetComponent.currenciesExchangeRatesAppService().onStop()
        budgetComponent.accountRevisionAppService().onStop()
    }

    private fun buildRoot(): BorderPane {
        nav = ToggleGroup()
        val syncButton = navButton("Синхронизация", nav) { showSync() }

        val eventStoreService = budgetComponent.eventStoreService()
        fun refreshSyncBold() {
            syncButton.style = if (eventStoreService.hasEventsToSync.get()) "-fx-font-weight: bold;" else ""
        }
        eventStoreService.hasEventsToSync.addListener { _, _, _ -> Platform.runLater(::refreshSyncBold) }
        refreshSyncBold()

        val aiButton = Button("AI").apply {
            maxWidth = Double.MAX_VALUE
            setOnAction { budgetComponent.windowManager().openChanges() }
        }

        val proposals = budgetComponent.mcpService().proposals
        uiScope.launch {
            proposals.state.collect { state ->
                Platform.runLater {
                    aiButton.style = if (state.changes.isNotEmpty()) "-fx-font-weight: bold;" else ""
                }
            }
        }

        val transactionsButton = Button("Операции").apply {
            maxWidth = Double.MAX_VALUE
            setOnAction { budgetComponent.windowManager().openTransactions() }
        }

        val balancesButton = Button("Остатки").apply {
            maxWidth = Double.MAX_VALUE
            setOnAction { budgetComponent.windowManager().openBalances() }
        }

        val slicesButton = Button("Разрезы").apply {
            maxWidth = Double.MAX_VALUE
            setOnAction { budgetComponent.windowManager().openSlices() }
        }

        val moneyButton = Button("Деньги").apply {
            maxWidth = Double.MAX_VALUE
            setOnAction { budgetComponent.windowManager().openMoney() }
        }

        val eventsButton = Button("События").apply {
            maxWidth = Double.MAX_VALUE
            setOnAction { budgetComponent.windowManager().openEvents() }
        }

        toolBar = ToolBar(
            Separator(),
            transactionsButton, balancesButton, moneyButton, slicesButton, eventsButton, Separator(),
            syncButton, aiButton, Separator()
        ).apply {
            orientation = Orientation.VERTICAL
        }

        rootPane = BorderPane().apply {
            top = buildMenuBar()
            left = toolBar
        }

        // dashboard buttons are one per visible dashboard (see DashboardContent.isVisible()) and
        // have to stay in sync with the dashboards list (created/renamed/hidden while running)
        budgetComponent.dashboardService().dashboards.addListener(ListChangeListener { rebuildDashboardButtons() })
        rebuildDashboardButtons(initial = true)

        return rootPane
    }

    // rebuilds the dashboard button row from the current dashboards list. Only forces navigation
    // to a dashboard on the very first call (app startup) or when the user is already looking at
    // a dashboard - otherwise (e.g. while editing dashboards on the "Дашборды" screen) it just
    // keeps the buttons in sync without stealing the current screen.
    private fun rebuildDashboardButtons(initial: Boolean = false) {
        val activeToggle = nav.selectedToggle
        val wasShowingDashboard = initial ||
                (activeToggle != null && activeToggle in dashboardButtons && activeDashboardId != null)
        val previouslyActiveId = activeDashboardId

        dashboardButtons.forEach { button ->
            toolBar.items.remove(button)
            button.toggleGroup = null
        }
        dashboardButtons.clear()

        val visible = budgetComponent.dashboardService().dashboards
            .filter { it.content.isVisible() }
            .sortedBy { it.content.order }

        visible.forEachIndexed { index, dashboard ->
            val button = navButton(dashboard.content.name, nav) { showDashboard(dashboard) }
            button.userData = dashboard.uuid
            dashboardButtons.add(button)
            toolBar.items.add(index, button)
        }

        if (!wasShowingDashboard) {
            // the previously active dashboard got removed/hidden while the user was elsewhere -
            // drop the stale id so the next switch to a dashboard tab starts fresh
            if (visible.none { it.uuid == previouslyActiveId }) activeDashboardId = null
            return
        }

        val toSelect = visible.firstOrNull { it.uuid == previouslyActiveId } ?: visible.firstOrNull()
        if (toSelect != null) {
            dashboardButtons.first { it.userData == toSelect.uuid }.isSelected = true
            showDashboard(toSelect)
        } else {
            activeDashboardId = null
        }
    }

    private fun navButton(text: String, group: ToggleGroup, action: () -> Unit): ToggleButton =
        ToggleButton(text).apply {
            toggleGroup = group
            maxWidth = Double.MAX_VALUE
            setOnAction {
                if (!isSelected) isSelected = true else action()
            }
        }

    private fun buildMenuBar(): MenuBar {
        fun menuItem(text: String, action: () -> Unit): MenuItem = MenuItem(text).apply { setOnAction { action() } }

        val settingsItem = menuItem("Настройки...") { budgetComponent.configurationDialog().show() }
        val exitItem = menuItem("Выход") { if (canExit()) Platform.exit() }
        val mcpItem = menuItem("MCP сервер...") { budgetComponent.mcpDialog().show() }
        val fileMenu = Menu("Файл", null, settingsItem, mcpItem, SeparatorMenuItem(), exitItem)

        val accountsItem = menuItem("Счета") { activeDashboardId = null; showAccounts() }
        val currenciesItem = menuItem("Валюты") { activeDashboardId = null; showCurrencies() }
        val tagGroupsItem = menuItem("Группы тегов") { activeDashboardId = null; showTagGroups() }
        val dashboardsItem = menuItem("Дашборды") { activeDashboardId = null; showDashboards() }
        val aiRulesItem = menuItem("Инструкции для AI") { activeDashboardId = null; showAiRules() }
        val dictMenu = Menu("Справочники", null, accountsItem, currenciesItem, tagGroupsItem, dashboardsItem, aiRulesItem)

        val openTransactionsItem = menuItem("Список операций") { budgetComponent.windowManager().openTransactions() }
        val openBalancesItem = menuItem("Остатки и обороты") { budgetComponent.windowManager().openBalances() }
        val openMoneyItem = menuItem("Деньги") { budgetComponent.windowManager().openMoney() }
        val openSlicesItem = menuItem("Разрезы") { budgetComponent.windowManager().openSlices() }
        val openCoverageItem = menuItem("Обеспеченность") { budgetComponent.windowManager().openCoverage() }
        val openCashFlowItem = menuItem("Денежный поток") { budgetComponent.windowManager().openCashFlow() }
        val openDepositsItem = menuItem("Вклады") { budgetComponent.windowManager().openDeposits() }
        val openEventsItem = menuItem("События") { budgetComponent.windowManager().openEvents() }
        val openChangesItem = menuItem("Изменения от AI") { budgetComponent.windowManager().openChanges() }
        val openInterestItem = menuItem("Распределение процентов") {
            budgetComponent.windowManager().openInterestDistribution()
        }
        val openDistributionItem = menuItem("Распределение бюджета") {
            budgetComponent.windowManager().openDistribution()
        }
        val windowsMenu = Menu(
            "Окна", null, openTransactionsItem, openBalancesItem, openMoneyItem, openSlicesItem, openCoverageItem, openCashFlowItem, openDepositsItem,
            openInterestItem,
            openDistributionItem, openEventsItem, openChangesItem
        )

        val aboutItem = menuItem("О программе") { budgetComponent.aboutDialog().show() }
        val helpMenu = Menu("Справка", null, aboutItem)

        return MenuBar(fileMenu, dictMenu, windowsMenu, helpMenu)
    }

    private fun showDashboard(dashboard: DashboardObservable) {
        activeDashboardId = dashboard.uuid
        setContent(buildDashboardContent(dashboard))
    }

    private fun buildDashboardContent(dashboard: DashboardObservable): Node {
        dashboardCardDisposables.forEach { it.dispose() }
        dashboardCardDisposables.clear()

        val widgets = dashboard.content.widgets
        val cardsPane = FlowPane(18.0, 18.0).apply {
            padding = Insets(6.0, 6.0, 6.0, 6.0)
        }
        widgets.forEach { widget ->
            lateinit var disposable: Disposable
            val card: Node = budgetComponent.fxmlService()
                .load(widget.fxmlPath(), mainStage, null) { c ->
                    (c as WidgetController).setWidget(widget)
                    disposable = c as Disposable
                }
            dashboardCardDisposables.add(disposable)
            cardsPane.children.add(card)
        }

        val scrollPane = ScrollPane(cardsPane).apply {
            isFitToWidth = true
            hbarPolicy = ScrollPane.ScrollBarPolicy.NEVER
            VBox.setVgrow(this, Priority.ALWAYS)
        }
        val emptyLabel = Label("У дашборда нет виджетов").apply {
            style = "-fx-font-size: 22px; -fx-text-fill: #757575;"
            isManaged = widgets.isEmpty()
            isVisible = widgets.isEmpty()
        }
        return VBox(8.0, scrollPane, emptyLabel).apply {
            padding = Insets(10.0)
        }
    }

    private fun showAccounts() = setContent(budgetComponent.accountView().root)

    private fun showCurrencies() = setContent(budgetComponent.currencyView().root)

    private fun showDashboards() = setContent(budgetComponent.dashboardView().root)

    private fun showTagGroups() {
        tagGroupsShown = true
        setContent(budgetComponent.tagGroupView().root)
    }

    // screens in the main window keep their state when another one is shown, so ask only on exit
    private fun canExit(): Boolean = !tagGroupsShown || budgetComponent.tagGroupView().canClose()

    private fun showAiRules() {
        val view = budgetComponent.aiRulesView()
        view.refresh()
        setContent(view.root)
    }

    private fun showSync() = setContent(budgetComponent.syncView().root)

    private fun setContent(node: Node) {
        rootPane.center = node
    }

    private fun createAndLoadComponents(mainStage: Stage) {
        budgetComponent = DaggerBudgetComponent.builder().mainStage(mainStage).build()
        budgetComponent.dbService()
        budgetComponent.eventStoreService()
        budgetComponent.settingsService()
        budgetComponent.currenciesExchangeRatesAppService()
        budgetComponent.accountRevisionAppService()
        budgetComponent.mcpService()
    }
}

fun main(args: Array<String>) {
    Global.setCurrentUser("")
    Application.launch(BudgetApplication::class.java, *args)
}
