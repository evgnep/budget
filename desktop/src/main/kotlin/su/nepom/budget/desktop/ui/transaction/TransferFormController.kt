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
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toRawMoneyOrNull
import kotlin.math.abs

// "Перевод" - a same-currency, same-kind transfer between two accounts.
class TransferFormController @Inject constructor(
  private val accountService: AccountService,
  private val currencyService: CurrencyService,
  private val accountPicker: AccountPicker,
) : Controller, OperationTypeForm {

  @FXML
  private lateinit var fromCombo: SearchableComboBox<AccountObservable>
  @FXML
  private lateinit var fromButton: Button
  @FXML
  private lateinit var fromClearButton: Button
  @FXML
  private lateinit var toCombo: SearchableComboBox<AccountObservable>
  @FXML
  private lateinit var toButton: Button
  @FXML
  private lateinit var toClearButton: Button
  @FXML
  private lateinit var amountField: TextField
  @FXML
  private lateinit var currencyLabel: Label
  @FXML
  private lateinit var swapAccountsButton: Button

  private var populating = false

  lateinit var from: AccountField
    private set
  lateinit var to: AccountField
    private set

  override var onChanged: (() -> Unit)? = null

  fun configure(stageProvider: () -> Stage) {
    from = AccountField(
      fromCombo, fromButton, fromClearButton,
      { to.value?.content?.kind }, { to.value?.content?.currency },
      accountService, currencyService, accountPicker, stageProvider,
    )
    to = AccountField(
      toCombo, toButton, toClearButton,
      { from.value?.content?.kind }, { from.value?.content?.currency },
      accountService, currencyService, accountPicker, stageProvider,
    )
    from.account.addListener { _, _, _ -> fieldChanged() }
    to.account.addListener { _, _, _ -> fieldChanged() }
    amountField.textProperty().addListener { _, _, _ -> fieldChanged() }
    installFormulaEvaluation(amountField) { digitsOf(from.value, currencyService) }

    // swaps "Со счёта" / "На счёт" without touching the amount
    swapAccountsButton.setOnAction {
      val f = from.value
      val t = to.value
      from.set(t)
      to.set(f)
    }
  }

  private fun fieldChanged() {
    refreshLabels()
    if (!populating) onChanged?.invoke()
  }

  override fun refreshLabels() {
    currencyLabel.text = from.value?.let { currencyName(it, currencyService) } ?: ""
  }

  override fun buildItems(): List<TransactionContentItem>? {
    val fromAccount = from.value ?: return null
    val toAccount = to.value ?: return null
    if (fromAccount.content.currency != toAccount.content.currency) return null
    if (fromAccount.content.kind != toAccount.content.kind) return null
    val amount = amountField.text.toRawMoneyOrNull(digitsOf(fromAccount, currencyService))
      ?.value?.takeIf { it > 0 } ?: return null
    fun item(account: AccountObservable, value: Long) =
      TransactionContentItem(AccountId(account.uuid), RawMoney(value), "", false)
    return listOf(item(fromAccount, -amount), item(toAccount, amount))
  }

  override fun syncFrom(items: List<TransactionContentItem>) {
    populating = true
    try {
      val negItem = items.minByOrNull { it.money.value }
      val posItem = items.maxByOrNull { it.money.value }
      from.set(accountOf(negItem))
      to.set(accountOf(posItem))
      amountField.text = amountText(posItem)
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
      amountField.text = ""
    } finally {
      populating = false
    }
  }

  override fun primaryAccount(): AccountObservable? = from.value
  override fun setPrimaryAccount(account: AccountObservable?) = from.set(account)
  override fun secondaryAccount(): AccountObservable? = to.value
  override fun setSecondaryAccount(account: AccountObservable?) = to.set(account)
  override fun amountText(): String = amountField.text
  override fun setAmountText(text: String) {
    amountField.text = text
  }

  override fun lastFieldBeforeDescription(): Node = amountField

  override fun applyReadOnly() {
    listOf(from, to).forEach {
      it.pickButton.isVisible = false
      it.pickButton.isManaged = false
      it.removeButton.isVisible = false
      it.removeButton.isManaged = false
      it.comboBox.isDisable = true
    }
    amountField.isEditable = false
    amountField.isFocusTraversable = false
    swapAccountsButton.isVisible = false
    swapAccountsButton.isManaged = false
  }
}
