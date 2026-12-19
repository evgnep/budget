package su.nepom.budget.desktop.ui.cashflow

import jakarta.inject.Inject
import javafx.beans.property.SimpleObjectProperty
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
import javafx.scene.layout.VBox
import javafx.stage.Stage
import javafx.util.StringConverter
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.model.CashFlowPlanObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CashFlowService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.ui.coverage.label
import su.nepom.budget.desktop.ui.transaction.AccountPicker
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.FormDriver
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.setupFlexibleDateFormat
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toRawMoneyOrNull
import java.net.URL
import java.time.LocalDate
import java.util.*

// Rules are in docs/cash-flow.md
@Suppress("unused")
class CashFlowPlanDetailController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val cashFlowService: CashFlowService,
    private val accountPicker: AccountPicker,
) : Controller, Initializable, StageAwareController {

    // no equals(), so setting an equal value still fires a change and the controls are filled again
    private class Staged<T>(val value: T)

    private val factory = CashFlowPlanObservable.Factory { defaultCurrency()?.id }
    private var stage: Stage? = null

    @FXML private lateinit var nameTextField: TextField
    @FXML private lateinit var orderNoField: TextField
    @FXML private lateinit var currencyComboBox: ComboBox<CurrencyContent>
    @FXML private lateinit var accountsBox: VBox
    @FXML private lateinit var accountsListView: ListView<AccountId>
    @FXML private lateinit var addAccountsButton: Button
    @FXML private lateinit var removeAccountButton: Button
    @FXML private lateinit var thresholdField: TextField
    @FXML private lateinit var horizonPicker: DatePicker
    @FXML private lateinit var clearHorizonButton: Button
    @FXML private lateinit var hiddenCheckbox: CheckBox
    @FXML private lateinit var okButton: Button
    @FXML private lateinit var cancelButton: Button

    private val accountsProperty = SimpleObjectProperty(this, "accounts", Staged(emptyList<AccountId>()))

    // the plan in the form, null for a new one
    private var planId: Uuid? = null

    lateinit var formDriver: FormDriver<*, CashFlowPlanObservable>
        private set

    private fun defaultCurrency(): CurrencyContent? =
        currencyService.currencies.map { it.content }.filter { !it.hidden }.minByOrNull { it.name.lowercase() }

    private fun currencyOf(id: CurrencyId?): CurrencyContent? =
        id?.let { currencyService.currencies[it.uuid]?.content } ?: defaultCurrency()

    private fun digits() = currencyComboBox.value?.digitsAfterPoint ?: 2

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        setupCurrencies()
        setupAccounts()
        horizonPicker.setupFlexibleDateFormat()
        clearHorizonButton.setOnAction { horizonPicker.value = null }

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
                "currency",
                currencyComboBox,
                currencyComboBox.valueProperty(),
                { currencyOf(it?.content?.currency) },
                { currency = it?.id ?: currency }) {
                withMethod { if (currencyComboBox.value == null) it.error("Выберите валюту") }.immediateClear()
            }
            .field(
                "accounts",
                accountsBox,
                accountsProperty,
                {
                    planId = it?.uuid
                    Staged(it?.content?.accounts ?: emptyList())
                },
                { accounts = it.value }) {
                // checked again on save: another window or sync could add such a row
                withMethod { context -> cardDebtAccounts()?.let { context.error(it) } }
                    .dependsOn("hidden", hiddenCheckbox.selectedProperty())
                    .immediateClear()
            }
            .field(
                "threshold",
                thresholdField,
                thresholdField.textProperty(),
                { (it?.content?.threshold ?: RawMoney.ZERO).format(currencyOf(it?.content?.currency)?.digitsAfterPoint ?: 2) },
                { threshold = parseThreshold(it) ?: RawMoney.ZERO }) {
                withMethod {
                    if (parseThreshold(thresholdField.text) == null) it.error("Некорректная сумма порога")
                }.dependsOn("currency", currencyComboBox.valueProperty()).immediateClear()
            }
            .field(
                "horizon",
                horizonPicker,
                horizonPicker.valueProperty(),
                { it?.content?.horizon?.toJavaLocalDate() },
                { horizon = it?.toKotlinLocalDate() })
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

    private fun parseThreshold(text: String): RawMoney? =
        if (text.isBlank()) RawMoney.ZERO else text.toRawMoneyOrNull(digits())

    // --- currency ---

    private fun setupCurrencies() {
        val currencies = currencyService.currencies.map { it.content }.filter { !it.hidden }.sortedBy { it.name.lowercase() }
        currencyComboBox.items.setAll(currencies)
        currencyComboBox.converter = object : StringConverter<CurrencyContent>() {
            override fun toString(value: CurrencyContent?) = value?.name ?: ""
            override fun fromString(text: String?): CurrencyContent? = null
        }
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
        accountsProperty.addListener { _, _, staged -> accountsListView.items.setAll(staged.value) }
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

    /** Cards for which the plan has a row "card debt" which is not done and not deleted. */
    private fun cardDebtCards(): Set<AccountId> {
        val id = planId ?: return emptySet()
        return cashFlowService.rows.map { it.content }
            .filter { it.planId == id && !it.isHidden && !it.done && it.isCardDebt }
            .mapNotNullTo(mutableSetOf()) { it.account }
    }

    private fun cardDebtAccounts(): String? {
        if (hiddenCheckbox.isSelected) return null
        val cards = cardDebtCards()
        val conflicts = accountsProperty.value.value.filter { it in cards }
        if (conflicts.isEmpty()) return null
        return "По этим счетам в плане есть строка \"долг по карте\", её минус уже вошёл бы в начальный остаток:\n" +
            conflicts.joinToString("\n") { accountService.accounts[it.uuid]?.content?.name ?: "?" }
    }

    private fun addAccounts() {
        val current = accountsProperty.value.value
        val picked = accountPicker.pick(stage, multi = true) ?: return
        val cards = cardDebtCards()
        val added = mutableListOf<AccountId>()
        val skipped = mutableListOf<String>()
        for (id in picked) {
            if (id in current) continue
            val account = accountService.accounts[id.uuid]?.content ?: continue
            if (id in cards) skipped += account.name else added += id
        }
        if (added.isNotEmpty()) accountsProperty.set(Staged(current + added))
        if (skipped.isNotEmpty()) {
            Alert(
                Alert.AlertType.INFORMATION,
                "По этим счетам в плане есть строка \"долг по карте\", они не добавлены:\n" + skipped.joinToString("\n"),
                ButtonType.OK
            ).apply { stage?.let { initOwner(it) } }.showAndWait()
        }
    }
}
