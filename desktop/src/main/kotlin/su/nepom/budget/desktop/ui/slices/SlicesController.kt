package su.nepom.budget.desktop.ui.slices

import jakarta.inject.Inject
import javafx.animation.PauseTransition
import javafx.beans.property.SimpleStringProperty
import javafx.collections.FXCollections
import javafx.collections.transformation.FilteredList
import javafx.fxml.FXML
import javafx.geometry.Side
import javafx.fxml.Initializable
import javafx.scene.chart.CategoryAxis
import javafx.scene.chart.NumberAxis
import javafx.scene.chart.StackedBarChart
import javafx.scene.chart.XYChart
import javafx.scene.control.Label
import javafx.scene.control.SplitPane
import javafx.scene.control.Tooltip
import javafx.scene.control.TreeItem
import javafx.scene.control.TreeTableColumn
import javafx.scene.control.TreeTableView
import javafx.scene.layout.FlowPane
import javafx.scene.layout.StackPane
import javafx.stage.Stage
import javafx.util.Duration
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.service.TagGroupService
import su.nepom.budget.desktop.ui.filter.BooleanFilterWidget
import su.nepom.budget.desktop.ui.filter.ChoiceFilterWidget
import su.nepom.budget.desktop.ui.filter.CurrencyFilterWidget
import su.nepom.budget.desktop.ui.filter.DateFilterWidget
import su.nepom.budget.desktop.ui.filter.FiltersPaneController
import su.nepom.budget.desktop.ui.filter.SelectFilterWidget
import su.nepom.budget.desktop.ui.filter.TagFilterWidget
import su.nepom.budget.desktop.ui.filter.TagGroupFilterWidget
import su.nepom.budget.desktop.ui.filter.TextFilterWidget
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.desktop.util.fx.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.SliceAccount
import su.nepom.budget.utils.SliceDimension
import su.nepom.budget.utils.SliceNode
import su.nepom.budget.utils.buildSlices
import su.nepom.budget.utils.convert
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toEndOfDayInstant
import java.net.URL
import java.time.LocalDate
import java.util.*
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

