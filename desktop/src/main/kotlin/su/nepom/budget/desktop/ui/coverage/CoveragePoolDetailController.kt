package su.nepom.budget.desktop.ui.coverage

import jakarta.inject.Inject
import javafx.beans.property.SimpleObjectProperty
import javafx.collections.FXCollections
import javafx.collections.ListChangeListener
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.CheckBox
import javafx.scene.control.ComboBox
import javafx.scene.control.DatePicker
import javafx.scene.control.ListCell
import javafx.scene.control.ListView
import javafx.scene.control.TextField
import javafx.scene.layout.Pane
import javafx.scene.layout.VBox
import javafx.stage.Stage
import javafx.util.StringConverter
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.model.CoveragePoolObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CoveragePoolService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.TagGroupService
import su.nepom.budget.desktop.ui.transaction.AccountPicker
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.FormDriver
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.setupFlexibleDateFormat
import su.nepom.budget.event.ByDateCoverageRule
import su.nepom.budget.event.CoverageRule
import su.nepom.budget.event.CoverageScheduleRow
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.ImmediateCoverageRule
import su.nepom.budget.event.NotNeededCoverageRule
import su.nepom.budget.event.ScheduleCoverageRule
import su.nepom.budget.event.SpreadCoverageRule
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toRawMoneyOrNull
import java.net.URL
import java.util.*

