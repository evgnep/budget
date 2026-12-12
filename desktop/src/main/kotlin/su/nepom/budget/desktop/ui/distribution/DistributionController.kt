package su.nepom.budget.desktop.ui.distribution

import jakarta.inject.Inject
import javafx.application.Platform
import javafx.collections.FXCollections
import javafx.fxml.FXML
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonBar
import javafx.scene.control.ButtonType
import javafx.scene.control.ComboBox
import javafx.scene.control.DatePicker
import javafx.scene.control.Label
import javafx.scene.control.ListCell
import javafx.scene.control.ListView
import javafx.scene.control.ScrollPane
import javafx.scene.control.SplitPane
import javafx.scene.control.TextField
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import javafx.scene.layout.VBox
import javafx.stage.Stage
import javafx.util.StringConverter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.service.CurrenciesExchangeRatesAppService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.ui.WindowManager
import su.nepom.budget.desktop.ui.transaction.TransactionController
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.desktop.util.fx.setupFlexibleDateFormat
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.DistributionContent
import su.nepom.budget.event.PercentRule
import su.nepom.budget.event.Pool
import su.nepom.budget.event.Rate
import su.nepom.budget.event.RateSource
import su.nepom.budget.event.Row
import su.nepom.budget.event.Section
import su.nepom.budget.event.SectionKind
import su.nepom.budget.event.distributionDao
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.DistributionData
import su.nepom.budget.utils.DistributionDataException
import su.nepom.budget.utils.DistributionResult
import su.nepom.budget.utils.RateInfo
import su.nepom.budget.utils.applyDistributionPosting
import su.nepom.budget.utils.calculateDistribution
import su.nepom.budget.utils.deleteDistribution
import su.nepom.budget.utils.distributionRates
import su.nepom.budget.utils.distributionTransactions
import su.nepom.budget.utils.loadDistributionData
import su.nepom.budget.utils.planDistributionPosting
import su.nepom.budget.utils.usedCurrencies
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private const val NAME = "distribution"
private const val DEFAULT_SOURCE = "Распределяем"
private const val HIDDEN_CURRENCIES = "hiddenCurrencies"
private const val NEGATIVE_STYLE = "-fx-text-fill: #c0392b;"
private const val MARK_STYLE = "-fx-background-color: #fff3cd; -fx-background-radius: 3;"
private const val TEMPORARY_STYLE = "-fx-background-color: #ffd8a8; -fx-background-radius: 3;"
private val LIST_DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MM-yyyy")

