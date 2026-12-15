package su.nepom.budget.desktop.ui.account

import jakarta.inject.Inject
import javafx.beans.InvalidationListener
import javafx.beans.WeakInvalidationListener
import javafx.beans.property.Property
import javafx.beans.property.SimpleObjectProperty
import javafx.collections.FXCollections
import javafx.collections.transformation.FilteredList
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.CheckBox
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.ListView
import javafx.scene.control.TableColumn
import javafx.scene.control.TableView
import javafx.scene.control.TextArea
import javafx.scene.control.TextField
import javafx.scene.control.Tooltip
import javafx.scene.control.cell.TextFieldTableCell
import javafx.scene.layout.ColumnConstraints
import javafx.scene.layout.GridPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.Region
import javafx.scene.layout.VBox
import javafx.util.StringConverter
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.model.CurrencyObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.TagGroupService
import su.nepom.budget.desktop.ui.filter.TagGroupFilterWidget
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.FormDriver
import su.nepom.budget.db.dao.AccountDao
import su.nepom.budget.event.AccountBudget
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.DailyAllowance
import su.nepom.budget.event.Reserve
import su.nepom.budget.event.RevisionPeriod
import su.nepom.budget.event.RevisionSchedule
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.InterestRole
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.RestMark
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toRawMoneyOrNull
import java.net.URL
import java.time.LocalDate
import java.util.*
import kotlin.jvm.optionals.getOrNull