// Rules are in docs/coverage.md
@Suppress("unused")
class CoveragePoolDetailController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val tagGroupService: TagGroupService,
    private val coveragePoolService: CoveragePoolService,
    private val accountPicker: AccountPicker,
) : Controller, Initializable, StageAwareController {

    // no equals(), so setting an equal value still fires a change and the controls are filled again
    private class Staged<T>(val value: T)

    private val factory = CoveragePoolObservable.Factory()
    private var stage: Stage? = null

    @FXML private lateinit var nameTextField: TextField
    @FXML private lateinit var orderNoField: TextField

    @FXML private lateinit var accountsBox: VBox
    @FXML private lateinit var accountsListView: ListView<AccountId>
    @FXML private lateinit var addAccountsButton: Button
    @FXML private lateinit var removeAccountButton: Button

    @FXML private lateinit var ruleBox: VBox
    @FXML private lateinit var ruleKindComboBox: ComboBox<CoverageRuleKind>
    @FXML private lateinit var byDateBox: Pane
    @FXML private lateinit var byDatePicker: DatePicker
    @FXML private lateinit var spreadBox: Pane
    @FXML private lateinit var afterMonthsField: TextField
    @FXML private lateinit var dayField: TextField
    @FXML private lateinit var monthsField: TextField
    @FXML private lateinit var scheduleBox: Pane
    @FXML private lateinit var scheduleListView: ListView<CoverageScheduleRow>
    @FXML private lateinit var rowDatePicker: DatePicker
    @FXML private lateinit var rowAmountField: TextField
    @FXML private lateinit var rowCurrencyComboBox: ComboBox<CurrencyContent>
    @FXML private lateinit var addRowButton: Button
    @FXML private lateinit var removeRowButton: Button

    @FXML private lateinit var tagsBox: VBox
    @FXML private lateinit var tagsListView: ListView<String>
    @FXML private lateinit var tagComboBox: ComboBox<String>
    @FXML private lateinit var addTagButton: Button
    @FXML private lateinit var removeTagButton: Button

    @FXML private lateinit var hiddenCheckbox: CheckBox
    @FXML private lateinit var okButton: Button
    @FXML private lateinit var cancelButton: Button

    private val accountsProperty = SimpleObjectProperty(this, "accounts", Staged(emptyList<AccountId>()))
    private val ruleProperty = SimpleObjectProperty<Staged<CoverageRule?>>(this, "rule", Staged(ImmediateCoverageRule))
    private val tagsProperty = SimpleObjectProperty(this, "tags", Staged(emptyList<String>()))
    private val scheduleRows = FXCollections.observableArrayList<CoverageScheduleRow>()

    // the pool in the form, null for a new one
    private var poolId: Uuid? = null
    private var ruleError: String? = null
    private var fillingRule = false
    private var changingRule = false

    lateinit var formDriver: FormDriver<*, CoveragePoolObservable>
        private set

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        setupAccounts()
        setupRule()
        setupTags()

        formDriver = FormDriver.builder(okButton, cancelButton, factory, dbService.sessionProperty)
            .field(
                "name",
                nameTextField,
                nameTextField.textProperty(),
                { it?.content?.name ?: "" },
                { name = it.trim() }) {
                withMethod {
                    if (nameTextField.text.isBlank()) it.error("Название не должно быть пустым")
                }.immediateClear()
            }
            .field(
                "orderNo",
                orderNoField,
                orderNoField.textProperty(),
                { (it?.content?.orderNo ?: 0).toString() },
                { orderNo = it.trim().toIntOrNull() ?: 0 }) {
                withMethod {
                    if (orderNoField.text.trim().toIntOrNull() == null) it.error("Порядок должен быть целым числом")
                }.immediateClear()
            }
            .field(
                "accounts",
                accountsBox,
                accountsProperty,
                {
                    poolId = it?.uuid
                    Staged(it?.content?.accounts ?: emptyList())
                },
                { accounts = it.value }) {
                // checked again on save: another window or a restored pool could take the same account
                withMethod { context -> accountsInOtherPools()?.let { context.error(it) } }
                    .dependsOn("hidden", hiddenCheckbox.selectedProperty())
                    .immediateClear()
            }
            .field(
                "rule",
                ruleBox,
                ruleProperty,
                { Staged(it?.content?.rule ?: ImmediateCoverageRule) },
                { rule = it.value ?: ImmediateCoverageRule }) {
                withMethod { context -> ruleError?.let { context.error(it) } }.immediateClear()
            }
            .field(
                "allowedTags",
                tagsBox,
                tagsProperty,
                { Staged(it?.content?.allowedTags?.toList() ?: emptyList()) },
                { allowedTags = it.value.toSet() })
            .field(
                "hidden",
                hiddenCheckbox,
                hiddenCheckbox.selectedProperty(),
                { it?.content?.isHidden ?: false },
                { hidden = it })
            .build()
    }

    override fun initialize(stage: Stage) {
        this.stage = stage
    }

    // --- accounts ---

    private fun setupAccounts() {
        accountsListView.setCellFactory {
            object : ListCell<AccountId>() {
                override fun updateItem(item: AccountId?, empty: Boolean) {
                    super.updateItem(item, empty)
                    text = if (empty || item == null) null else accountTitle(item)
                }
            }
        }
        accountsProperty.addListener { _, _, staged ->
            accountsListView.items.setAll(staged.value)
            // a row of the schedule is offered in the currency of the pool
            val currency = staged.value.firstNotNullOfOrNull { accountService.accounts[it.uuid]?.content?.currency }
            if (currency != null) {
                rowCurrencyComboBox.value = rowCurrencyComboBox.items.firstOrNull { it.id == currency }
            }
        }
        addAccountsButton.setOnAction { addAccounts() }
        removeAccountButton.setOnAction {
            val selected = accountsListView.selectionModel.selectedItem ?: return@setOnAction
            accountsProperty.set(Staged(accountsProperty.value.value - selected))
        }
    }

    private fun accountTitle(id: AccountId): String {
        val account = accountService.accounts[id.uuid]?.content ?: return "? (${id.uuid.id})"
        val currency = currencyService.currencies[account.currency.uuid]?.content.label()
        return "${account.name}, $currency" + if (account.hidden) " (скрыт)" else ""
    }

    /** An error if a pool which is not deleted has accounts of another such pool. */
    private fun accountsInOtherPools(): String? {
        if (hiddenCheckbox.isSelected) return null
        val otherPools = coveragePoolService.pools.map { it.content }.filter { !it.isHidden && it.uuid != poolId }
        val conflicts = accountsProperty.value.value.mapNotNull { id ->
            val other = otherPools.firstOrNull { id in it.accounts } ?: return@mapNotNull null
            "${accountService.accounts[id.uuid]?.content?.name ?: "?"} - пул \"${other.name}\""
        }
        return if (conflicts.isEmpty()) null else "Счета уже в других пулах:\n" + conflicts.joinToString("\n")
    }

    private fun addAccounts() {
        val current = accountsProperty.value.value
        val picked = accountPicker.pick(stage, multi = true, kind = AccountKind.BUDGET) ?: return
        // an account can be only in one pool
        val otherPools = coveragePoolService.pools.map { it.content }.filter { !it.isHidden && it.uuid != poolId }
        val added = mutableListOf<AccountId>()
        val skipped = mutableListOf<String>()
        for (id in picked) {
            if (id in current) continue
            val account = accountService.accounts[id.uuid]?.content
            if (account == null || account.kind != AccountKind.BUDGET) continue
            val other = otherPools.firstOrNull { id in it.accounts }
            if (other != null) skipped += "${account.name} - пул \"${other.name}\"" else added += id
        }
        if (added.isNotEmpty()) accountsProperty.set(Staged(current + added))
        if (skipped.isNotEmpty()) {
            Alert(
                Alert.AlertType.INFORMATION,
                "Счета уже в других пулах, они не добавлены:\n" + skipped.joinToString("\n"),
                ButtonType.OK
            ).apply { stage?.let { initOwner(it) } }.showAndWait()
        }
    }

    // --- rule ---

    private fun setupRule() {
        ruleKindComboBox.items.setAll(*CoverageRuleKind.entries.toTypedArray())
        byDatePicker.setupFlexibleDateFormat()
        rowDatePicker.setupFlexibleDateFormat()

        val currencies = currencyService.currencies.map { it.content }.filter { !it.hidden }.sortedBy { it.name.lowercase() }
        rowCurrencyComboBox.items.setAll(currencies)
        rowCurrencyComboBox.converter = object : StringConverter<CurrencyContent>() {
            override fun toString(value: CurrencyContent?) = value?.name ?: ""
            override fun fromString(text: String?): CurrencyContent? = null
        }
        scheduleListView.items = scheduleRows
        scheduleListView.setCellFactory {
            object : ListCell<CoverageScheduleRow>() {
                override fun updateItem(item: CoverageScheduleRow?, empty: Boolean) {
                    super.updateItem(item, empty)
                    text = if (empty || item == null) null else rowTitle(item)
                }
            }
        }
        addRowButton.setOnAction { addRow() }
        removeRowButton.setOnAction {
            scheduleListView.selectionModel.selectedItem?.let { scheduleRows.remove(it) }
        }

        ruleProperty.addListener { _, _, staged -> if (!changingRule) fillRuleControls(staged.value) }
        ruleKindComboBox.valueProperty().addListener { _, _, _ ->
            updateRuleBoxes()
            onRuleControlsChanged()
        }
        byDatePicker.valueProperty().addListener { _, _, _ -> onRuleControlsChanged() }
        listOf(afterMonthsField, dayField, monthsField).forEach { field ->
            field.textProperty().addListener { _, _, _ -> onRuleControlsChanged() }
        }
        scheduleRows.addListener(ListChangeListener { onRuleControlsChanged() })
        fillRuleControls(ImmediateCoverageRule)
    }

    private fun rowTitle(row: CoverageScheduleRow): String {
        val currency = currencyService.currencies[row.currency.uuid]?.content
        return "${row.date.formatDate()}   ${row.amount.format(currency?.digitsAfterPoint ?: 2)} ${currency.label()}"
    }

    private fun addRow() {
        val date = rowDatePicker.value
        val currency = rowCurrencyComboBox.value
        val amount = currency?.let { rowAmountField.text.toRawMoneyOrNull(it.digitsAfterPoint) }
        val error = when {
            date == null -> "Укажите дату строки"
            currency == null -> "Укажите валюту строки"
            amount == null -> "Некорректная сумма"
            amount.value <= 0 -> "Сумма строки должна быть больше нуля"
            else -> null
        }
        if (error != null) {
            Alert(Alert.AlertType.WARNING, error, ButtonType.OK).apply { stage?.let { initOwner(it) } }.showAndWait()
            return
        }
        scheduleRows += CoverageScheduleRow(date!!.toKotlinLocalDate(), amount!!, currency!!.id)
        scheduleRows.sortBy { it.date }
        rowAmountField.clear()
    }

    private fun updateRuleBoxes() {
        val kind = ruleKindComboBox.value
        mapOf(
            byDateBox to CoverageRuleKind.BY_DATE,
            spreadBox to CoverageRuleKind.SPREAD,
            scheduleBox to CoverageRuleKind.SCHEDULE,
        ).forEach { (box, boxKind) ->
            box.isVisible = kind == boxKind
            box.isManaged = kind == boxKind
        }
    }

    private fun fillRuleControls(rule: CoverageRule?) {
        fillingRule = true
        try {
            val value = rule ?: ImmediateCoverageRule
            ruleKindComboBox.value = CoverageRuleKind.of(value)
            byDatePicker.value = (value as? ByDateCoverageRule)?.date?.toJavaLocalDate()
            val spread = value as? SpreadCoverageRule
            afterMonthsField.text = spread?.afterMonths?.toString() ?: "1"
            dayField.text = spread?.day?.toString() ?: "10"
            monthsField.text = spread?.months?.toString() ?: "12"
            scheduleRows.setAll((value as? ScheduleCoverageRule)?.rows?.sortedBy { it.date } ?: emptyList())
            updateRuleBoxes()
        } finally {
            fillingRule = false
        }
        ruleError = ruleFromControls().second
    }

    private fun onRuleControlsChanged() {
        if (fillingRule) return
        val (rule, error) = ruleFromControls()
        ruleError = error
        changingRule = true
        try {
            ruleProperty.set(Staged(rule))
        } finally {
            changingRule = false
        }
    }

    /** The rule from the controls, or an error for the user. */
    private fun ruleFromControls(): Pair<CoverageRule?, String?> = when (ruleKindComboBox.value ?: CoverageRuleKind.IMMEDIATE) {
        CoverageRuleKind.IMMEDIATE -> ImmediateCoverageRule to null
        CoverageRuleKind.NOT_NEEDED -> NotNeededCoverageRule to null
        CoverageRuleKind.BY_DATE -> byDatePicker.value?.let { ByDateCoverageRule(it.toKotlinLocalDate()) to null }
            ?: (null to "Укажите дату")
        CoverageRuleKind.SPREAD -> {
            val after = afterMonthsField.text.trim().toIntOrNull()
            val day = dayField.text.trim().toIntOrNull()
            val months = monthsField.text.trim().toIntOrNull()
            when {
                after == null || after < 0 -> null to "Число месяцев до начала - целое, не меньше 0"
                day == null || day !in 1..28 -> null to "Число месяца - от 1 до 28"
                months == null || months < 1 -> null to "Число месяцев - целое, не меньше 1"
                else -> SpreadCoverageRule(after, day, months) to null
            }
        }
        CoverageRuleKind.SCHEDULE ->
            if (scheduleRows.isEmpty()) null to "Добавьте хотя бы одну строку"
            else ScheduleCoverageRule(scheduleRows.toList()) to null
    }

    // --- tags ---

    private fun setupTags() {
        tagsProperty.addListener { _, _, staged -> tagsListView.items.setAll(staged.value) }
        tagComboBox.setOnShowing { tagComboBox.items.setAll(availableTags()) }
        addTagButton.setOnAction {
            val tag = (tagComboBox.editor.text ?: tagComboBox.value)?.trim().orEmpty()
            if (tag.isNotEmpty() && tag !in tagsProperty.value.value) {
                tagsProperty.set(Staged(tagsProperty.value.value + tag))
            }
            tagComboBox.editor.clear()
            tagComboBox.value = null
        }
        removeTagButton.setOnAction {
            val selected = tagsListView.selectionModel.selectedItem ?: return@setOnAction
            tagsProperty.set(Staged(tagsProperty.value.value - selected))
        }
    }

    // values of groups for money accounts first, then other tags of accounts
    private fun availableTags(): List<String> {
        val groups = tagGroupService.groups.map { it.content }
            .filter { !it.isHidden && AccountKind.MONEY in it.accountKinds }
            .sortedWith(compareBy({ it.orderNo }, { it.name }))
        val grouped = groups.flatMap { it.tags }.distinct()
        return grouped + accountService.tags.filter { it !in grouped }.sortedBy { it.lowercase() }
    }
}