// Rules are in docs/slices.md
@Suppress("unused")
class SlicesController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val tagGroupService: TagGroupService,
    private val localSettingsService: LocalSettingsService,
) : Controller, Initializable, StageAwareController, Disposable {

    private companion object {
        const val NAME = "slices"
    }

    /** A row of the tree: a part of the money or an account. */
    private class Row(
        val name: String,
        val rest: String,
        val value: Double,
        val shareTotal: Double?,
        val shareParent: Double?,
    )

    private val weakListeners = WeakListeners()
    private val refreshPause = PauseTransition(Duration.millis(200.0)).apply { setOnFinished { reload() } }
    private val visibleCurrencies = FilteredList(currencyService.currencies) { !it.content.hidden }

    @FXML private lateinit var filtersFlowPane: FlowPane
    @FXML private lateinit var warningLabel: Label
    @FXML private lateinit var slicesSplitter: SplitPane
    @FXML private lateinit var chartHolder: StackPane
    @FXML private lateinit var tree: TreeTableView<Row>
    @FXML private lateinit var nameColumn: TreeTableColumn<Row, String>
    @FXML private lateinit var restColumn: TreeTableColumn<Row, String>
    @FXML private lateinit var valueColumn: TreeTableColumn<Row, String>
    @FXML private lateinit var shareTotalColumn: TreeTableColumn<Row, String>
    @FXML private lateinit var shareParentColumn: TreeTableColumn<Row, String>

    private lateinit var filtersPaneController: FiltersPaneController
    private lateinit var dateWidget: DateFilterWidget
    private lateinit var dimension1Widget: ChoiceFilterWidget<SliceDimension>
    private lateinit var dimension2Widget: SelectFilterWidget<SliceDimension>
    private lateinit var targetCurrencyWidget: ChoiceFilterWidget<CurrencyContent>
    private lateinit var percentWidget: BooleanFilterWidget
    private lateinit var ownerWidget: TextFilterWidget
    private lateinit var currencyWidget: CurrencyFilterWidget
    private lateinit var tagWidget: TagFilterWidget
    private lateinit var showHiddenWidget: BooleanFilterWidget
    private var tagGroupWidgets: List<TagGroupFilterWidget> = emptyList()

    // tree items by the keys of their path, to select a row by a click on the chart
    private val treeItems = mutableMapOf<List<String>, TreeItem<Row>>()
    private var digits = 2

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        setupFilters()
        setupTree()
        weakListeners.addListenerToTransactionAccountOrSimpleObjectChangesAndCallNow(
            dbService,
            { refreshPause.playFromStart() },
            { reload() })
    }

    override fun initialize(stage: Stage) {
        localSettingsService.bindSplitPane(stage, NAME, slicesSplitter)
        localSettingsService.bindTreeTableColumns(NAME, tree)
    }

    override fun dispose() {
        weakListeners.dispose()
        refreshPause.stop()
        filtersPaneController.dispose()
    }

    // groups and currencies are taken when the window is opened
    private fun setupFilters() {
        val groups = TagGroupFilterWidget.visibleSorted(tagGroupService.groups.map { it.content })
        val dimensions = listOf(SliceDimension.Currency, SliceDimension.Owner) + groups.map { SliceDimension.Group(it) }
        val currencies = visibleCurrencies.map { it.content }.sortedBy { it.name.lowercase() }
        val defaultCurrency = currencies.firstOrNull { it.officialCode.equals("USD", ignoreCase = true) }
            ?: currencies.firstOrNull()
            ?: currencyService.currencies.first().content

        dateWidget = DateFilterWidget(id = "date")
        dimension1Widget = ChoiceFilterWidget("dimension1", "Разрез 1", dimensions, dimensions.first(), { it.label })
        dimension2Widget = SelectFilterWidget("dimension2", "Разрез 2", dimensions, { it.label }, allLabel = "нет", width = 140.0)
        targetCurrencyWidget = ChoiceFilterWidget("targetCurrency", "В валюте", currencies, defaultCurrency, { it.name })
        percentWidget = BooleanFilterWidget(id = "percent", label = "100%", tooltip = "Доли второго разреза в каждой строке")
        ownerWidget = TextFilterWidget(id = "owner", label = "Владелец")
        currencyWidget = CurrencyFilterWidget(id = "currency", items = visibleCurrencies)
        tagWidget = TagFilterWidget(id = "tag", items = tagGroupService.ungroupedTags)
        showHiddenWidget = BooleanFilterWidget(id = "showHidden", label = "Скрытые")
        tagGroupWidgets = groups.map { TagGroupFilterWidget(TagGroupFilterWidget.Source(it)) }

        filtersPaneController = FiltersPaneController(
            filtersFlowPane,
            listOf(dateWidget, dimension1Widget, dimension2Widget, targetCurrencyWidget, percentWidget,
                ownerWidget, currencyWidget, tagWidget) + tagGroupWidgets + listOf(showHiddenWidget),
        )
        filtersPaneController.filtersProperty.addListener { _, _, _ -> reload() }
        // "100%" is about the second dimension only
        percentWidget.setEnabled(false)
        dimension2Widget.conditionProperty.addListener { _, _, condition -> percentWidget.setEnabled(condition.value != null) }
    }

    private fun setupTree() {
        nameColumn.setCellValueFactory { SimpleStringProperty(it.value.value.name) }
        restColumn.setCellValueFactory { SimpleStringProperty(it.value.value.rest) }
        valueColumn.setCellValueFactory { SimpleStringProperty(formatValue(it.value.value.value)) }
        shareTotalColumn.setCellValueFactory { SimpleStringProperty(formatShare(it.value.value.shareTotal)) }
        shareParentColumn.setCellValueFactory { SimpleStringProperty(formatShare(it.value.value.shareParent)) }
        tree.root = TreeItem(Row("", "", 0.0, null, null))
    }

    private fun reload() {
        val session = dbService.session
        val target = targetCurrencyWidget.value
        digits = target.digitsAfterPoint
        valueColumn.text = "Сумма, ${target.name}"
        if (session == null) {
            show(SliceNode("", 0.0, emptyList(), emptyList()), emptyList())
            return
        }

        val date = dateWidget.conditionProperty.value.date ?: LocalDate.now()
        val owner = ownerWidget.conditionProperty.value.text.trim().lowercase()
        val currency = currencyWidget.conditionProperty.value.currency
        val tag = tagWidget.conditionProperty.value.tag
        val showHidden = showHiddenWidget.conditionProperty.value.value
        val accounts = accountService.accounts.map { it.content }.filter { account ->
            account.kind == AccountKind.MONEY &&
                (showHidden || !account.hidden) &&
                (owner.isEmpty() || account.owner.orEmpty().lowercase().contains(owner)) &&
                (currency == null || account.currency == currency) &&
                (tag == null || tag in account.tags) &&
                tagGroupWidgets.all { it.matches(account) }
        }

        val rests = runAndShowError {
            session.transactionDao.accountRest(accounts.mapTo(mutableSetOf()) { it.id }, date.toEndOfDayInstant())
        }.getOrDefault(emptyMap())
        val rates = runAndShowError {
            session.simpleObjectDao<CurrenciesExchangeRatesContent>(ObjectKind.CURRENCY_EXCHANGE_RATE)
                .getAll(withHidden = true)
                .filter { !it.date.isAfter(date) }
                .maxByOrNull { it.date }
        }.getOrNull()

        val noRate = sortedSetOf<String>()
        val items = accounts.mapNotNull { account ->
            val rest = rests[account.id] ?: RawMoney.ZERO
            if (rest.value == 0L) return@mapNotNull null
            val from = currencyService.currencies[account.currency.uuid]?.content ?: return@mapNotNull null
            val value = convert(rest, from, target, rates)
            if (value == null) noRate += from.name
            SliceAccount(account, rest, value)
        }
        val dimensions = listOfNotNull(dimension1Widget.value, dimension2Widget.conditionProperty.value.value).distinct()
        val root = buildSlices(items, dimensions) { currencyService.currencies[it.uuid]?.content?.name ?: "?" }
        show(root, noRate.toList())
    }

    private fun show(root: SliceNode, noRate: List<String>) {
        warningLabel.text = if (noRate.isEmpty()) "" else
            "Нет курса для валют: ${noRate.joinToString()}. Счета в этих валютах не входят в суммы."
        warningLabel.isVisible = noRate.isNotEmpty()
        warningLabel.isManaged = noRate.isNotEmpty()
        showTree(root)
        showChart(root)
    }

    private fun showTree(root: SliceNode) {
        treeItems.clear()
        val total = root.value

        fun add(parent: TreeItem<Row>, node: SliceNode, path: List<String>) {
            node.children.forEach { child ->
                val childPath = path + child.key
                val item = TreeItem(Row(child.key, "", child.value, share(child.value, total), share(child.value, node.value)))
                treeItems[childPath] = item
                parent.children += item
                add(item, child, childPath)
            }
            if (node.children.isEmpty() && path.isNotEmpty()) {
                node.accounts.forEach { account ->
                    val currency = currencyService.currencies[account.account.currency.uuid]?.content
                    val rest = account.rest.format(currency?.digitsAfterPoint ?: 2) + " " + (currency?.symbol?.ifEmpty { null } ?: currency?.name ?: "")
                    val value = account.value
                    parent.children += TreeItem(
                        Row(account.account.name, rest, value ?: 0.0,
                            value?.let { share(it, total) }, value?.let { share(it, node.value) })
                    )
                }
            }
        }

        val newRoot = TreeItem(Row("", "", total, null, null))
        add(newRoot, root, emptyList())
        newRoot.children += TreeItem(Row("Итого", "", total, if (total == 0.0) null else 100.0, null))
        tree.root = newRoot
    }

    private fun showChart(root: SliceNode) {
        // a CategoryAxis does not update its categories when the data change, so the chart is made again
        val categoryAxis = CategoryAxis()
        val valueAxis = NumberAxis()
        val chart = StackedBarChart(valueAxis, categoryAxis).apply {
            animated = false
            legendSide = Side.RIGHT
        }
        val rows = root.children
        val percent = percentWidget.conditionProperty.value.value
        // a horizontal axis lists categories from the bottom, the largest row must be on top
        categoryAxis.categories = FXCollections.observableArrayList(rows.map { it.key }.reversed())
        val twoLevels = rows.any { it.children.isNotEmpty() }
        valueAxis.label = if (twoLevels && percent) "%" else targetCurrencyWidget.value.name

        val seriesKeys = if (twoLevels) rows.flatMap { row -> row.children.map { it.key } }.distinct() else listOf("")
        val series = seriesKeys.associateWith { key -> XYChart.Series<Number, String>().apply { name = key } }
        val points = mutableListOf<Triple<XYChart.Data<Number, String>, List<String>, String>>()
        rows.forEach { row ->
            if (!twoLevels) {
                val data = XYChart.Data<Number, String>(row.value, row.key)
                series.getValue("").data += data
                points += Triple(data, listOf(row.key), tooltip(row.key, row.value, share(row.value, root.value)))
            } else {
                row.children.forEach { child ->
                    val shown = if (percent) share(child.value, row.value) ?: 0.0 else child.value
                    val data = XYChart.Data<Number, String>(shown, row.key)
                    series.getValue(child.key).data += data
                    points += Triple(data, listOf(row.key, child.key),
                        tooltip("${row.key} / ${child.key}", child.value, share(child.value, row.value)))
                }
            }
        }
        chart.isLegendVisible = twoLevels
        chart.data.setAll(series.values)
        chartHolder.children.setAll(chart)
        // nodes of the bars exist only after the series are in the chart
        points.forEach { (data, path, text) ->
            val node = data.node ?: return@forEach
            Tooltip.install(node, Tooltip(text))
            node.setOnMouseClicked { selectInTree(path) }
        }
    }

    private fun selectInTree(path: List<String>) {
        val item = treeItems[path] ?: return
        var parent = item.parent
        while (parent != null) {
            parent.isExpanded = true
            parent = parent.parent
        }
        tree.selectionModel.select(item)
        tree.scrollTo(tree.getRow(item))
    }

    private fun share(value: Double, of: Double): Double? = if (of == 0.0) null else value / of * 100.0

    private fun tooltip(name: String, value: Double, share: Double?) =
        "$name\n${formatValue(value)} ${targetCurrencyWidget.value.name}" + (share?.let { "\n${formatShare(it)}" } ?: "")

    private fun formatValue(value: Double): String =
        RawMoney((value * 10.0.pow(digits)).roundToLong()).format(digits)

    private fun formatShare(value: Double?): String =
        value?.let { String.format(Locale.ROOT, "%.1f%%", if (abs(it) < 0.05) 0.0 else it) } ?: ""
}
