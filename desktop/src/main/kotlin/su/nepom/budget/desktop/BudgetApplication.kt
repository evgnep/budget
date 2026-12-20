package su.nepom.budget.desktop

import atlantafx.base.theme.PrimerLight
import io.github.oshai.kotlinlogging.KotlinLogging
import javafx.application.Application
import javafx.application.Platform
import javafx.collections.ListChangeListener
import javafx.geometry.Insets
import javafx.geometry.Orientation
import javafx.geometry.Pos
import javafx.scene.Cursor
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
import javafx.scene.layout.HBox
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
import su.nepom.budget.desktop.util.formatDateTime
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
        setUserAgentStylesheet(PrimerLight().userAgentStylesheet)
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

        budgetComponent.firstImportDialog().bind()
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

        toolBar = ToolBar(
            Separator(),
            transactionsButton, balancesButton, moneyButton, slicesButton, Separator(),
            syncButton, aiButton, Separator()
        ).apply {
            orientation = Orientation.VERTICAL
        }

        rootPane = BorderPane().apply {
            top = buildMenuBar()
            left = toolBar
            bottom = buildStatusBar {
                activeDashboardId = null
                syncButton.isSelected = true
                showSync()
            }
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

    // the properties of EventStoreService are changed on the FX thread, so the listeners update the labels directly
    private fun buildStatusBar(openSync: () -> Unit): Node {
        fun section() = Label().apply {
            padding = Insets(2.0, 8.0, 2.0, 8.0)
            managedProperty().bind(visibleProperty())
            cursor = Cursor.HAND
            setOnMouseClicked { openSync() }
        }
        val unsaved = section()
        val notImported = section()
        val lastSync = section()

        val eventStoreService = budgetComponent.eventStoreService()

        fun showUnsaved() {
            val count = eventStoreService.savingGap.get()
            unsaved.text = "Не сохранённые события: $count"
            unsaved.isVisible = count > 0
        }

        fun showNotImported() {
            val count = eventStoreService.storeInfo.get()?.places
                ?.sumOf { (it.onDisk - it.imported).coerceAtLeast(0) } ?: 0
            notImported.text = "Не загруженные события: $count"
            notImported.isVisible = count > 0
        }

        fun showLastSync() {
            val outcome = eventStoreService.lastSyncResult.get()
            lastSync.isVisible = outcome != null
            if (outcome == null) return
            val hasErrors = outcome.error != null || outcome.readingErrors > 0
            lastSync.text = "Последняя синхронизация: ${outcome.at.formatDateTime()}" +
                if (hasErrors) ", есть ошибки" else ""
            lastSync.style = if (hasErrors) "-fx-background-color: #ffd6d6;" else ""
        }

        eventStoreService.savingGap.addListener { _, _, _ -> showUnsaved() }
        eventStoreService.storeInfo.addListener { _, _, _ -> showNotImported() }
        eventStoreService.lastSyncResult.addListener { _, _, _ -> showLastSync() }
        showUnsaved()
        showNotImported()
        showLastSync()

        return HBox(8.0, unsaved, notImported, lastSync).apply {
            alignment = Pos.CENTER_LEFT
            padding = Insets(2.0, 4.0, 2.0, 4.0)
            style = "-fx-border-color: -color-border-default; -fx-border-width: 1 0 0 0;"
        }
    }

    private fun buildMenuBar(): MenuBar {
        fun menuItem(text: String, action: () -> Unit): MenuItem = MenuItem(text).apply { setOnAction { action() } }

        val settingsItem = menuItem("Настройки...") { budgetComponent.configurationDialog().show() }
        val exitItem = menuItem("Выход") { if (canExit()) Platform.exit() }
        val fileMenu = Menu("Файл", null, settingsItem, SeparatorMenuItem(), exitItem)

        val windowManager = budgetComponent.windowManager()
        val accountingMenu = Menu(
            "Учёт", null,
            menuItem("Список операций") { windowManager.openTransactions() },
            menuItem("Остатки и обороты") { windowManager.openBalances() },
            menuItem("Вклады") { windowManager.openDeposits() },
            SeparatorMenuItem(),
            menuItem("События") { windowManager.openEvents() },
        )

        val planningMenu = Menu(
            "Планирование", null,
            menuItem("Деньги") { windowManager.openMoney() },
            menuItem("Разрезы") { windowManager.openSlices() },
            SeparatorMenuItem(),
            menuItem("Денежный поток") { windowManager.openCashFlow() },
            menuItem("Обеспеченность") { windowManager.openCoverage() },
            SeparatorMenuItem(),
            menuItem("Распределение бюджета") { windowManager.openDistribution() },
            menuItem("Распределение процентов") { windowManager.openInterestDistribution() },
        )

        val dictMenu = Menu(
            "Справочники", null,
            menuItem("Счета") { activeDashboardId = null; showAccounts() },
            menuItem("Валюты") { activeDashboardId = null; showCurrencies() },
            menuItem("Группы тегов") { activeDashboardId = null; showTagGroups() },
            menuItem("Дашборды") { activeDashboardId = null; showDashboards() },
        )

        val aiMenu = Menu(
            "AI", null,
            menuItem("Изменения от AI") { windowManager.openChanges() },
            menuItem("Инструкции для AI") { activeDashboardId = null; showAiRules() },
            SeparatorMenuItem(),
            menuItem("MCP сервер...") { budgetComponent.mcpDialog().show() },
        )

        val aboutItem = menuItem("О программе") { budgetComponent.aboutDialog().show() }
        val helpMenu = Menu("Справка", null, aboutItem)

        return MenuBar(fileMenu, accountingMenu, planningMenu, dictMenu, aiMenu, helpMenu)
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
