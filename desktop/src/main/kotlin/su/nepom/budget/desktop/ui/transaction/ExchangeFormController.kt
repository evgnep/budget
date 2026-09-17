package su.nepom.budget.desktop.ui.transaction

import jakarta.inject.Inject
import javafx.fxml.FXML
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.CheckBox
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
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toBigDecimal
import su.nepom.budget.utils.toRawMoneyOrNull
import java.math.RoundingMode
import kotlin.math.abs

// "Обмен" - exchanging one currency for another, optionally through a pair of currency exchange
// accounts (see docs/budget.md, AccountContent.pairCurrency).
class ExchangeFormController @Inject constructor(
  private val accountService: AccountService,
  private val currencyService: CurrencyService,
  private val accountPicker: AccountPicker,
  private val exchangeAccountsHelper: ExchangeAccountsHelper,
) : Controller, OperationTypeForm {

  @FXML
  private lateinit var money1Combo: SearchableComboBox<AccountObservable>
  @FXML
  private lateinit var money1Button: Button
  @FXML
  private lateinit var money1ClearButton: Button
  @FXML
  private lateinit var budget1Combo: SearchableComboBox<AccountObservable>
  @FXML
  private lateinit var budget1Button: Button
  @FXML
  private lateinit var budget1ClearButton: Button
  @FXML
  private lateinit var amount1Field: TextField
  @FXML
  private lateinit var currency1Label: Label
  @FXML
  private lateinit var money2Combo: SearchableComboBox<AccountObservable>
  @FXML
  private lateinit var money2Button: Button
  @FXML
  private lateinit var money2ClearButton: Button
  @FXML
  private lateinit var budget2Combo: SearchableComboBox<AccountObservable>
  @FXML
  private lateinit var budget2Button: Button
  @FXML
  private lateinit var budget2ClearButton: Button
  @FXML
  private lateinit var amount2Field: TextField
  @FXML
  private lateinit var currency2Label: Label
  @FXML
  private lateinit var rateLabel: Label
  @FXML
  private lateinit var useExchangeAccountsCheckbox: CheckBox

  private var populating = false

  lateinit var money1: AccountField
    private set
  lateinit var budget1: AccountField
    private set
  lateinit var money2: AccountField
    private set
  lateinit var budget2: AccountField
    private set

  override var onChanged: (() -> Unit)? = null

  fun configure(stageProvider: () -> Stage) {
    money1 = AccountField(
      money1Combo, money1Button, money1ClearButton,
      { AccountKind.MONEY }, { budget1.value?.content?.currency },
      accountService, currencyService, accountPicker, stageProvider,
    )
    budget1 = AccountField(
      budget1Combo, budget1Button, budget1ClearButton,
      { AccountKind.BUDGET }, { money1.value?.content?.currency },
      accountService, currencyService, accountPicker, stageProvider,
    )
    money2 = AccountField(
      money2Combo, money2Button, money2ClearButton,
      { AccountKind.MONEY }, { budget2.value?.content?.currency },
      accountService, currencyService, accountPicker, stageProvider,
    )
    budget2 = AccountField(
      budget2Combo, budget2Button, budget2ClearButton,
      { AccountKind.BUDGET }, { money2.value?.content?.currency },
      accountService, currencyService, accountPicker, stageProvider,
    )
    listOf(money1, budget1, money2, budget2).forEach { it.account.addListener { _, _, _ -> fieldChanged() } }
    listOf(amount1Field, amount2Field).forEach { it.textProperty().addListener { _, _, _ -> fieldChanged() } }
    installFormulaEvaluation(amount1Field) { digitsOf(money1.value, currencyService) }
    installFormulaEvaluation(amount2Field) { digitsOf(money2.value, currencyService) }

    // "Использовать счета обмена" - auto-fill the budget accounts from the currency pair instead
    // of manual selection, and lock them read-only while the checkbox is on
    useExchangeAccountsCheckbox.selectedProperty().addListener { _, _, selected ->
      listOf(budget1, budget2).forEach {
        it.comboBox.isDisable = selected
        it.pickButton.isDisable = selected
        // removeButton's disableProperty is bound to account.isNull (see AccountField.init) -
        // setting isDisable directly on a bound property throws, so unbind/rebind instead
        if (selected) {
          it.removeButton.disableProperty().unbind()
          it.removeButton.isDisable = true
        } else {
          it.removeButton.disableProperty().bind(it.account.isNull)
        }
      }
      if (selected) updateExchangeAccountsFromPair()
      refreshLabels()
    }
    listOf(money1.account, money2.account).forEach { prop ->
      prop.addListener { _, _, _ -> if (useExchangeAccountsCheckbox.isSelected) updateExchangeAccountsFromPair() }
    }
  }

  private fun fieldChanged() {
    refreshLabels()
    if (!populating) onChanged?.invoke()
  }

  override fun refreshLabels() {
    currency1Label.text = money1.value?.let { currencyName(it, currencyService) } ?: ""
    currency2Label.text = money2.value?.let { currencyName(it, currencyService) } ?: ""
    updateRateLabel()
  }

  private fun updateRateLabel() {
    val a1 = money1.value
    val a2 = money2.value
    val d1 = digitsOf(a1, currencyService)
    val d2 = digitsOf(a2, currencyService)
    val s1 = amount1Field.text.toRawMoneyOrNull(d1)?.takeIf { it.value > 0 }?.toBigDecimal(d1)
    val s2 = amount2Field.text.toRawMoneyOrNull(d2)?.takeIf { it.value > 0 }?.toBigDecimal(d2)
    val amountRateText = if (a1 == null || a2 == null || s1 == null || s2 == null) null else {
      val c1 = currencyName(a1, currencyService)
      val c2 = currencyName(a2, currencyService)
      val r1 = s2.divide(s1, 6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
      val r2 = s1.divide(s2, 6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
      "1 $c1 = $r1 $c2\n1 $c2 = $r2 $c1"
    }
    val exchangeAccountsRateText =
      if (useExchangeAccountsCheckbox.isSelected) exchangeAccountsHelper.exchangeRateText(budget1.value, budget2.value) else null
    rateLabel.text = listOfNotNull(amountRateText, exchangeAccountsRateText).joinToString("\n")
  }

  private fun updateExchangeAccountsFromPair() {
    val m1 = money1.value
    val m2 = money2.value
    val pair = if (m1 != null && m2 != null) exchangeAccountsHelper.resolveExchangePair(m1.content.currency, m2.content.currency) else null
    budget1.set(pair?.first)
    budget2.set(pair?.second)
  }

  override fun buildItems(): List<TransactionContentItem>? {
    val m1 = money1.value ?: return null
    val b1 = budget1.value ?: return null
    val m2 = money2.value ?: return null
    val b2 = budget2.value ?: return null
    if (m1.content.currency != b1.content.currency) return null
    if (m2.content.currency != b2.content.currency) return null
    val s1 = amount1Field.text.toRawMoneyOrNull(digitsOf(m1, currencyService))?.value?.takeIf { it > 0 } ?: return null
    val s2 = amount2Field.text.toRawMoneyOrNull(digitsOf(m2, currencyService))?.value?.takeIf { it > 0 } ?: return null
    fun item(account: AccountObservable, value: Long) =
      TransactionContentItem(AccountId(account.uuid), RawMoney(value), "", false)
    return listOf(item(m1, -s1), item(b1, -s1), item(m2, s2), item(b2, s2))
  }

  override fun syncFrom(items: List<TransactionContentItem>) {
    populating = true
    try {
      val groups = items.groupBy { accountOf(it)?.content?.currency }.entries.filter { it.key != null }
      val source = groups.firstOrNull { g -> g.value.any { it.money.value < 0 } }
      val target = groups.firstOrNull { it !== source }
      fillSide(source, money1, budget1, amount1Field)
      fillSide(target, money2, budget2, amount2Field)
      refreshLabels()
    } finally {
      populating = false
    }
  }

  private fun fillSide(
    group: Map.Entry<CurrencyId?, List<TransactionContentItem>>?,
    moneyField: AccountField,
    budgetField: AccountField,
    amountField: TextField,
  ) {
    val moneyItem = group?.value?.firstOrNull { accountOf(it)?.content?.kind == AccountKind.MONEY }
    val budgetItem = group?.value?.firstOrNull { accountOf(it)?.content?.kind == AccountKind.BUDGET }
    moneyField.set(accountOf(moneyItem))
    budgetField.set(accountOf(budgetItem))
    amountField.text = amountText(moneyItem)
  }

  private fun accountOf(item: TransactionContentItem?): AccountObservable? =
    item?.let { accountService.accounts[it.account.uuid] }

  private fun amountText(item: TransactionContentItem?): String =
    item?.let { RawMoney(abs(it.money.value)).format(digitsOf(accountOf(it), currencyService)) } ?: ""

  override fun reset() {
    populating = true
    try {
      listOf(money1, budget1, money2, budget2).forEach { it.set(null) }
      amount1Field.text = ""
      amount2Field.text = ""
    } finally {
      populating = false
    }
  }

  override fun primaryAccount(): AccountObservable? = money1.value
  override fun setPrimaryAccount(account: AccountObservable?) = money1.set(account)
  override fun lastFieldBeforeDescription(): Node = amount2Field

  override fun applyReadOnly() {
    listOf(money1, budget1, money2, budget2).forEach {
      it.pickButton.isVisible = false
      it.pickButton.isManaged = false
      it.removeButton.isVisible = false
      it.removeButton.isManaged = false
      it.comboBox.isDisable = true
    }
    listOf(amount1Field, amount2Field).forEach {
      it.isEditable = false
      it.isFocusTraversable = false
    }
    useExchangeAccountsCheckbox.isVisible = false
    useExchangeAccountsCheckbox.isManaged = false
  }
}
