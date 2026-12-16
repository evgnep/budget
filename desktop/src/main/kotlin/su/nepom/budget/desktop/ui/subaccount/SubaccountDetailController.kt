package su.nepom.budget.desktop.ui.subaccount

import jakarta.inject.Inject
import javafx.collections.FXCollections
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Button
import javafx.scene.control.CheckBox
import javafx.scene.control.ComboBox
import javafx.scene.control.DatePicker
import javafx.scene.control.Label
import javafx.scene.control.TextArea
import javafx.scene.control.TextField
import javafx.scene.layout.Pane
import javafx.util.StringConverter
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.model.SubaccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.SubaccountService
import su.nepom.budget.desktop.ui.deposit.formatRate
import su.nepom.budget.desktop.ui.deposit.label
import su.nepom.budget.desktop.ui.deposit.parseRate
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.FormDriver
import su.nepom.budget.desktop.util.fx.setupFlexibleDateFormat
import su.nepom.budget.event.InterestPayment
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toRawMoneyOrNull
import java.net.URL
import java.util.*

@Suppress("unused")
class SubaccountDetailController @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val subaccountService: SubaccountService,
) : Controller, Initializable {

    private val factory = SubaccountObservable.Factory()

    // whether a new subaccount is a deposit from the start
    private var newIsDeposit = false

    @FXML
    private lateinit var nameTextField: TextField

    @FXML
    private lateinit var restLabel: Label

    @FXML
    private lateinit var restTextField: TextField

    @FXML
    private lateinit var autoRestCheckbox: CheckBox

    @FXML
    private lateinit var depositCheckbox: CheckBox

    @FXML
    private lateinit var depositPane: Pane

    @FXML
    private lateinit var openDatePicker: DatePicker

    @FXML
    private lateinit var endDatePicker: DatePicker

    @FXML
    private lateinit var rateTextField: TextField

    @FXML
    private lateinit var floatingRateCheckbox: CheckBox

    @FXML
    private lateinit var interestPaymentComboBox: ComboBox<InterestPayment?>

    @FXML
    private lateinit var interestToDepositCheckbox: CheckBox

    @FXML
    private lateinit var autoRenewalCheckbox: CheckBox

    @FXML
    private lateinit var replenishmentCheckbox: CheckBox

    @FXML
    private lateinit var freeWithdrawalCheckbox: CheckBox

    // disabled as a whole: the form driver sets "disable" of the checkbox itself
    @FXML
    private lateinit var earlyWithdrawalPane: Pane

    @FXML
    private lateinit var earlyWithdrawalCheckbox: CheckBox

    @FXML
    private lateinit var commentTextArea: TextArea

    @FXML
    private lateinit var hiddenCheckbox: CheckBox

    @FXML
    private lateinit var cancelButton: Button

    @FXML
    private lateinit var okButton: Button

    lateinit var formDriver: FormDriver<*, SubaccountObservable>
        private set

    // the account of new subaccounts, called by the owning screen after this controller's own initialize()
    fun configure(accountId: AccountId, newIsDeposit: Boolean = false) {
        factory.accountId = accountId
        this.newIsDeposit = newIsDeposit
    }

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        openDatePicker.setupFlexibleDateFormat()
        endDatePicker.setupFlexibleDateFormat()
        interestPaymentComboBox.items = FXCollections.observableArrayList(listOf(null) + InterestPayment.entries)
        interestPaymentComboBox.converter = object : StringConverter<InterestPayment?>() {
            override fun toString(value: InterestPayment?) = value?.label ?: "не указано"
            override fun fromString(string: String?): InterestPayment? = null
        }
        depositPane.visibleProperty().bind(depositCheckbox.selectedProperty())
        depositPane.managedProperty().bind(depositCheckbox.selectedProperty())
        // a deposit can't have an automatic rest, so only one of the two checkboxes can be chosen
        depositCheckbox.visibleProperty().bind(autoRestCheckbox.selectedProperty().not())
        autoRestCheckbox.visibleProperty().bind(depositCheckbox.selectedProperty().not())
        listOf(restLabel, restTextField).forEach {
            it.visibleProperty().bind(autoRestCheckbox.selectedProperty().not())
        }
        earlyWithdrawalPane.disableProperty().bind(freeWithdrawalCheckbox.selectedProperty())

        formDriver = FormDriver.builder(okButton, cancelButton, factory, dbService.sessionProperty)
            .field(
                "name",
                nameTextField,
                nameTextField.textProperty(),
                { it?.content?.name ?: "" },
                { name = it }) {
                withMethod {
                    if (nameTextField.text.isBlank()) it.error("Название не должно быть пустым")
                }.immediateClear()
            }
            .field(
                "rest",
                restTextField,
                restTextField.textProperty(),
                {
                    val digits = digitsFor(it?.content?.accountId ?: factory.accountId)
                    (it?.content?.rest ?: RawMoney.ZERO).format(digits)
                },
                { rest = restTextField.text.toRawMoneyOrNull(digitsFor(accountId)) ?: RawMoney.ZERO }) {
                withMethod {
                    val accountId = formDriver.item?.content?.accountId ?: factory.accountId
                    if (!autoRestCheckbox.isSelected &&
                        restTextField.text.toRawMoneyOrNull(digitsFor(accountId)) == null
                    ) it.error("Некорректная сумма")
                }.immediateClear()
            }
            .field(
                "autoRest",
                autoRestCheckbox,
                autoRestCheckbox.selectedProperty(),
                { it?.content?.autoRest == true },
                { autoRest = it }) {
                withMethod {
                    if (autoRestCheckbox.isSelected && !hiddenCheckbox.isSelected && hasOtherAutoRest()) {
                        it.error("У счёта уже есть субсчёт с автоматическим остатком")
                    }
                }.immediateClear()
            }
            .field(
                "deposit",
                depositCheckbox,
                depositCheckbox.selectedProperty(),
                { if (it == null) newIsDeposit else it.content.deposit != null },
                { isDeposit = it }) {
                withMethod {
                    if (!depositCheckbox.isSelected && formDriver.item?.content?.deposit != null) {
                        it.warn("Данные вклада будут удалены")
                    }
                }
            }
            .field(
                "openDate",
                openDatePicker,
                openDatePicker.valueProperty(),
                { it?.content?.deposit?.openDate?.toJavaLocalDate() },
                { openDate = it?.toKotlinLocalDate() }) {
                withMethod {
                    val open = openDatePicker.value
                    val end = endDatePicker.value
                    if (depositCheckbox.isSelected && open != null && end != null && open > end) {
                        it.error("Дата открытия позже даты окончания")
                    }
                }.immediateClear()
            }
            .field(
                "endDate",
                endDatePicker,
                endDatePicker.valueProperty(),
                { it?.content?.deposit?.endDate?.toJavaLocalDate() },
                { endDate = it?.toKotlinLocalDate() }) {
                withMethod {
                    if (depositCheckbox.isSelected && endDatePicker.value == null) {
                        it.error("Укажите дату окончания вклада")
                    }
                }.immediateClear()
            }
            .field(
                "rate",
                rateTextField,
                rateTextField.textProperty(),
                { it?.content?.deposit?.rate?.let(::formatRate) ?: "" },
                { rate = parseRate(it) }) {
                withMethod {
                    val text = rateTextField.text
                    if (depositCheckbox.isSelected && text.isNotBlank() && parseRate(text) == null) {
                        it.error("Некорректная ставка")
                    }
                }.immediateClear()
            }
            .field(
                "floatingRate",
                floatingRateCheckbox,
                floatingRateCheckbox.selectedProperty(),
                { it?.content?.deposit?.floatingRate == true },
                { floatingRate = it })
            .field(
                "interestPayment",
                interestPaymentComboBox,
                interestPaymentComboBox.valueProperty(),
                { it?.content?.deposit?.interestPayment },
                { interestPayment = it })
            .field(
                "interestToDeposit",
                interestToDepositCheckbox,
                interestToDepositCheckbox.selectedProperty(),
                { it?.content?.deposit?.interestToDeposit == true },
                { interestToDeposit = it })
            .field(
                "autoRenewal",
                autoRenewalCheckbox,
                autoRenewalCheckbox.selectedProperty(),
                { it?.content?.deposit?.autoRenewal == true },
                { autoRenewal = it })
            .field(
                "replenishment",
                replenishmentCheckbox,
                replenishmentCheckbox.selectedProperty(),
                { it?.content?.deposit?.replenishment == true },
                { replenishment = it })
            .field(
                "freeWithdrawal",
                freeWithdrawalCheckbox,
                freeWithdrawalCheckbox.selectedProperty(),
                { it?.content?.deposit?.freeWithdrawal == true },
                { freeWithdrawal = it })
            .field(
                "earlyWithdrawal",
                earlyWithdrawalCheckbox,
                earlyWithdrawalCheckbox.selectedProperty(),
                { it?.content?.deposit?.earlyWithdrawal == true },
                { earlyWithdrawal = it })
            .field(
                "comment",
                commentTextArea,
                commentTextArea.textProperty(),
                { it?.content?.deposit?.comment ?: "" },
                { comment = it })
            .field(
                "hidden",
                hiddenCheckbox,
                hiddenCheckbox.selectedProperty(),
                { it?.content?.isHidden ?: false },
                { hidden = it })
            .build()
    }

    private fun hasOtherAutoRest(): Boolean {
        val item = formDriver.item
        val accountId = item?.content?.accountId ?: factory.accountId
        return subaccountService.subaccounts.any {
            val content = it.content
            content.accountId == accountId && content.id != item?.uuid && content.autoRest && !content.isHidden
        }
    }

    private fun digitsFor(accountId: AccountId): Int {
        val account = accountService.accounts[accountId.uuid] ?: return 2
        return currencyService.currencies[account.content.currency.uuid]?.content?.digitsAfterPoint ?: 2
    }
}