/** Window of the distribution of the budget, see docs/distribution.md. */
@Suppress("unused")
class DistributionController @Inject constructor(
    private val dbService: DbService,
    private val ratesService: CurrenciesExchangeRatesAppService,
    private val windowManager: WindowManager,
    private val localSettingsService: LocalSettingsService,
) : StageAwareController, Disposable {

    @FXML private lateinit var splitPane: SplitPane
    @FXML private lateinit var documentsList: ListView<DistributionContent>
    @FXML private lateinit var newButton: Button
    @FXML private lateinit var copyButton: Button
    @FXML private lateinit var deleteButton: Button
    @FXML private lateinit var editorScroll: ScrollPane
    @FXML private lateinit var editorBox: VBox
    @FXML private lateinit var summaryLabel: Label
    @FXML private lateinit var messageLabel: Label
    @FXML private lateinit var saveButton: Button
    @FXML private lateinit var cancelButton: Button
    @FXML private lateinit var postButton: Button
    @FXML private lateinit var transactionsButton: Button
    @FXML private lateinit var refreshRatesButton: Button
    @FXML private lateinit var refreshPoolsButton: Button
    @FXML private lateinit var clearMarksButton: Button

    private lateinit var stage: Stage
    private val scope = CoroutineScope(Dispatchers.Default)

    private var current: DistributionContent? = null

    // the version in the db, null for a new document
    private var saved: DistributionContent? = null
    private var dirty = false
    private var rendering = false
    private var selectingProgrammatically = false

    private var data: DistributionData? = null
    private var format: DistributionFormat? = null
    private var calc: DistributionResult? = null
    private var problem: String? = null
    private var infos: Map<Uuid, RateInfo> = emptyMap()
    private var externalRates: CurrenciesExchangeRatesContent? = null
    private var externalRatesDate: kotlinx.datetime.LocalDate? = null

    private val session get() = dbService.session

    override fun initialize(stage: Stage) {
        this.stage = stage
        localSettingsService.bindSplitPane(stage, NAME, splitPane)
        stage.setOnCloseRequest { event ->
            if (!confirmDiscard()) event.consume()
        }

        documentsList.setCellFactory {
            object : ListCell<DistributionContent>() {
                override fun updateItem(item: DistributionContent?, empty: Boolean) {
                    super.updateItem(item, empty)
                    text = item?.let {
                        val mark = if (it.transactions.isEmpty()) "" else " - проведено"
                        "${it.title} (${it.date.toJavaLocalDate().format(LIST_DATE_FORMAT)})$mark"
                    }
                }
            }
        }
        documentsList.selectionModel.selectedItemProperty().addListener { _, old, new ->
            if (selectingProgrammatically || new == null) return@addListener
            if (!dirty) {
                open(new, new)
                return@addListener
            }
            // saving reloads the list, it can not be done while the selection is changing
            Platform.runLater {
                selectDocument(old)
                if (confirmDiscard()) {
                    val target = documentsList.items.firstOrNull { it.id == new.id } ?: new
                    selectDocument(target)
                    open(target, target)
                }
            }
        }
        newButton.setOnAction { if (confirmDiscard()) createNew(null) }
        copyButton.setOnAction {
            if (!confirmDiscard()) return@setOnAction
            // after the question: the selected document can be just saved
            val source = documentsList.selectionModel.selectedItem ?: saved
            if (source == null) message("Выберите документ в списке") else createNew(source)
        }
        deleteButton.setOnAction { deleteDocument() }
        saveButton.setOnAction { save() }
        cancelButton.setOnAction { cancelChanges() }
        postButton.setOnAction { post() }
        transactionsButton.setOnAction { openTransactions() }
        refreshRatesButton.setOnAction { refreshRates(keepManual = false) }
        refreshPoolsButton.setOnAction { refreshPools() }
        clearMarksButton.setOnAction { clearMarks() }

        loadDocuments()
        render()
    }

    override fun dispose() {
        scope.cancel()
    }

    // --- documents ---

    private fun loadDocuments() {
        val session = session ?: return
        val docs = session.distributionDao.getAll().sortedByDescending { it.date }
        documentsList.items = FXCollections.observableArrayList(docs)
    }

    private fun selectDocument(doc: DistributionContent?) {
        selectingProgrammatically = true
        try {
            val match = documentsList.items.firstOrNull { it.id == doc?.id }
            if (match == null) documentsList.selectionModel.clearSelection() else documentsList.selectionModel.select(match)
        } finally {
            selectingProgrammatically = false
        }
    }

    private fun open(doc: DistributionContent, savedVersion: DistributionContent?) {
        current = doc
        saved = savedVersion
        dirty = false
        message("")
        fetchExternalRates(doc.date) { recalc() }
    }

    /** True if the current document can be left: it has no changes, they are saved or not needed. */
    private fun confirmDiscard(): Boolean {
        if (!dirty) return true
        val yes = ButtonType("Да", ButtonBar.ButtonData.YES)
        val no = ButtonType("Нет", ButtonBar.ButtonData.NO)
        val cancel = ButtonType("Отмена", ButtonBar.ButtonData.CANCEL_CLOSE)
        val answer = Alert(Alert.AlertType.CONFIRMATION, "Есть несохранённые изменения. Сохранить?", yes, no, cancel)
            .showAndWait().orElse(cancel)
        return when (answer) {
            yes -> save()
            no -> true
            else -> false
        }
    }

    private fun cancelChanges() {
        val version = saved
        if (version == null) {
            current = null
            dirty = false
            message("")
            recalc()
        } else {
            open(version, version)
        }
    }

    private fun createNew(source: DistributionContent?) {
        val session = session ?: return
        val today = java.time.LocalDate.now().toKotlinLocalDate()
        val loaded = runAndShowError { session.loadDistributionData(today) }.getOrNull() ?: return
        val base = loaded.currencies.values.firstOrNull { it.officialCode.equals("rub", true) && !it.hidden }
            ?: loaded.currencies.values.firstOrNull { !it.hidden }
        if (base == null) {
            message("Нет валют")
            return
        }
        val doc = if (source != null) {
            source.copy(
                id = Uuid.generate(),
                date = today,
                title = defaultTitle(today),
                rates = emptyList(),
                // the amounts of the normal pool are calculated again from the rest of the source
                pools = source.pools.map { if (it.manual) it else it.copy(amounts = emptyMap()) },
                sections = source.sections.map { section ->
                    section.copy(rows = if (section.kind == SectionKind.DEBTS) emptyList() else section.rows.map {
                        it.copy(result = emptyMap(), toReview = it.temporary)
                    })
                },
                transfers = emptyList(),
                transactions = emptyList(),
            )
        } else {
            DistributionContent(
                id = Uuid.generate(),
                date = today,
                title = defaultTitle(today),
                baseCurrency = base.id,
                sourceArticle = loaded.article(DEFAULT_SOURCE)?.name ?: loaded.articles.firstOrNull()?.name.orEmpty(),
                pools = listOf(Pool("Основной")),
                sections = listOf(Section("Расходы", "Основной")),
            )
        }
        documentsList.selectionModel.clearSelection()
        current = doc
        saved = null
        dirty = true
        message("")
        fetchExternalRates(doc.date) {
            val data = loadData() ?: return@fetchExternalRates
            val rates = session.distributionRates(data, doc.baseCurrency, externalRates, emptyList(), false).map { it.rate }
            current = current?.copy(rates = rates)
            current = current?.let { it.copy(pools = data.defaultPools(it)) }
            recalc()
        }
    }

    private fun defaultTitle(date: kotlinx.datetime.LocalDate) =
        date.toJavaLocalDate().format(DateTimeFormatter.ofPattern("MM-yy"))

    private fun deleteDocument() {
        val doc = saved ?: run {
            current = null
            dirty = false
            documentsList.selectionModel.clearSelection()
            render()
            return
        }
        val session = session ?: return
        val live = session.distributionTransactions(doc)
        val withTransactions = if (live.isEmpty()) {
            if (!confirm("Удалить документ \"${doc.title}\"?")) return
            false
        } else {
            val yes = ButtonType("Удалить с операциями")
            val only = ButtonType("Только документ")
            val answer = Alert(
                Alert.AlertType.CONFIRMATION,
                "Документ \"${doc.title}\" связан с операциями (${live.size}). Удалить и их?",
                yes, only, ButtonType.CANCEL
            ).showAndWait().orElse(ButtonType.CANCEL)
            if (answer == ButtonType.CANCEL) return
            answer == yes
        }
        runAndShowError { session.deleteDistribution(doc, withTransactions) }.onSuccess {
            current = null
            saved = null
            dirty = false
            loadDocuments()
            recalc()
        }
    }

    // --- data and calculation ---

    private fun loadData(): DistributionData? {
        val doc = current ?: return null
        val session = session ?: return null
        return try {
            session.loadDistributionData(doc.date, doc.transactions.toSet()).also { data = it }
        } catch (e: DistributionDataException) {
            problem = e.message
            null
        }
    }

    private fun recalc() {
        problem = null
        calc = null
        val doc = current
        val session = session
        if (doc != null && session != null) {
            val data = loadData()
            if (data != null) {
                infos = runCatching {
                    session.distributionRates(data, doc.baseCurrency, externalRates, doc.rates, false)
                }.getOrDefault(emptyList()).associateBy { it.rate.currency }
                try {
                    calc = calculateDistribution(data.input(doc))
                } catch (e: IllegalStateException) {
                    problem = e.message?.replace("No rate for currency", "Нет курса для валюты")
                } catch (e: IllegalArgumentException) {
                    problem = e.message
                }
                format = DistributionFormat(data.currencies, doc.baseCurrency.uuid, hiddenNow(doc, data))
            }
        }
        render()
    }

    // --- currencies hidden by the user ---

    private var hiddenCurrencies: Set<Uuid>
        get() = localSettingsService.getString(NAME, HIDDEN_CURRENCIES).orEmpty()
            .split(',').filter { it.isNotEmpty() }.map { Uuid(it) }.toSet()
        set(value) = localSettingsService.setString(NAME, HIDDEN_CURRENCIES, value.joinToString(",") { it.id })

    private fun usedNow(doc: DistributionContent, data: DistributionData): Set<Uuid> {
        val source = data.article(doc.sourceArticle)
        return usedCurrencies(
            doc.pools,
            calc?.sections ?: doc.sections,
            calc?.transfers ?: doc.transfers,
            source?.let { data.articleRest(it).rests }.orEmpty(),
        ) + doc.baseCurrency.uuid
    }

    // a currency chosen to be hidden is still shown while the document has any amount in it
    private fun hiddenNow(doc: DistributionContent, data: DistributionData) = hiddenCurrencies - usedNow(doc, data)
    private fun fetchExternalRates(date: kotlinx.datetime.LocalDate, then: () -> Unit) {
        if (externalRatesDate == date) {
            then()
            return
        }
        scope.launch {
            val rates = runCatching { ratesService.ratesFor(date.toJavaLocalDate()) }.getOrNull()
            Platform.runLater {
                externalRates = rates
                externalRatesDate = date
                then()
            }
        }
    }

    private fun edit(change: (DistributionContent) -> DistributionContent) {
        if (rendering) return
        val doc = current ?: return
        current = change(doc)
        dirty = true
        recalc()
    }

    private fun refreshRates(keepManual: Boolean) {
        val doc = current ?: return
        val session = session ?: return
        fetchExternalRates(doc.date) {
            val data = loadData() ?: return@fetchExternalRates
            val rates = session.distributionRates(data, doc.baseCurrency, externalRates, doc.rates, keepManual).map { it.rate }
            edit { it.copy(rates = rates) }
        }
    }

    private fun refreshPools() {
        val data = loadData() ?: return
        edit { it.copy(pools = data.defaultPools(it)) }
    }

    private fun clearMarks() {
        edit { doc ->
            doc.copy(sections = doc.sections.map { s -> s.copy(rows = s.rows.map { it.copy(toReview = false) }) })
        }
    }

    // --- saving and posting ---

    private fun documentToSave(): DistributionContent? {
        val doc = current ?: return null
        val result = calc ?: return null
        return doc.copy(sections = result.sections, transfers = result.transfers)
    }

    // a posted document is saved only together with its transactions
    private fun save(): Boolean {
        if (calc == null) {
            message("Сохранить нельзя: " + (problem ?: "документ не рассчитан"))
            return false
        }
        return if (current?.transactions.isNullOrEmpty()) saveOnly() else post()
    }

    private fun saveOnly(): Boolean {
        val toSave = documentToSave() ?: return false
        val session = session ?: return false
        return runAndShowError { session.distributionDao.save(toSave) }
            .onSuccess { afterSave(toSave) }
            .isSuccess
    }

    private fun afterSave(doc: DistributionContent) {
        current = doc
        saved = doc
        dirty = false
        loadDocuments()
        selectDocument(doc)
        message("Сохранено")
        recalc()
    }

    private fun post(): Boolean {
        val toSave = documentToSave() ?: return false
        val data = data ?: return false
        val result = calc ?: return false
        val session = session ?: return false
        if (result.warnings.isNotEmpty() &&
            !confirm("Есть предупреждения:\n" + result.warnings.joinToString("\n") + "\n\nПродолжить?")
        ) return false
        if (toSave.sections.any { s -> s.rows.any { it.toReview } } &&
            !confirm("Остались строки с отметкой «проверить». Продолжить?")
        ) return false
        val plan = runAndShowError { session.planDistributionPosting(toSave, saved, data) }.getOrNull() ?: return false
        if (plan.changed > 0) {
            val edited = if (plan.editedByHand.isEmpty()) "" else
                "\nИз них изменены вручную: ${plan.editedByHand.size}. Эти правки будут потеряны."
            if (!confirm("Обновить ${plan.changed} операций?$edited")) return false
        }
        return runAndShowError { session.applyDistributionPosting(plan) }
            .onSuccess {
                afterSave(plan.document)
                message("Операции: создано ${plan.created}, обновлено ${plan.changed}")
            }
            .isSuccess
    }

    private fun openTransactions() {
        val doc = saved ?: return
        if (doc.transactions.isEmpty()) return
        windowManager.openTransactions(
            TransactionController.InitialFilter(emptySet(), null, null, doc.transactions.toSet())
        )
    }

    // --- rendering ---

    private fun message(text: String) {
        messageLabel.text = text
    }

    private fun confirm(question: String): Boolean =
        Alert(Alert.AlertType.CONFIRMATION, question, ButtonType.YES, ButtonType.NO)
            .showAndWait().orElse(ButtonType.NO) == ButtonType.YES

    private fun render() {
        val scrollPosition = editorScroll.vvalue
        rendering = true
        try {
            editorBox.children.clear()
            val doc = current
            val format = format
            val data = data
            val hasDoc = doc != null && format != null && data != null
            saveButton.isDisable = !hasDoc || calc == null
            cancelButton.isDisable = !dirty
            postButton.isDisable = !hasDoc || calc == null
            postButton.text = if (doc?.transactions?.isNotEmpty() == true) "Обновить операции" else "Провести"
            transactionsButton.isDisable = saved?.transactions.isNullOrEmpty()
            refreshRatesButton.isDisable = !hasDoc
            refreshPoolsButton.isDisable = !hasDoc
            val hasMarks = hasDoc && doc?.sections.orEmpty().any { s -> s.rows.any { it.toReview } }
            clearMarksButton.isVisible = hasMarks
            clearMarksButton.isManaged = hasMarks
            copyButton.isDisable = false
            deleteButton.isDisable = doc == null

            if (problem != null) editorBox.children.add(Label(problem).apply { style = NEGATIVE_STYLE; isWrapText = true })
            if (!hasDoc) {
                summaryLabel.text = ""
                if (doc == null && problem == null) editorBox.children.add(Label("Выберите документ или создайте новый"))
                return
            }
            editorBox.children.addAll(
                headerBox(doc!!, format!!, data!!),
                section("Курсы", ratesBox(doc, format, data)),
                section("Пулы", poolsBox(doc, format)),
            )
            val sections = calc?.sections ?: doc.sections
            sections.forEachIndexed { index, s -> editorBox.children.add(sectionBox(doc, format, data, s, index)) }
            editorBox.children.add(Button("Добавить секцию").apply { setOnAction { addSection(doc) } })
            val transfers = calc?.transfers ?: doc.transfers
            if (transfers.isNotEmpty()) {
                editorBox.children.add(section("Переводы валюты", VBox(3.0).apply {
                    transfers.forEach {
                        children.add(Label(
                            "${it.article}: ${format.money(it.from, it.fromAmount)} -> ${format.money(it.to, it.toAmount)}"
                        ))
                    }
                }))
            }
            summaryLabel.text = summaryText(doc, format)
            summaryLabel.style = if (calc?.warnings?.isNotEmpty() == true) NEGATIVE_STYLE else ""
        } finally {
            rendering = false
            Platform.runLater { editorScroll.vvalue = scrollPosition }
        }
    }

    private fun summaryText(doc: DistributionContent, format: DistributionFormat): String {
        val result = calc ?: return ""
        // a pool without sections has no other place for this text
        val lines = doc.pools.filter { pool -> result.sections.none { it.pool == pool.name } }
            .map { "Пул \"${it.name}\". ${unallocatedText(format, it.name)}" }
        return (lines + result.warnings.map { "Внимание: $it" }).joinToString("\n")
    }

    private fun unallocatedText(format: DistributionFormat, pool: String): String? {
        val result = calc ?: return null
        val left = result.unallocated[pool].orEmpty()
        val total = result.unallocatedBase[pool] ?: RawMoney.ZERO
        return "Не распределено: ${format.amounts(left).ifEmpty { "0" }} " +
            "(в ${format.symbol(format.base)}: ${format.money(format.base, total)})"
    }

    private fun section(title: String, content: Node) = VBox(4.0, Label(title).apply { style = "-fx-font-weight: bold;" }, content)

    private fun headerBox(doc: DistributionContent, format: DistributionFormat, data: DistributionData): Node {
        val titleField = TextField(doc.title).apply { prefColumnCount = 10 }
        val commit = {
            val text = titleField.text.trim()
            if (text != doc.title) edit { it.copy(title = text) }
        }
        titleField.setOnAction { commit() }
        titleField.focusedProperty().addListener { _, _, focused -> if (!focused) commit() }

        val datePicker = DatePicker(doc.date.toJavaLocalDate())
        datePicker.setupFlexibleDateFormat()
        datePicker.valueProperty().addListener { _, old, value ->
            if (rendering) return@addListener
            // wrong text gives no date, the previous one is kept
            if (value == null) {
                datePicker.value = old
                return@addListener
            }
            val date = value.toKotlinLocalDate()
            if (date == doc.date) return@addListener
            current = current?.copy(date = date)
            dirty = true
            fetchExternalRates(date) {
                val loaded = loadData()
                if (loaded != null) {
                    current = current?.let { it.copy(pools = loaded.defaultPools(it)) }
                    refreshRates(keepManual = true)
                }
            }
        }

        val baseBox = currencyCombo(format.ordered, doc.baseCurrency.uuid) { selected ->
            if (selected.id.uuid != doc.baseCurrency.uuid) {
                current = current?.copy(baseCurrency = selected.id, rates = emptyList())
                dirty = true
                refreshRates(keepManual = false)
            }
        }
        val articles = data.articles.map { it.name }
        val sourceBox = articleComboBox(articles, doc.sourceArticle) { name ->
            edit { it.copy(sourceArticle = name) }
        }
        return HBox(
            8.0, Label("Название"), titleField, Label("Дата"), datePicker,
            Label("Базовая валюта"), baseBox, Label("Источник"), sourceBox
        ).apply { alignment = Pos.CENTER_LEFT }
    }

    private fun currencyCombo(items: List<CurrencyContent>, selected: Uuid, onChange: (CurrencyContent) -> Unit) =
        ComboBox(FXCollections.observableArrayList(items)).apply {
            converter = object : StringConverter<CurrencyContent>() {
                override fun toString(value: CurrencyContent?) = value?.name.orEmpty()
                override fun fromString(string: String?): CurrencyContent? = null
            }
            value = items.firstOrNull { it.id.uuid == selected }
            valueProperty().addListener { _, _, value -> if (value != null && !rendering) onChange(value) }
        }

    private fun ratesBox(doc: DistributionContent, format: DistributionFormat, data: DistributionData): Node {
        val box = VBox(4.0)
        if (format.ordered.none { it.id.uuid != doc.baseCurrency.uuid }) return Label("Других валют нет")
        val used = usedNow(doc, data)
        format.visible.filter { it.id.uuid != doc.baseCurrency.uuid }.forEach { currency ->
            val id = currency.id.uuid
            val rate = doc.rates.firstOrNull { it.currency == id }
            val info = infos[id]
            // a rate less than 1 is shown the other way round: the price of 1 unit of the base currency
            val inverted = rate != null && rate.value < 1
            val (from, to) = if (inverted) doc.baseCurrency.uuid to id else id to doc.baseCurrency.uuid
            fun shown(value: Double) = format.number(round(if (inverted) 1 / value else value))
            val text = rate?.let { shown(it.value) }.orEmpty()
            val field = TextField(text).apply { prefColumnCount = 8 }
            val commit = {
                val value = field.text.replace(',', '.').trim().toDoubleOrNull()
                // the text is rounded, so the same text must not replace the exact rate
                if (field.text != text && value != null && value > 0) {
                    val exact = if (inverted) 1 / value else value
                    edit { d ->
                        d.copy(rates = d.rates.filter { it.currency != id } + Rate(id, exact, RateSource.MANUAL))
                    }
                }
            }
            field.setOnAction { commit() }
            field.focusedProperty().addListener { _, _, focused -> if (!focused) commit() }
            val sourceText = when (rate?.source) {
                RateSource.INTERNAL -> "внутренний"
                RateSource.EXTERNAL -> "внешний"
                RateSource.MANUAL -> "вручную"
                null -> "нет курса"
            }
            val line = HBox(
                    8.0,
                    Label("1 ${format.name(from)} =").apply { prefWidth = 150.0 },
                    field,
                    Label(format.symbol(to)).apply { prefWidth = 20.0 },
                    Label("($sourceText)").apply { prefWidth = 100.0 },
                    Label("внутренний: ${info?.internal?.let(::shown) ?: "-"}").apply { prefWidth = 160.0 },
                    Label("внешний: ${info?.external?.let(::shown) ?: "-"}").apply { prefWidth = 160.0 },
                ).apply { alignment = Pos.CENTER_LEFT }
            if (id !in used) {
                line.children.add(iconButton(Icon.HIDE, "Скрыть").apply {
                    setOnAction {
                        hiddenCurrencies = hiddenCurrencies + id
                        recalc()
                    }
                })
            }
            box.children.add(line)
        }
        if (format.visible.size < format.ordered.size) {
            box.children.add(Button("Показать все валюты").apply {
                setOnAction {
                    hiddenCurrencies = emptySet()
                    recalc()
                }
            })
        }
        return box
    }

    private fun round(value: Double) = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

    private fun poolsBox(doc: DistributionContent, format: DistributionFormat): Node {
        val box = VBox(4.0)
        doc.pools.forEachIndexed { index, pool ->
            box.children.add(
                HBox(
                    8.0,
                    Label(pool.name + if (pool.manual) " (ручной)" else "").apply { prefWidth = 220.0 },
                    Label(format.amounts(pool.amounts).ifEmpty { "0" }).apply { HBox.setHgrow(this, Priority.ALWAYS); maxWidth = Double.MAX_VALUE },
                    iconButton(Icon.EDIT, "Изменить").apply {
                        setOnAction {
                            val used = doc.pools.map { it.name }.toSet()
                            showPoolDialog(stage, format, pool, used)?.let { changed ->
                                edit { d ->
                                    d.copy(
                                        pools = d.pools.toMutableList().also { it[index] = changed },
                                        sections = d.sections.map { s -> if (s.pool == pool.name) s.copy(pool = changed.name) else s },
                                    )
                                }
                            }
                        }
                    },
                    iconButton(Icon.DELETE, "Удалить").apply {
                        isDisable = doc.sections.any { it.pool == pool.name }
                        setOnAction { edit { d -> d.copy(pools = d.pools.filterIndexed { i, _ -> i != index }) } }
                    },
                ).apply { alignment = Pos.CENTER_LEFT }
            )
        }
        box.children.add(Button("Добавить пул").apply {
            setOnAction {
                showPoolDialog(stage, format, null, doc.pools.map { it.name }.toSet())?.let { pool ->
                    edit { d -> d.copy(pools = d.pools + pool) }
                }
            }
        })
        return box
    }

    private fun addSection(doc: DistributionContent) {
        showSectionDialog(stage, doc.pools.map { it.name }, null)?.let { section ->
            edit { d -> d.copy(sections = d.sections + section) }
        }
    }

    private fun sectionBox(
        doc: DistributionContent,
        format: DistributionFormat,
        data: DistributionData,
        section: Section,
        index: Int,
    ): Node {
        val editable = index < doc.sections.size
        // the sum of percents of the whole pool, it can have several sections
        val percents = doc.sections.filter { it.pool == section.pool }
            .flatMap { it.rows }
            .mapNotNull { (it.rule as? PercentRule)?.percent?.toBigDecimal() }
        val percentSum =
            if (percents.isEmpty()) "" else " (${format.number(percents.sumOf { it }.toDouble())}%)"
        val title = Label("${section.title.ifEmpty { "Секция" }} - пул \"${section.pool}\"" + percentSum +
            if (section.kind == SectionKind.DEBTS) " (долги)" else "").apply { style = "-fx-font-weight: bold;" }
        val spacer = Region().apply { HBox.setHgrow(this, Priority.ALWAYS) }
        val header = HBox(8.0, title).apply { alignment = Pos.CENTER_LEFT }
        // what is left in the pool is written once, at its first section
        val sections = calc?.sections ?: doc.sections
        if (sections.indexOfFirst { it.pool == section.pool } == index) {
            unallocatedText(format, section.pool)?.let { header.children.add(Label(it)) }
        }
        header.children.add(spacer)
        if (editable) {
            val poolNames = doc.pools.map { it.name }
            if (section.kind == SectionKind.NORMAL) {
                header.children.add(iconButton(Icon.ADD, "Добавить строку").apply {
                    setOnAction {
                        val manual = doc.pools.firstOrNull { it.name == section.pool }?.manual == true
                        showRowDialog(stage, format, data.articles.map { it.name }, poolNames, manual, null)?.let { row ->
                            edit { d -> d.replaceSection(index) { it.copy(rows = it.rows + row) } }
                        }
                    }
                })
            }
            header.children.addAll(
                iconButton(Icon.EDIT, "Изменить").apply {
                    setOnAction {
                        showSectionDialog(stage, poolNames, doc.sections[index])?.let { changed ->
                            edit { d -> d.replaceSection(index) { changed } }
                        }
                    }
                },
                iconButton(Icon.UP, "Вверх").apply { isDisable = index == 0; setOnAction { edit { it.moveSection(index, -1) } } },
                iconButton(Icon.DOWN, "Вниз").apply {
                    isDisable = index >= doc.sections.size - 1
                    setOnAction { edit { it.moveSection(index, 1) } }
                },
                iconButton(Icon.DELETE, "Удалить").apply {
                    setOnAction {
                        if (section.rows.isEmpty() || confirm("Удалить секцию вместе со строками?")) {
                            edit { d -> d.copy(sections = d.sections.filterIndexed { i, _ -> i != index }) }
                        }
                    }
                },
            )
        }
        val rows = VBox(2.0)
        section.rows.forEachIndexed { rowIndex, row -> rows.children.add(rowBox(doc, format, data, section, index, row, rowIndex, editable)) }
        return VBox(4.0, header, rows).apply {
            padding = Insets(6.0)
            style = "-fx-border-color: #cccccc; -fx-border-radius: 4;"
        }
    }

    private fun rowBox(
        doc: DistributionContent,
        format: DistributionFormat,
        data: DistributionData,
        section: Section,
        sectionIndex: Int,
        row: Row,
        rowIndex: Int,
        editable: Boolean,
    ): Node {
        val baseTotal = baseOf(doc, format, row.result)
        val flags = buildString {
            if (row.temporary) append(" [временный]")
            if (row.toReview) append(" [проверить]")
        }
        val box = HBox(
            8.0,
            Label(row.article.ifEmpty { "(между пулами)" } + flags).apply {
                prefWidth = 240.0
                if (row.temporary) style = TEMPORARY_STYLE
            },
            Label(format.rule(row.rule)).apply { prefWidth = 200.0 },
            Label(format.amounts(row.result).ifEmpty { "0" }).apply {
                HBox.setHgrow(this, Priority.ALWAYS)
                maxWidth = Double.MAX_VALUE
            },
            Label(format.money(format.base, baseTotal)).apply { prefWidth = 130.0; alignment = Pos.CENTER_RIGHT },
        ).apply {
            alignment = Pos.CENTER_LEFT
            if (row.toReview) style = MARK_STYLE
        }
        if (row.comment.isNotEmpty()) box.children.add(Label("- ${row.comment}"))
        if (editable && section.kind == SectionKind.NORMAL) {
            val manual = doc.pools.firstOrNull { it.name == section.pool }?.manual == true
            box.children.addAll(
                iconButton(Icon.EDIT, "Изменить").apply {
                    setOnAction {
                        showRowDialog(stage, format, data.articles.map { it.name }, doc.pools.map { it.name }, manual, row)?.let { changed ->
                            edit { d -> d.replaceSection(sectionIndex) { s -> s.copy(rows = s.rows.toMutableList().also { it[rowIndex] = changed }) } }
                        }
                    }
                },
                iconButton(Icon.UP, "Вверх").apply {
                    isDisable = rowIndex == 0
                    setOnAction { edit { d -> d.replaceSection(sectionIndex) { it.moveRow(rowIndex, -1) } } }
                },
                iconButton(Icon.DOWN, "Вниз").apply {
                    isDisable = rowIndex >= section.rows.size - 1
                    setOnAction { edit { d -> d.replaceSection(sectionIndex) { it.moveRow(rowIndex, 1) } } }
                },
                iconButton(Icon.DELETE, "Удалить").apply {
                    setOnAction {
                        edit { d -> d.replaceSection(sectionIndex) { s -> s.copy(rows = s.rows.filterIndexed { i, _ -> i != rowIndex }) } }
                    }
                },
            )
        }
        return box
    }

    private fun baseOf(doc: DistributionContent, format: DistributionFormat, amounts: Map<Uuid, RawMoney>): RawMoney {
        var total = 0L
        for ((currency, money) in amounts) {
            if (currency == doc.baseCurrency.uuid) {
                total += money.value
                continue
            }
            val rate = doc.rates.firstOrNull { it.currency == currency }?.value ?: continue
            total += BigDecimal.valueOf(money.value, format.digits(currency)).multiply(BigDecimal.valueOf(rate))
                .movePointRight(format.digits(doc.baseCurrency.uuid)).setScale(0, RoundingMode.HALF_UP).toLong()
        }
        return RawMoney(total)
    }

    private fun DistributionContent.replaceSection(index: Int, change: (Section) -> Section) =
        copy(sections = sections.toMutableList().also { it[index] = change(it[index]) })

    private fun DistributionContent.moveSection(index: Int, shift: Int) =
        copy(sections = sections.toMutableList().also { java.util.Collections.swap(it, index, index + shift) })

    private fun Section.moveRow(index: Int, shift: Int) =
        copy(rows = rows.toMutableList().also { java.util.Collections.swap(it, index, index + shift) })
}
