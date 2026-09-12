package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.css.PseudoClass
import javafx.fxml.FXML
import javafx.scene.control.Label
import javafx.scene.control.ProgressBar
import javafx.scene.layout.VBox
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.format

/**
 * One account's current balance card, shown inside AccountRestsController's FlowPane (see
 * accountRests.fxml) and MainAccountsController's FlowPane (see mainAccounts.fxml). [setAccount]
 * is called by the host right after the card is created, from the FXMLLoader's controller
 * factory - before @FXML fields are injected - so the actual binding happens in [initialize]
 * instead, same as AccountPickerController.configure()/initialize().
 *
 * [account] outlives this controller (it lives in AccountService.accounts for the whole session) -
 * every listener registered on it here goes through [weakListeners], so a single dispose() call
 * detaches all of them instead of undoing each field by hand.
 *
 * [daily]/[norm] are a snapshot computed by the host at load time (a "остаток на день" for
 * AccountKind.BUDGET accounts) - they are not kept live, the host just recreates the card when
 * they need to change (see MainAccountsController.reload()).
 */
class AccountRestWidgetController @Inject constructor() : Controller, Disposable {
    @FXML private lateinit var nameLabel: Label
    @FXML private lateinit var kindLabel: Label
    @FXML private lateinit var restLabel: Label
    @FXML private lateinit var currencyLabel: Label
    @FXML private lateinit var creditLimitRestBox: VBox
    @FXML private lateinit var creditLimitRestLabel: Label
    @FXML private lateinit var creditLimitRestCurrencyLabel: Label
    @FXML private lateinit var dailyBox: VBox
    @FXML private lateinit var dailyLabel: Label
    @FXML private lateinit var dailyCurrencyLabel: Label
    @FXML private lateinit var dailyProgressBar: ProgressBar

    private val weakListeners = WeakListeners()
    private lateinit var account: AccountObservable
    private var daily: RawMoney? = null
    private var norm: RawMoney? = null

    fun setAccount(account: AccountObservable, daily: RawMoney? = null, norm: RawMoney? = null) {
        this.account = account
        this.daily = daily
        this.norm = norm
    }

    @FXML
    private fun initialize() {
        kindLabel.text = kindText(account.content.kind)
        weakListeners.addListenerAndCallNow(account.name) { _, _, name -> nameLabel.text = name }
        weakListeners.addListenerAndCallNow(account.currency) { _, _, _ -> updateRestAndCurrency() }
        weakListeners.addListenerAndCallNow(account.restProperty) { _, _, _ -> updateRestAndCurrency() }
        weakListeners.addListenerAndCallNow(account.creditLimit) { _, _, _ -> updateRestAndCurrency() }
    }

    override fun dispose() {
        weakListeners.dispose()
    }

    private fun updateRestAndCurrency() {
        val currency = account.currency.get()?.content
        val digits = currency?.digitsAfterPoint ?: 2
        val currencyText = currency?.symbol?.takeIf { it.isNotEmpty() } ?: currency?.name ?: ""
        val rest = account.restProperty.get()
        currencyLabel.text = currencyText
        restLabel.text = rest.format(digits)
        restLabel.pseudoClassStateChanged(NEGATIVE, rest.value < 0)

        val creditLimit = account.content.creditLimit
        val showCreditLimit = creditLimit.value != 0L
        creditLimitRestBox.isVisible = showCreditLimit
        creditLimitRestBox.isManaged = showCreditLimit
        if (showCreditLimit) {
            val creditLimitRest = RawMoney(creditLimit.value + rest.value)
            creditLimitRestLabel.text = creditLimitRest.format(digits)
            creditLimitRestLabel.pseudoClassStateChanged(NEGATIVE, creditLimitRest.value < 0)
            creditLimitRestCurrencyLabel.text = currencyText
        }

        updateDaily(digits, currencyText)
    }

    private fun updateDaily(digits: Int, currencyText: String) {
        val daily = this.daily
        dailyBox.isVisible = daily != null
        dailyBox.isManaged = daily != null
        if (daily == null) return

        dailyLabel.text = daily.format(digits)
        dailyLabel.pseudoClassStateChanged(NEGATIVE, daily.value < 0)
        dailyCurrencyLabel.text = currencyText

        val norm = this.norm
        val showProgress = norm != null && norm.value > 0
        dailyProgressBar.isVisible = showProgress
        dailyProgressBar.isManaged = showProgress
        if (showProgress) {
            val ratio = daily.value.toDouble() / norm!!.value.toDouble()
            dailyProgressBar.progress = ratio.coerceIn(0.0, 1.0)
            dailyProgressBar.style = "-fx-accent: ${progressColor(ratio)};"
        }
    }

    private fun progressColor(ratio: Double): String = when {
        ratio >= 1.0 -> "#2e7d32"
        ratio >= 0.0 -> "#ef6c00"
        else -> "#c62828"
    }

    private fun kindText(kind: AccountKind): String = when (kind) {
        AccountKind.MONEY -> "Деньги"
        AccountKind.BUDGET -> "Бюджет"
    }

    private companion object {
        val NEGATIVE: PseudoClass = PseudoClass.getPseudoClass("negative")
    }
}