@Suppress("unused", "UNCHECKED_CAST")
class AccountDetailController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val tagGroupService: TagGroupService,
    private val localSettingsService: LocalSettingsService,
) : Controller, Initializable {

    private companion object {
        const val NAME = "accountDetail"
        const val NOT_SPECIFIED = ""
    }

    private val visibleCurrencies = FilteredList(currencyService.currencies) { !it.content.hidden }

    @FXML
    private lateinit var idTextField: TextField

    @FXML
    private lateinit var cancelButton: Button

    @FXML
    private lateinit var okButton: Button

    @FXML
    private lateinit var nameTextField: TextField

    @FXML
    private lateinit var descriptionTextField: TextField

    @FXML
    private lateinit var aiDescriptionTextArea: TextArea

    @FXML
    private lateinit var currencyComboBox: ComboBox<CurrencyObservable>

    @FXML
    private lateinit var kindComboBox: ComboBox<AccountKind>

    @FXML
    private lateinit var pairCurrencyLabel: Label

    @FXML
    private lateinit var pairCurrencyBox: HBox

    @FXML
    private lateinit var pairCurrencyComboBox: ComboBox<CurrencyObservable>

    @FXML
    private lateinit var clearPairCurrencyButton: Button

    @FXML
    private lateinit var pairStatusLabel: Label

    @FXML
    private lateinit var hiddenCheckbox: CheckBox

    @FXML
    private lateinit var restMarkComboBox: ComboBox<RestMark>

    @FXML
    private lateinit var coverOverspendCheckbox: CheckBox

    @FXML
    private lateinit var excludeFromCoverageCheckbox: CheckBox

    @FXML
    private lateinit var coveragePriorityBox: HBox

    @FXML
    private lateinit var coveragePriorityField: TextField

    @FXML
    private lateinit var interestRoleBox: HBox

    @FXML
    private lateinit var interestRoleComboBox: ComboBox<InterestRole>

    @FXML
    private lateinit var tagsEditorBox: VBox

    @FXML
    private lateinit var tagGroupsGrid: GridPane

    @FXML
    private lateinit var tagsListView: ListView<String>

    @FXML
    private lateinit var tagInputComboBox: ComboBox<String>

    @FXML
    private lateinit var addTagButton: Button

    @FXML
    private lateinit var removeTagButton: Button

    @FXML
    private lateinit var groupPathField: TextField

    @FXML
    private lateinit var orderNoField: TextField

    @FXML
    private lateinit var creditLimitField: TextField

    @FXML
    private lateinit var budgetSectionLabel: Label

    @FXML
    private lateinit var budgetEditorBox: VBox

    @FXML
    private lateinit var replenishDayField: TextField

    @FXML
    private lateinit var allowancesTable: TableView<PeriodRow>

    @FXML
    private lateinit var allowanceAmountColumn: TableColumn<PeriodRow, String>

    @FXML
    private lateinit var allowanceFromColumn: TableColumn<PeriodRow, String>

    @FXML
    private lateinit var allowanceToColumn: TableColumn<PeriodRow, String>

    @FXML
    private lateinit var addAllowanceButton: Button

    @FXML
    private lateinit var removeAllowanceButton: Button

    @FXML
    private lateinit var reservesTable: TableView<PeriodRow>

    @FXML
    private lateinit var reserveAmountColumn: TableColumn<PeriodRow, String>

    @FXML
    private lateinit var reserveFromColumn: TableColumn<PeriodRow, String>

    @FXML
    private lateinit var reserveToColumn: TableColumn<PeriodRow, String>

    @FXML
    private lateinit var addReserveButton: Button

    @FXML
    private lateinit var removeReserveButton: Button

    @FXML
    private lateinit var ownerTextField: TextField

    @FXML
    private lateinit var revisionSectionLabel: Label

    @FXML
    private lateinit var revisionEditorBox: HBox

    @FXML
    private lateinit var revisionPeriodComboBox: ComboBox<RevisionPeriod?>

    @FXML
    private lateinit var revisionDayOfWeekBox: HBox

    @FXML
    private lateinit var revisionDayOfWeekComboBox: ComboBox<DayOfWeek>

    @FXML
    private lateinit var revisionMonthInQuarterBox: HBox

    @FXML
    private lateinit var revisionMonthInQuarterComboBox: ComboBox<Int>

    @FXML
    private lateinit var revisionDayOfMonthBox: HBox

    @FXML
    private lateinit var revisionDayOfMonthField: TextField

    private class PeriodRow(amount: String, from: LocalDate?, to: LocalDate?) {
        val amount = SimpleObjectProperty(this, "amount", amount)
        val from = SimpleObjectProperty(this, "from", from)
        val to = SimpleObjectProperty(this, "to", to)
    }

    // pairCurrency candidates: visible currencies minus the account's own currency
    private lateinit var pairCurrencyCandidates: FilteredList<CurrencyObservable>

    private val tagsProperty = SimpleObjectProperty<Set<String>>(this, "tags", emptySet())

    private val budgetProperty = SimpleObjectProperty(this, "budget", AccountBudget.EMPTY)
    private val allowanceRows = FXCollections.observableArrayList<PeriodRow>()
    private val reserveRows = FXCollections.observableArrayList<PeriodRow>()
    private var populatingBudget = false
    private var rebuildingBudget = false

    private val revisionScheduleProperty = SimpleObjectProperty(this, "revisionSchedule", RevisionSchedule.EMPTY)
    private var populatingRevisionSchedule = false
    private var rebuildingRevisionSchedule = false

    lateinit var formDriver: FormDriver<*, AccountObservable>
        private set

    private val currencyConverter = object : StringConverter<CurrencyObservable>() {
        override fun toString(currency: CurrencyObservable?) = currency?.content?.name ?: ""
        override fun fromString(string: String?): CurrencyObservable? = null
    }

    private val kindConverter = object : StringConverter<AccountKind>() {
        override fun toString(kind: AccountKind?) = kind?.label ?: ""
        override fun fromString(string: String?): AccountKind? = null
    }

    private val restMarkConverter = object : StringConverter<RestMark>() {
        override fun toString(mark: RestMark?) = restMarkText(mark)
        override fun fromString(string: String?): RestMark? = null
    }

    private val interestRoleConverter = object : StringConverter<InterestRole>() {
        override fun toString(role: InterestRole?) = role?.label ?: ""
        override fun fromString(string: String?): InterestRole? = null
    }

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        currencyComboBox.items = visibleCurrencies
        currencyComboBox.converter = currencyConverter
        kindComboBox.items = FXCollections.observableArrayList(*AccountKind.entries.toTypedArray())
        kindComboBox.converter = kindConverter
        restMarkComboBox.items = FXCollections.observableArrayList(*RestMark.entries.toTypedArray())
        restMarkComboBox.converter = restMarkConverter

        setupTagsEditor()
        setupBudgetEditor()
        setupRevisionEditor()
        setupPairCurrencyEditor()
        setupInterestRoleEditor()
        localSettingsService.bindTableColumns(NAME, allowancesTable)
        localSettingsService.bindTableColumns(NAME, reservesTable)

        formDriver = FormDriver.builder(
            okButton,
            cancelButton,
            accountService.accountFactory,
            dbService.sessionProperty)
            .idField(idTextField)
            .field(
                "name",
                nameTextField,
                nameTextField.textProperty(),
                { it?.content?.name ?: "" },
                { name = it }) {
                withMethod {
                    if (nameTextField.text.isEmpty()) it.error("Название не должно быть пустым")
                }.immediateClear()
            }
            .field(
                "description",
                descriptionTextField,
                descriptionTextField.textProperty(),
                { it?.content?.description ?: "" },
                { description = it })
            .field(
                "aiDescription",
                aiDescriptionTextArea,
                aiDescriptionTextArea.textProperty(),
                { it?.content?.aiDescription ?: "" },
                { aiDescription = it.trim() })
            .field(
                "currency",
                currencyComboBox,
                currencyComboBox.valueProperty() as Property<CurrencyObservable?>,
                { account -> account?.content?.currency?.let { currencyService.currencies[it.uuid] } },
                { currency = it?.content?.id ?: CurrencyId(Uuid.NULL) },
                disabledInEditMode = true) {
                withMethod {
                    if (currencyComboBox.value == null) it.error("Выберите валюту")
                }.immediateClear()
            }
            .field(
                "kind",
                kindComboBox,
                kindComboBox.valueProperty(),
                { it?.content?.kind ?: AccountKind.MONEY },
                { kind = it },
                disabledInEditMode = true)
            .field(
                "pairCurrency",
                pairCurrencyComboBox,
                pairCurrencyComboBox.valueProperty() as Property<CurrencyObservable?>,
                { account -> account?.content?.pairCurrency?.let { currencyService.currencies[it.uuid] } },
                { pairCurrency = it?.content?.id })
            .field(
                "hidden",
                hiddenCheckbox,
                hiddenCheckbox.selectedProperty(),
                { it?.content?.hidden ?: false },
                { hidden = it })
            .field(
                "restMark",
                restMarkComboBox,
                restMarkComboBox.valueProperty(),
                { it?.content?.restMark ?: RestMark.OFF },
                { restMark = it ?: RestMark.OFF })
            .field(
                "interestRole",
                interestRoleComboBox,
                interestRoleComboBox.valueProperty(),
                { it?.content?.interestRole ?: InterestRole.NONE },
                { interestRole = it ?: InterestRole.NONE })
            .field(
                "coverOverspend",
                coverOverspendCheckbox,
                coverOverspendCheckbox.selectedProperty(),
                { it?.content?.coverOverspend ?: false },
                { coverOverspend = it })
            .field(
                "excludeFromCoverage",
                excludeFromCoverageCheckbox,
                excludeFromCoverageCheckbox.selectedProperty(),
                { it?.content?.excludeFromCoverage ?: false },
                { excludeFromCoverage = it })
            .field(
                "coveragePriority",
                coveragePriorityField,
                coveragePriorityField.textProperty(),
                { (it?.content?.coveragePriority ?: 0).toString() },
                { coveragePriority = if (kindComboBox.value == AccountKind.BUDGET) it.trim().toIntOrNull() ?: 0 else 0 }) {
                withMethod {
                    val value = coveragePriorityField.text.trim().toIntOrNull()
                    if (kindComboBox.value == AccountKind.BUDGET && (value == null || value < 0)) {
                        it.error("Приоритет обеспечения должен быть целым числом от 0")
                    }
                }.dependsOn("kind", kindComboBox.valueProperty()).immediateClear()
            }
            .field(
                "groupPath",
                groupPathField,
                groupPathField.textProperty(),
                { it?.content?.groupPath?.joinToString("/") ?: "" },
                { groupPath = parseGroupPath(it) })
            .field(
                "orderNo",
                orderNoField,
                orderNoField.textProperty(),
                { (it?.content?.orderNo ?: 0).toString() },
                { orderNo = it.trim().toIntOrNull() ?: 0 }) {
                withMethod {
                    if (orderNoField.text.trim().toIntOrNull() == null) {
                        it.error("Номер по порядку должен быть целым числом")
                    }
                }.immediateClear()
            }
            .field(
                "creditLimit",
                creditLimitField,
                creditLimitField.textProperty(),
                { formatCreditLimit(it?.content?.creditLimit) },
                { creditLimit = it.trim().toRawMoneyOrNull(currencyDigits()) ?: RawMoney.ZERO }) {
                withMethod {
                    val text = creditLimitField.text.trim()
                    if (text.isNotEmpty() && text.toRawMoneyOrNull(currencyDigits()) == null) {
                        it.error("Некорректный кредитный лимит")
                    }
                }.immediateClear()
            }
            .field(
                "tags",
                tagsEditorBox,
                tagsProperty,
                { it?.content?.tags ?: emptySet() },
                { tags = it })
            .field(
                "owner",
                ownerTextField,
                ownerTextField.textProperty(),
                { it?.content?.owner ?: "" },
                { owner = it.trim().ifBlank { null } })
            .field(
                "budget",
                budgetEditorBox,
                budgetProperty,
                { it?.content?.budget ?: AccountBudget.EMPTY },
                { budget = it }) {
                withMethod { ctx -> validateBudget().forEach { ctx.error(it) } }.immediate()
            }
            .field(
                "revisionSchedule",
                revisionEditorBox,
                revisionScheduleProperty,
                { it?.content?.revisionSchedule ?: RevisionSchedule.EMPTY },
                { revisionSchedule = it }) {
                withMethod { ctx -> validateRevisionSchedule().forEach { ctx.error(it) } }.immediate()
            }
            .build()
    }

    // called by the host form to keep the currency list in sync with its "show hidden" filter
    fun setShowHiddenCurrencies(showHidden: Boolean) {
        visibleCurrencies.setPredicate { showHidden || !it.content.hidden }
    }

    // edit a version inside the conflict-resolution dialog: OK returns the content, no DB write
    fun editForConflict(
        content: AccountContent,
        onAccept: (AccountContent) -> Unit,
        onCancel: () -> Unit,
    ) {
        setShowHiddenCurrencies(true)
        formDriver.contentSink = { onAccept(it as AccountContent) }
        formDriver.cancelSink = onCancel
        formDriver.editItem(AccountObservable(content, RawMoney.ZERO, currencyService.currencies))
    }

    // show a past version of an account (from the history form), view only
    fun showReadOnly(content: AccountContent) {
        // make sure the account's currency is in the combo list even if it is hidden now
        setShowHiddenCurrencies(true)
        formDriver.showReadOnly(AccountObservable(content, RawMoney.ZERO, currencyService.currencies))
        // keep the tag list usable for selection/copy, just hide the editing controls
        tagsEditorBox.isDisable = false
        tagGroupsGrid.isDisable = true
        listOf(
            tagInputComboBox, addTagButton, removeTagButton,
            addAllowanceButton, removeAllowanceButton, addReserveButton, removeReserveButton,
        ).forEach {
            it.isVisible = false
            it.isManaged = false
        }
        replenishDayField.isEditable = false
        allowancesTable.isEditable = false
        reservesTable.isEditable = false
    }

    // --- budget editor (only for BUDGET accounts, see docs/budget.md) ---

    private fun setupBudgetEditor() {
        allowancesTable.items = allowanceRows
        reservesTable.items = reserveRows
        allowancesTable.isEditable = true
        reservesTable.isEditable = true
        setupPeriodColumns(allowanceAmountColumn, allowanceFromColumn, allowanceToColumn)
        setupPeriodColumns(reserveAmountColumn, reserveFromColumn, reserveToColumn)

        addAllowanceButton.setOnAction { allowanceRows.add(PeriodRow("", null, null)); rebuildBudget() }
        removeAllowanceButton.setOnAction {
            allowancesTable.selectionModel.selectedItem?.let { allowanceRows.remove(it) }
            rebuildBudget()
        }
        addReserveButton.setOnAction { reserveRows.add(PeriodRow("", null, null)); rebuildBudget() }
        removeReserveButton.setOnAction {
            reservesTable.selectionModel.selectedItem?.let { reserveRows.remove(it) }
            rebuildBudget()
        }
        replenishDayField.textProperty().addListener { _, _, _ -> rebuildBudget() }

        // repopulate widgets only on external sets (form load), not on our own rebuildBudget
        budgetProperty.addListener { _, _, value ->
            if (!populatingBudget && !rebuildingBudget) populateBudgetWidgets(value ?: AccountBudget.EMPTY)
        }
        kindComboBox.valueProperty().addListener { _, _, kind -> updateBudgetSectionVisibility(kind) }
        updateBudgetSectionVisibility(kindComboBox.value)
    }

    // --- revision (balance check) schedule editor, MONEY accounts only, see docs/account-check.md ---

    private val revisionPeriodConverter = object : StringConverter<RevisionPeriod?>() {
        override fun toString(period: RevisionPeriod?) = revisionPeriodText(period)
        override fun fromString(string: String?): RevisionPeriod? = null
    }

    private val dayOfWeekConverter = object : StringConverter<DayOfWeek>() {
        override fun toString(day: DayOfWeek?) = day?.let { dayOfWeekText(it) } ?: ""
        override fun fromString(string: String?): DayOfWeek? = null
    }

    private fun setupRevisionEditor() {
        revisionPeriodComboBox.items = FXCollections.observableArrayList(null, *RevisionPeriod.entries.toTypedArray())
        revisionPeriodComboBox.converter = revisionPeriodConverter
        revisionDayOfWeekComboBox.items = FXCollections.observableArrayList(*DayOfWeek.entries.toTypedArray())
        revisionDayOfWeekComboBox.converter = dayOfWeekConverter
        revisionMonthInQuarterComboBox.items = FXCollections.observableArrayList(1, 2, 3)

        listOf(
            revisionPeriodComboBox.valueProperty(),
            revisionDayOfWeekComboBox.valueProperty(),
            revisionMonthInQuarterComboBox.valueProperty(),
        ).forEach { it.addListener { _, _, _ -> rebuildRevisionSchedule() } }
        revisionDayOfMonthField.textProperty().addListener { _, _, _ -> rebuildRevisionSchedule() }
        revisionPeriodComboBox.valueProperty().addListener { _, _, period -> updateRevisionSubfieldsVisibility(period) }
        updateRevisionSubfieldsVisibility(revisionPeriodComboBox.value)

        // repopulate widgets only on external sets (form load), not on our own rebuildRevisionSchedule
        revisionScheduleProperty.addListener { _, _, value ->
            if (!populatingRevisionSchedule && !rebuildingRevisionSchedule) populateRevisionWidgets(value ?: RevisionSchedule.EMPTY)
        }
        kindComboBox.valueProperty().addListener { _, _, kind -> updateRevisionSectionVisibility(kind) }
        updateRevisionSectionVisibility(kindComboBox.value)
    }

    private fun updateRevisionSubfieldsVisibility(period: RevisionPeriod?) {
        fun show(box: HBox, visible: Boolean) {
            box.isVisible = visible
            box.isManaged = visible
        }
        show(revisionDayOfWeekBox, period == RevisionPeriod.WEEK)
        show(revisionMonthInQuarterBox, period == RevisionPeriod.QUARTER)
        show(revisionDayOfMonthBox, period == RevisionPeriod.MONTH || period == RevisionPeriod.QUARTER)
    }

    private fun updateRevisionSectionVisibility(kind: AccountKind?) {
        val show = kind == AccountKind.MONEY
        listOf(revisionSectionLabel, revisionEditorBox).forEach {
            it.isVisible = show
            it.isManaged = show
        }
    }

    private fun rebuildRevisionSchedule() {
        if (populatingRevisionSchedule) return
        rebuildingRevisionSchedule = true
        try {
            revisionScheduleProperty.set(revisionScheduleFromWidgets())
        } finally {
            rebuildingRevisionSchedule = false
        }
    }

    private fun revisionScheduleFromWidgets(): RevisionSchedule =
        RevisionSchedule(
            period = revisionPeriodComboBox.value,
            dayOfWeek = revisionDayOfWeekComboBox.value,
            dayOfMonth = revisionDayOfMonthField.text?.trim()?.toIntOrNull(),
            monthInQuarter = revisionMonthInQuarterComboBox.value,
        )

    private fun populateRevisionWidgets(schedule: RevisionSchedule) {
        populatingRevisionSchedule = true
        try {
            revisionPeriodComboBox.value = schedule.period
            revisionDayOfWeekComboBox.value = schedule.dayOfWeek
            revisionMonthInQuarterComboBox.value = schedule.monthInQuarter
            revisionDayOfMonthField.text = schedule.dayOfMonth?.toString() ?: ""
            updateRevisionSubfieldsVisibility(schedule.period)
        } finally {
            populatingRevisionSchedule = false
        }
    }

    private fun validateRevisionSchedule(): List<String> {
        val period = revisionPeriodComboBox.value ?: return emptyList()
        val problems = mutableListOf<String>()
        if (period == RevisionPeriod.WEEK && revisionDayOfWeekComboBox.value == null) {
            problems.add("Укажите день недели для ревизии")
        }
        if (period == RevisionPeriod.QUARTER && revisionMonthInQuarterComboBox.value == null) {
            problems.add("Укажите месяц квартала для ревизии")
        }
        if (period == RevisionPeriod.MONTH || period == RevisionPeriod.QUARTER) {
            val dayText = revisionDayOfMonthField.text?.trim().orEmpty()
            if (dayText.toIntOrNull()?.let { it in 1..28 } != true) {
                problems.add("День месяца для ревизии должен быть числом 1-28")
            }
        }
        return problems
    }

    private fun revisionPeriodText(period: RevisionPeriod?): String = when (period) {
        null -> "Не задано"
        RevisionPeriod.DAY -> "Ежедневно"
        RevisionPeriod.WEEK -> "Еженедельно"
        RevisionPeriod.MONTH -> "Ежемесячно"
        RevisionPeriod.QUARTER -> "Ежеквартально"
    }

    private fun dayOfWeekText(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "Понедельник"
        DayOfWeek.TUESDAY -> "Вторник"
        DayOfWeek.WEDNESDAY -> "Среда"
        DayOfWeek.THURSDAY -> "Четверг"
        DayOfWeek.FRIDAY -> "Пятница"
        DayOfWeek.SATURDAY -> "Суббота"
        DayOfWeek.SUNDAY -> "Воскресенье"
    }

    // --- pair currency editor (currency exchange accounts pairing, see budget.md) ---

    private fun setupPairCurrencyEditor() {
        pairCurrencyComboBox.converter = currencyConverter
        pairCurrencyCandidates = FilteredList(visibleCurrencies) { it != currencyComboBox.value }
        pairCurrencyComboBox.items = pairCurrencyCandidates
        currencyComboBox.valueProperty().addListener { _, _, cur ->
            pairCurrencyCandidates.setPredicate { it != cur }
        }
        clearPairCurrencyButton.setOnAction { pairCurrencyComboBox.value = null }
        // pairCurrency only makes sense for BUDGET accounts - clear it when the kind changes away
        kindComboBox.valueProperty().addListener { _, _, kind ->
            updatePairCurrencyVisibility(kind)
            if (kind != AccountKind.BUDGET) pairCurrencyComboBox.value = null
        }
        updatePairCurrencyVisibility(kindComboBox.value)
        listOf(currencyComboBox.valueProperty(), pairCurrencyComboBox.valueProperty())
            .forEach { it.addListener { _, _, _ -> refreshPairStatus() } }
        refreshPairStatus()
    }

    private fun updatePairCurrencyVisibility(kind: AccountKind?) {
        val show = kind == AccountKind.BUDGET
        listOf(pairCurrencyLabel, pairCurrencyBox).forEach {
            it.isVisible = show
            it.isManaged = show
        }
    }

    // shows the resolved pair account (or an error) for the currently selected currency / pairCurrency,
    // even before saving - a live preview of what getCurrencyExchangeAccounts would return
    private fun refreshPairStatus() {
        val currency = currencyComboBox.value?.content?.id
        val pairCurrency = pairCurrencyComboBox.value?.content?.id
        val session = dbService.sessionProperty.value
        if (currency == null || pairCurrency == null || session == null) {
            pairStatusLabel.text = ""
            return
        }
        pairStatusLabel.text = when (val result = session.accountDao.getCurrencyExchangeAccounts(currency, pairCurrency)) {
            is AccountDao.CurrencyExchangeAccount.Success -> "Парный счёт: ${result.two.name}"
            AccountDao.CurrencyExchangeAccount.NotFound -> ""
            AccountDao.CurrencyExchangeAccount.Failure.NO_PAIR -> "Нет парного счёта с обратной настройкой"
            AccountDao.CurrencyExchangeAccount.Failure.TOO_MANY_PAIRS -> "Настроено больше одной пары для этих валют"
        }
    }

    // --- role in the distribution of interest, BUDGET accounts only, see docs/interest.md ---

    private fun setupInterestRoleEditor() {
        interestRoleComboBox.items = FXCollections.observableArrayList(*InterestRole.entries.toTypedArray())
        interestRoleComboBox.converter = interestRoleConverter
        kindComboBox.valueProperty().addListener { _, _, kind ->
            updateInterestRoleVisibility(kind)
            if (kind != AccountKind.BUDGET) {
                interestRoleComboBox.value = InterestRole.NONE
                coverOverspendCheckbox.isSelected = false
                coveragePriorityField.text = "0"
            }
        }
        updateInterestRoleVisibility(kindComboBox.value)
    }

    private fun updateInterestRoleVisibility(kind: AccountKind?) {
        val show = kind == AccountKind.BUDGET
        interestRoleBox.isVisible = show
        interestRoleBox.isManaged = show
        coverOverspendCheckbox.isVisible = show
        coverOverspendCheckbox.isManaged = show
        coveragePriorityBox.isVisible = show
        coveragePriorityBox.isManaged = show
    }

    private fun setupPeriodColumns(
        amountCol: TableColumn<PeriodRow, String>,
        fromCol: TableColumn<PeriodRow, String>,
        toCol: TableColumn<PeriodRow, String>,
    ) {
        amountCol.setCellValueFactory { it.value.amount }
        amountCol.cellFactory = TextFieldTableCell.forTableColumn()
        amountCol.setOnEditCommit { e ->
            e.rowValue?.let { it.amount.set(e.newValue.orEmpty().trim()); rebuildBudget() }
        }
        fromCol.setCellValueFactory { SimpleObjectProperty(it.value.from.get()?.toString() ?: "") }
        fromCol.cellFactory = TextFieldTableCell.forTableColumn()
        fromCol.setOnEditCommit { e ->
            e.rowValue?.let { it.from.set(parseDateOrNull(e.newValue)); rebuildBudget() }
        }
        toCol.setCellValueFactory { SimpleObjectProperty(it.value.to.get()?.toString() ?: "") }
        toCol.cellFactory = TextFieldTableCell.forTableColumn()
        toCol.setOnEditCommit { e ->
            e.rowValue?.let { it.to.set(parseDateOrNull(e.newValue)); rebuildBudget() }
        }
    }

    private fun parseDateOrNull(text: String?): LocalDate? {
        val t = text?.trim().orEmpty()
        return if (t.isEmpty()) null else runCatching { LocalDate.parse(t) }.getOrNull()
    }

    private fun currencyDigits(): Int = currencyComboBox.value?.content?.digitsAfterPoint ?: 2

    private fun formatCreditLimit(value: RawMoney?): String =
        if (value == null || value.value == 0L) "" else value.format(currencyDigits())

    private fun rebuildBudget() {
        if (populatingBudget) return
        val digits = currencyDigits()
        rebuildingBudget = true
        try {
            budgetProperty.set(budgetFromWidgets(digits))
        } finally {
            rebuildingBudget = false
        }
    }

    private fun budgetFromWidgets(digits: Int): AccountBudget =
        AccountBudget(
            replenishDay = replenishDayField.text?.trim()?.toIntOrNull(),
            dailyAllowances = allowanceRows.map {
                DailyAllowance(
                    it.amount.get().toRawMoneyOrNull(digits) ?: RawMoney.ZERO,
                    it.from.get()?.toKotlinLocalDate(),
                    it.to.get()?.toKotlinLocalDate(),
                )
            },
            reserves = reserveRows.map {
                Reserve(
                    it.amount.get().toRawMoneyOrNull(digits) ?: RawMoney.ZERO,
                    it.from.get()?.toKotlinLocalDate(),
                    it.to.get()?.toKotlinLocalDate(),
                )
            },
        )

    private fun populateBudgetWidgets(budget: AccountBudget) {
        populatingBudget = true
        try {
            val digits = currencyDigits()
            replenishDayField.text = budget.replenishDay?.toString() ?: ""
            allowanceRows.setAll(budget.dailyAllowances.map {
                PeriodRow(it.amount.format(digits), it.from?.toJavaLocalDate(), it.to?.toJavaLocalDate())
            })
            reserveRows.setAll(budget.reserves.map {
                PeriodRow(it.amount.format(digits), it.from?.toJavaLocalDate(), it.to?.toJavaLocalDate())
            })
        } finally {
            populatingBudget = false
        }
    }

    private fun updateBudgetSectionVisibility(kind: AccountKind?) {
        val show = kind == AccountKind.BUDGET
        listOf(budgetSectionLabel, budgetEditorBox).forEach {
            it.isVisible = show
            it.isManaged = show
        }
    }

    private fun validateBudget(): List<String> {
        if (kindComboBox.value != AccountKind.BUDGET) return emptyList()
        val problems = mutableListOf<String>()
        val dayText = replenishDayField.text?.trim().orEmpty()
        if (dayText.isNotEmpty() && dayText.toIntOrNull()?.let { it in 1..28 } != true) {
            problems.add("День пополнения должен быть числом 1-28")
        }
        val digits = currencyDigits()
        (allowanceRows + reserveRows).forEach { row ->
            val text = row.amount.get().trim()
            if (text.isNotEmpty() && text.toRawMoneyOrNull(digits) == null) {
                problems.add("Некорректная сумма в бюджете")
            }
            val from = row.from.get()
            val to = row.to.get()
            if (from != null && to != null && from > to) {
                problems.add("Начало периода позже конца")
            }
        }
        return problems.distinct()
    }

    // --- tags: one ComboBox per tag group, the list shows tags without group (docs/tag-groups.md) ---

    private class TagGroupRow(val group: TagGroupContent, val label: Label, val comboBox: ComboBox<String>, val warning: Label)

    private var tagGroupRows: List<TagGroupRow> = emptyList()
    private var syncingTags = false
    private val tagGroupsListener = InvalidationListener { rebuildTagGroups() }

    private fun setupTagsEditor() {
        tagsProperty.addListener { _, _, _ -> showTags() }
        kindComboBox.valueProperty().addListener { _, _, _ -> showTags() }
        tagGroupService.groups.addListener(WeakInvalidationListener(tagGroupsListener))
        tagInputComboBox.items = tagGroupService.ungroupedTags
        rebuildTagGroups()
        addTagButton.setOnAction { addTag() }
        removeTagButton.setOnAction { removeTag() }
        tagInputComboBox.editor.setOnAction { addTag() }
    }

    private fun groupedTags(): List<TagGroupContent> =
        TagGroupFilterWidget.visibleSorted(tagGroupService.groups.map { it.content })

    private fun rebuildTagGroups() {
        tagGroupsGrid.children.clear()
        tagGroupsGrid.columnConstraints.setAll(
            ColumnConstraints().apply { minWidth = Region.USE_PREF_SIZE; hgrow = Priority.NEVER },
            ColumnConstraints().apply { minWidth = 0.0; hgrow = Priority.ALWAYS },
            ColumnConstraints().apply { minWidth = Region.USE_PREF_SIZE; hgrow = Priority.NEVER },
        )
        tagGroupRows = groupedTags().mapIndexed { index, group ->
            val comboBox = ComboBox(FXCollections.observableArrayList(listOf(NOT_SPECIFIED) + group.tags)).apply {
                converter = tagValueConverter
                // a long value must not take the place of the group name
                minWidth = 0.0
                prefWidth = 100.0
                maxWidth = Double.MAX_VALUE
                valueProperty().addListener { _, _, value -> if (!syncingTags && value != null) setGroupValue(group, value) }
            }
            GridPane.setHgrow(comboBox, Priority.ALWAYS)
            // labels keep their full width, the combo box takes what is left
            val warning = Label("⚠").apply {
                style = "-fx-text-fill: #c62828;"
                minWidth = Region.USE_PREF_SIZE
            }
            val label = Label(group.name).apply { minWidth = Region.USE_PREF_SIZE }
            tagGroupsGrid.addRow(index, label, comboBox, warning)
            TagGroupRow(group, label, comboBox, warning)
        }
        showTags()
    }

    // shows tagsProperty in the group combos and in the list
    private fun showTags() {
        val tags = tagsProperty.get() ?: emptySet()
        val kind = kindComboBox.value
        syncingTags = true
        try {
            val shownGroupTags = mutableSetOf<String>()
            tagGroupRows.forEach { row ->
                val applies = kind == null || kind in row.group.accountKinds
                listOf(row.label, row.comboBox).forEach {
                    it.isVisible = applies
                    it.isManaged = applies
                }
                val values = row.group.valuesOf(tags)
                row.warning.isVisible = applies && values.size > 1
                row.warning.isManaged = row.warning.isVisible
                row.warning.tooltip = Tooltip("Два значения: ${values.joinToString()}. Выберите одно")
                if (applies) {
                    shownGroupTags += row.group.tags
                    row.comboBox.value = values.firstOrNull() ?: NOT_SPECIFIED
                }
            }
            val wanted = tags.filter { it !in shownGroupTags }.sorted()
            if (tagsListView.items.toList() != wanted) tagsListView.items.setAll(wanted)
        } finally {
            syncingTags = false
        }
    }

    private fun setGroupValue(group: TagGroupContent, value: String) {
        val tags = (tagsProperty.get() ?: emptySet()).filterTo(sortedSetOf()) { it !in group.tags }
        if (value != NOT_SPECIFIED) tags += value
        tagsProperty.set(tags)
    }

    private fun TagGroupContent.valuesOf(tags: Set<String>) = this.tags.filter { it in tags }

    private val tagValueConverter = object : StringConverter<String>() {
        override fun toString(value: String?) = if (value.isNullOrEmpty()) "не указан" else value
        override fun fromString(string: String?): String? = null
    }

    private fun addTag() {
        val tag = (tagInputComboBox.value ?: tagInputComboBox.editor.text).trim()
        if (tag.isEmpty()) return
        val group = groupedTags().firstOrNull { tag in it.tags }
        if (group == null && tag !in accountService.tags && !confirmNewTag()) return
        tagInputComboBox.editor.clear()
        tagInputComboBox.value = null
        // a value of a group replaces the other values of this group
        if (group != null) setGroupValue(group, tag)
        else tagsProperty.set((tagsProperty.get() ?: emptySet()).toSortedSet().apply { add(tag) })
    }

    private fun confirmNewTag(): Boolean =
        Alert(Alert.AlertType.CONFIRMATION, "Это новый тег. Добавить?", ButtonType.YES, ButtonType.NO)
            .showAndWait().getOrNull() == ButtonType.YES

    private fun removeTag() {
        val selected = tagsListView.selectionModel.selectedItem ?: return
        tagsProperty.set((tagsProperty.get() ?: emptySet()).filterTo(sortedSetOf()) { it != selected })
    }

    private fun parseGroupPath(text: String?): List<String> =
        text?.split("/")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()


    private fun restMarkText(mark: RestMark?): String = when (mark) {
        RestMark.OFF, null -> "Выкл"
        RestMark.IF_ZERO -> "Если 0"
        RestMark.IF_NOT_ZERO -> "Если не 0"
        RestMark.IF_NEGATIVE -> "Если < 0"
        RestMark.IF_POSITIVE -> "Если > 0"
    }
}
