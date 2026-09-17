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
import su.nepom.budget.utils.toBigDecimal
import su.nepom.budget.utils.toRawMoney
import su.nepom.budget.utils.toRawMoneyOrNull
import java.math.RoundingMode
import kotlin.math.abs

// "Перевод валюты" - moving budget between two currencies through a pair of currency exchange
// accounts (see docs/budget.md, AccountContent.pairCurrency). Every such operation needs a
// configured exchange pair - unlike ExchangeFormController's "Использовать счета обмена", which
// is optional there, it is mandatory here.
class CurrencyTransferFormController @Inject constructor(
  private val accountService: AccountService,
  private val currencyService: CurrencyService,
  private val accountPicker: AccountPicker,
  private val exchangeAccountsHelper: ExchangeAccountsHelper,
) : Controller, OperationTypeForm {

  @FXML
  private lateinit var fromCombo: SearchableComboBox<AccountObservable>
  @FXML
  private lateinit var fromButton: Button
  @FXML
  private lateinit var fromClearButton: Button
  @FXML
  private lateinit var amount1Field: TextField
  @FXML
  private lateinit var currency1Label: Label
  @FXML
  private lateinit var toCombo: SearchableComboBox<AccountObservable>
  @FXML
  private lateinit var toButton: Button
  @FXML
  private lateinit var toClearButton: Button
  @FXML
  private lateinit var amount2Field: TextField
  @FXML
  private lateinit var currency2Label: Label
  @FXML
  private lateinit var rateLabel: Label
  @FXML
  private lateinit var swapAccountsButton: Button

  private var populating = false

  // guards recomputeAmount against re-entering itself while it writes the counterpart amount field
  private var updatingAmounts = false

  lateinit var from: AccountField
    private set
  lateinit var to: AccountField
    private set

  override var onChanged: (() -> Unit)? = null

  fun configure(stageProvider: () -> Stage) {
    from = AccountField(
      fromCombo, fromButton, fromClearButton,
      { AccountKind.BUDGET }, { null },
      accountService, currencyService, accountPicker, stageProvider,
    )
    to = AccountField(
      toCombo, toButton, toClearButton,
      { AccountKind.BUDGET }, { null },
      accountService, currencyService, accountPicker, stageProvider,
    )
    from.account.addListener { _, _, _ -> fieldChanged() }
    to.account.addListener { _, _, _ -> fieldChanged() }

    // typing an amount on one side recomputes the other from the exchange accounts' rest ratio
    amount1Field.textProperty().addListener { _, _, _ ->
      if (!updatingAmounts) recomputeAmount(editedFirst = true)
      fieldChanged()
    }
    amount2Field.textProperty().addListener { _, _, _ ->
      if (!updatingAmounts) recomputeAmount(editedFirst = false)
      fieldChanged()
    }
    installFormulaEvaluation(amount1Field) { digitsOf(from.value, currencyService) }
    installFormulaEvaluation(amount2Field) { digitsOf(to.value, currencyService) }

    swapAccountsButton.setOnAction {
      val f = from.value
      val t = to.value
      val a1 = amount1Field.text
      val a2 = amount2Field.text
      from.set(t)
      to.set(f)
      amount1Field.text = a2
      amount2Field.text = a1
    }
  }

  private fun fieldChanged() {
    refreshLabels()
    if (!populating) onChanged?.invoke()
  }

  override fun refreshLabels() {
    currency1Label.text = from.value?.let { currencyName(it, currencyService) } ?: ""
    currency2Label.text = to.value?.let { currencyName(it, currencyService) } ?: ""
    val f = from.value
    val t = to.value
    rateLabel.text = if (f == null || t == null) "" else {
      val pair = exchangeAccountsHelper.resolveExchangePair(f.content.currency, t.content.currency)
      exchangeAccountsHelper.exchangeRateText(pair?.first, pair?.second)
    }
  }

  // auto-fills the counterpart amount from the exchange accounts' rest ratio
  private fun recomputeAmount(editedFirst: Boolean) {
    val f = from.value ?: return
    val t = to.value ?: return
    val pair = exchangeAccountsHelper.resolveExchangePair(f.content.currency, t.content.currency) ?: return
    val d1 = digitsOf(f, currencyService)
    val d2 = digitsOf(t, currencyService)
    val restOne = pair.first.restProperty.get().toBigDecimal(d1)
    val restTwo = pair.second.restProperty.get().toBigDecimal(d2)
    if (restOne.signum() == 0 || restTwo.signum() == 0) return
    updatingAmounts = true
    try {
      // one account of the pair always has a negative rest, the other positive - negate to get a
      // positive amount
      if (editedFirst) {
        val amount1 = amount1Field.text.toRawMoneyOrNull(d1)?.takeIf { it.value > 0 } ?: return
        val amount2 = amount1.toBigDecimal(d1).multiply(restTwo).divide(restOne, 10, RoundingMode.HALF_UP).negate()
        amount2Field.text = amount2.toRawMoney(d2).format(d2)
      } else {
        val amount2 = amount2Field.text.toRawMoneyOrNull(d2)?.takeIf { it.value > 0 } ?: return
        val amount1 = amount2.toBigDecimal(d2).multiply(restOne).divide(restTwo, 10, RoundingMode.HALF_UP).negate()
        amount1Field.text = amount1.toRawMoney(d1).format(d1)
      }
    } finally {
      updatingAmounts = false
    }
  }

  override fun buildItems(): List<TransactionContentItem>? {
    val fromAccount = from.value ?: return null
    val toAccount = to.value ?: return null
    val pair = exchangeAccountsHelper.resolveExchangePair(fromAccount.content.currency, toAccount.content.currency) ?: return null
    val amount1 = amount1Field.text.toRawMoneyOrNull(digitsOf(fromAccount, currencyService))?.value?.takeIf { it > 0 } ?: return null
    val amount2 = amount2Field.text.toRawMoneyOrNull(digitsOf(toAccount, currencyService))?.value?.takeIf { it > 0 } ?: return null
    fun item(account: AccountObservable, value: Long) =
      TransactionContentItem(AccountId(account.uuid), RawMoney(value), "", false)
    return listOf(item(fromAccount, -amount1), item(pair.first, amount1), item(toAccount, amount2), item(pair.second, -amount2))
  }

  override fun syncFrom(items: List<TransactionContentItem>) {
    populating = true
    try {
      // in each currency group the exchange-pair account is the one with pairCurrency set - the
      // other item is the actual "from"/"to" account being transferred
      val groups = items.groupBy { accountOf(it)?.content?.currency }.entries.filter { it.key != null }
      fun mainItem(group: Map.Entry<*, List<TransactionContentItem>>?) =
        group?.value?.firstOrNull { accountOf(it)?.content?.pairCurrency == null }
      val fromGroup = groups.firstOrNull { g -> mainItem(g)?.money?.value?.let { it < 0 } == true }
      val toGroup = groups.firstOrNull { it !== fromGroup }
      val fromItem = mainItem(fromGroup)
      val toItem = mainItem(toGroup)
      from.set(accountOf(fromItem))
      to.set(accountOf(toItem))
      amount1Field.text = amountText(fromItem)
      amount2Field.text = amountText(toItem)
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
      from.set(null)
      to.set(null)
      amount1Field.text = ""
      amount2Field.text = ""
    } finally {
      populating = false
    }
  }

  override fun primaryAccount(): AccountObservable? = from.value
  override fun setPrimaryAccount(account: AccountObservable?) = from.set(account)
  override fun lastFieldBeforeDescription(): Node = amount2Field

  // the exchange accounts' rest ratio must be known (both non-zero) to compute the transferred
  // amount - a zero rest on either account is an error here, not just "rate unknown"
  override fun validationProblems(): List<String> {
    val f = from.value ?: return emptyList()
    val t = to.value ?: return emptyList()
    val pair = exchangeAccountsHelper.resolveExchangePair(f.content.currency, t.content.currency)
      ?: return listOf("Нет счетов обмена для валют ${currencyName(f, currencyService)} / ${currencyName(t, currencyService)}")
    val restOne = pair.first.restProperty.get().toBigDecimal(digitsOf(f, currencyService))
    val restTwo = pair.second.restProperty.get().toBigDecimal(digitsOf(t, currencyService))
    if (restOne.signum() == 0 || restTwo.signum() == 0) {
      return listOf("Курс обмена неизвестен: нулевой остаток на счёте обмена")
    }
    return emptyList()
  }

  override fun applyReadOnly() {
    listOf(from, to).forEach {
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
    swapAccountsButton.isVisible = false
    swapAccountsButton.isManaged = false
  }
}
