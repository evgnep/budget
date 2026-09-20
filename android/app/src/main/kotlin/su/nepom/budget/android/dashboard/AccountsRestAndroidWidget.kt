package su.nepom.budget.android.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.datetime.Clock
import su.nepom.budget.android.account.AccountExtendedContent
import su.nepom.budget.android.exchangerates.ExchangeRatesRepository
import su.nepom.budget.android.util.StateFlowStore
import su.nepom.budget.android.util.negativeRed
import su.nepom.budget.android.util.positiveGreen
import su.nepom.budget.android.util.warningOrange
import su.nepom.budget.event.AccountsRestWidget
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.dailyAllowanceOn
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toBigDecimal
import su.nepom.budget.utils.toLocalDate
import su.nepom.budget.utils.toRawMoney
import java.time.LocalDate as JavaLocalDate

// See docs/budget.md and the desktop counterpart
// su.nepom.budget.desktop.ui.dashboard.AccountsRestWidgetController.
class AccountsRestAndroidWidget(
  private val widget: AccountsRestWidget,
  private val allAccounts: StateFlowStore<AccountExtendedContent>,
  private val ratesRepository: ExchangeRatesRepository,
) : AndroidWidget {

  override val isHalfWidth: Boolean
    // пока оставлена как заглушка. По хорошему надо смотреть на
    get() = false // widget.accountIds.size == 1 && widget.totalCurrency == null

  @Composable
  override fun Content(modifier: Modifier) {
    val allAccountsMap by allAccounts.map.collectAsStateWithLifecycle()
    // collectAsStateWithLifecycle() is @Composable, so it must be called unconditionally here -
    // the actual value extraction is deferred to derivedStateOf below so it isn't redone (and
    // the card doesn't get rebuilt) on every unrelated recomposition of this widget.
    val accountStates = widget.accountIds.mapNotNull { id -> allAccountsMap[id.uuid] }
      .map { it.collectAsStateWithLifecycle() }
    val accounts by remember(accountStates) {
      derivedStateOf { accountStates.map { it.value } }
    }
    Card(modifier = modifier.fillMaxWidth()) {
      Column(modifier = Modifier.padding(16.dp)) {
        Text(
          widget.name ?: accounts.firstOrNull()?.account?.name ?: "",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
        )
        Spacer4()
        if (accounts.size == 1) {
          SingleAccountContent(accounts[0])
        } else {
          GroupedAccountsContent(accounts)
        }
        TotalRow(widget, accounts, ratesRepository)
      }
    }
  }
}

@Composable
private fun Spacer4() = Spacer(Modifier.height(4.dp))

@Composable
private fun MoneyRow(label: String, amount: RawMoney, digits: Int, currencyText: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium)
    Row {
      Text(
        amount.format(digits),
        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
        color = if (amount.value < 0) negativeRed else Color.Unspecified,
      )
      Text(" $currencyText", style = MaterialTheme.typography.bodyLarge)
    }
  }
}

@Composable
private fun SingleAccountContent(account: AccountExtendedContent) {
  val currency = account.currency
  val digits = currency.digitsAfterPoint
  val currencyText = currency.symbol.ifEmpty { currency.name }
  val rest = account.rest.toRawMoney(digits)

  MoneyRow(account.account.kind.label, rest, digits, currencyText)

  val dailyBalance = account.dailyBalance
  if (account.account.isBudgeted && dailyBalance != null) {
    Spacer4()
    MoneyRow("Остаток на день", dailyBalance, digits, currencyText)
    val norm = dailyAllowanceOn(Clock.System.now().toLocalDate(), account.account.budget)
    if (norm != null && norm.value > 0) {
      val ratio = (dailyBalance.value.toDouble() / norm.value.toDouble()).coerceIn(0.0, 1.0)
      val color = when {
        dailyBalance.value < 0 -> negativeRed
        ratio >= 1.0 -> positiveGreen
        else -> warningOrange
      }
      LinearProgressIndicator(
        progress = { ratio.toFloat() },
        color = color,
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = 4.dp),
      )
    }
  }

  val creditLimit = account.account.creditLimit
  if (creditLimit.value != 0L) {
    Spacer4()
    val creditLimitRest = RawMoney(creditLimit.value + rest.value)
    MoneyRow("Кредитный остаток", creditLimitRest, digits, currencyText)
  }
}

@Composable
private fun GroupedAccountsContent(accounts: List<AccountExtendedContent>) {
  accounts.groupBy { it.account.kind }
    .entries
    .sortedBy { it.key.label }
    .forEach { (kind, kindAccounts) ->
      Spacer4()
      Text(
        kind.label,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
      val byCurrency = kindAccounts.groupBy { it.currency }
      byCurrency.entries
        .sortedBy { it.key.name }
        .map { (currency, currencyAccounts) ->
          currency to currencyAccounts.fold(RawMoney.ZERO) { acc, a ->
            RawMoney(acc.value + a.rest.toRawMoney(currency.digitsAfterPoint).value)
          }
        }
        .filter { byCurrency.size == 1 || it.second.value != 0L }
        .forEach { (currency, sum) ->
          val currencyText = currency.symbol.ifEmpty { currency.name }
          MoneyRow("", sum, currency.digitsAfterPoint, currencyText)
        }
    }
}

@Composable
private fun TotalRow(
  widget: AccountsRestWidget,
  accounts: List<AccountExtendedContent>,
  ratesRepository: ExchangeRatesRepository,
) {
  val totalCurrencyId = widget.totalCurrency ?: return
  val totalCurrency =
    accounts.map { it.currency }.firstOrNull { it.id == totalCurrencyId } ?: return
  val sumsByCurrency = accounts.groupBy { it.currency }
    .mapValues { (currency, list) ->
      list.fold(RawMoney.ZERO) { acc, a -> RawMoney(acc.value + a.rest.toRawMoney(currency.digitsAfterPoint).value) }
    }
    .filterValues { it.value != 0L }
  if (sumsByCurrency.size <= 1) return

  var rates by remember { mutableStateOf<CurrenciesExchangeRatesContent?>(null) }
  LaunchedEffect(accounts, totalCurrencyId) {
    rates = ratesRepository.ratesFor(JavaLocalDate.now())
  }

  val total = sumsByCurrency.entries.sumOf { (currency, sum) ->
    convert(sum, currency, totalCurrency, rates)
  }
  Spacer4()
  val totalRaw =
    RawMoney(Math.round(total * Math.pow(10.0, totalCurrency.digitsAfterPoint.toDouble())))
  MoneyRow(
    "Итого",
    totalRaw,
    totalCurrency.digitsAfterPoint,
    totalCurrency.symbol.ifEmpty { totalCurrency.name })
}

// same USD-pivot conversion as the desktop AccountsRestWidgetController
private fun convert(
  raw: RawMoney,
  from: CurrencyContent,
  to: CurrencyContent,
  rates: CurrenciesExchangeRatesContent?,
): Double {
  if (raw.value == 0L) return 0.0
  if (from.id == to.id) return raw.toBigDecimal(from.digitsAfterPoint).toDouble()
  if (rates == null) return 0.0
  val rateFrom = rates.rates[from.officialCode.lowercase()] ?: return 0.0
  val rateTo = rates.rates[to.officialCode.lowercase()] ?: return 0.0
  if (rateFrom == 0.0) return 0.0
  val usd = raw.toBigDecimal(from.digitsAfterPoint).toDouble() / rateFrom
  return usd * rateTo
}
