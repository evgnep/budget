package su.nepom.budget.desktop.ui.transaction.detail

import jakarta.inject.Inject
import su.nepom.budget.db.dao.AccountDao
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.utils.toBigDecimal
import java.math.RoundingMode

// shared currency-exchange-accounts lookup (see docs/budget.md, AccountContent.pairCurrency),
// used by both ExchangeFormController ("Использовать счета обмена") and
// CurrencyTransferFormController (every currency transfer goes through such a pair).
class ExchangeAccountsHelper @Inject constructor(
  private val dbService: DbService,
  private val accountService: AccountService,
  private val currencyService: CurrencyService,
) {

  fun resolveExchangePair(currencyOne: CurrencyId, currencyTwo: CurrencyId): Pair<AccountObservable, AccountObservable>? {
    val session = dbService.sessionProperty.value ?: return null
    val result = session.accountDao.getCurrencyExchangeAccounts(currencyOne, currencyTwo)
    val success = result as? AccountDao.CurrencyExchangeAccount.Success ?: return null
    val one = accountService.accounts[success.one.uuid] ?: return null
    val two = accountService.accounts[success.two.uuid] ?: return null
    return one to two
  }

  // rest-implied rate between a pair of currency exchange accounts, or an explanatory message
  // when the pair is not configured / has no rest to compute a rate from
  fun exchangeRateText(one: AccountObservable?, two: AccountObservable?): String {
    if (one == null || two == null) return "Нет счетов обмена для этой пары валют"
    val d1 = digitsOf(one, currencyService)
    val d2 = digitsOf(two, currencyService)
    val restOne = one.restProperty.get().toBigDecimal(d1)
    val restTwo = two.restProperty.get().toBigDecimal(d2)
    if (restOne.signum() == 0 || restTwo.signum() == 0) return "Курс счетов обмена: нет остатка"
    val c1 = currencyName(one, currencyService)
    val c2 = currencyName(two, currencyService)
    // one account of the pair always has a negative rest, the other positive - negate to get a
    // positive rate
    val r1 = restTwo.divide(restOne, 6, RoundingMode.HALF_UP).negate().stripTrailingZeros().toPlainString()
    val r2 = restOne.divide(restTwo, 6, RoundingMode.HALF_UP).negate().stripTrailingZeros().toPlainString()
    return "Курс счетов обмена: 1 $c1 = $r1 $c2, 1 $c2 = $r2 $c1"
  }
}
