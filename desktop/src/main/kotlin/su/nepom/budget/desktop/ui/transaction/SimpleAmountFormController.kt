package su.nepom.budget.desktop.ui.transaction

import jakarta.inject.Inject
import javafx.fxml.FXML
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.stage.Stage
import org.controlsfx.control.SearchableComboBox
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toRawMoneyOrNull
import kotlin.math.abs

// Приход / Расход - identical field set (Деньги/Бюджет/Сумма), differ only by the sign of the
// amount. One class, two fx:include fragments (incomeContent.fxml / expenseContent.fxml) sharing
// the same @FXML field names, told which one it is by configure(income = ...).
class SimpleAmountFormController @Inject constructor(
  private val accountService: AccountService,
  private val currencyService: CurrencyService,
  private val accountPicker: AccountPicker,
) : Controller, OperationTypeForm {

  @FXML
  private lateinit var moneyCombo: SearchableComboBox<AccountObservable>
  @FXML
  private lateinit var moneyButton: Button
  @FXML
  private lateinit var moneyClearButton: Button
  @FXML
  private lateinit var budgetCombo: SearchableComboBox<AccountObservable>
  @FXML
  private lateinit var budgetButton: Button
  @FXML
  private lateinit var budgetClearButton: Button
  @FXML
  private lateinit var amountField: TextField
  @FXML
  private lateinit var currencyLabel: Label

  private var income = true

  // guards against writing itemsProperty (via onChanged) while syncFrom()/reset() populate fields
  private var populating = false

  lateinit var money: AccountField
    private set
  lateinit var budget: AccountField
    private set

  override var onChanged: (() -> Unit)? = null

  fun configure(income: Boolean, stageProvider: () -> Stage) {
    this.income = income
    money = AccountField(
      moneyCombo, moneyButton, moneyClearButton,
      { AccountKind.MONEY }, { budget.value?.content?.currency },
      accountService, currencyService, accountPicker, stageProvider,
    )
    budget = AccountField(
      budgetCombo, budgetButton, budgetClearButton,
      { AccountKind.BUDGET }, { money.value?.content?.currency },
      accountService, currencyService, accountPicker, stageProvider,
    )
    money.account.addListener { _, _, _ -> fieldChanged() }
    budget.account.addListener { _, _, _ -> fieldChanged() }
    amountField.textProperty().addListener { _, _, _ -> fieldChanged() }
    installFormulaEvaluation(amountField) { digitsOf(money.value, currencyService) }
  }

  private fun fieldChanged() {
    refreshLabels()
    if (!populating) onChanged?.invoke()
  }

  override fun refreshLabels() {
    currencyLabel.text = money.value?.let { currencyName(it, currencyService) } ?: ""
  }

  override fun buildItems(): List<TransactionContentItem>? {
    val moneyAccount = money.value ?: return null
    val budgetAccount = budget.value ?: return null
    if (moneyAccount.content.currency != budgetAccount.content.currency) return null
    val amount = amountField.text.toRawMoneyOrNull(digitsOf(moneyAccount, currencyService))
      ?.value?.takeIf { it > 0 } ?: return null
    val signed = if (income) amount else -amount
    fun item(account: AccountObservable, value: Long) =
      TransactionContentItem(AccountId(account.uuid), RawMoney(value), "", false)
    return listOf(item(moneyAccount, signed), item(budgetAccount, signed))
  }

  override fun syncFrom(items: List<TransactionContentItem>) {
    populating = true
    try {
      val moneyItem = items.firstOrNull { accountOf(it)?.content?.kind == AccountKind.MONEY }
      val budgetItem = items.firstOrNull { accountOf(it)?.content?.kind == AccountKind.BUDGET }
      money.set(accountOf(moneyItem))
      budget.set(accountOf(budgetItem))
      amountField.text = amountText(moneyItem)
      refreshLabels()
    } finally {
      populating = false
    }
  }

  private fun accountOf(item: TransactionContentItem?): AccountObservable? =
    item?.let { accountService.accounts[it.account.uuid] }

  private fun amountText(item: TransactionContentItem?): String =
    item?.let { RawMoney(abs(it.money.value)).format(digitsOf(accountOf(it), currencyService)) } ?: ""

  override fun reset() {
    populating = true
    try {
      money.set(null)
      budget.set(null)
      amountField.text = ""
    } finally {
      populating = false
    }
  }

  override fun primaryAccount(): AccountObservable? = money.value
  override fun setPrimaryAccount(account: AccountObservable?) = money.set(account)
  override fun secondaryAccount(): AccountObservable? = budget.value
  override fun setSecondaryAccount(account: AccountObservable?) = budget.set(account)
  override fun amountText(): String = amountField.text
  override fun setAmountText(text: String) {
    amountField.text = text
  }

  override fun lastFieldBeforeDescription(): Node = amountField

  override fun applyReadOnly() {
    listOf(money, budget).forEach {
      it.pickButton.isVisible = false
      it.pickButton.isManaged = false
      it.removeButton.isVisible = false
      it.removeButton.isManaged = false
      it.comboBox.isDisable = true
    }
    amountField.isEditable = false
    amountField.isFocusTraversable = false
  }
}
