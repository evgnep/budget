package su.nepom.budget.android.account

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import su.nepom.budget.android.currency.CurrencyRepository
import su.nepom.budget.android.util.live.LiveEntityList
import su.nepom.budget.android.util.live.MutableLiveEntity
import su.nepom.budget.android.util.live.MutableLiveEntityList
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.model.AccountRest
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.Event
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.ReservedAmount
import su.nepom.budget.utils.calculateDailyBalance
import su.nepom.budget.utils.toBigDecimal
import su.nepom.budget.utils.toLocalDate

// AccountExtendedContent embeds a snapshot of the account's currency, so a live account entry
// must refresh not only on its own ACCOUNT/ACCOUNT_REST events but also whenever that currency's
// own content changes (e.g. it gets renamed) - even though currency events aren't in
// subscribeKinds below. That is handled separately in the init block via CurrencyRepository.
@OptIn(ExperimentalCoroutinesApi::class)
class AccountRepository(
  private val session: Session,
  scope: CoroutineScope,
  private val currencyRepository: CurrencyRepository,
) {
  private companion object {
    val logger = KotlinLogging.logger {}
  }

  private val mutableAccounts: MutableLiveEntityList<AccountExtendedContent> = MutableLiveEntityList(
    "accounts",
    session,
    scope,
    setOf(Db.SubscribeKind.ACCOUNT, Db.SubscribeKind.ACCOUNT_REST, Db.SubscribeKind.CURRENCY),
    { loadInitial() },
    ::processDbEvents,
  )

  val accounts: LiveEntityList<AccountExtendedContent> = mutableAccounts

  // "остаток на день" (see docs/budget.md), null for accounts without an active budget - same
  // combination of sumReservedByAccount + calculateDailyBalance as the desktop app uses
  // (BalanceController/AccountsRestWidgetController).
  private suspend fun Session.dailyBalanceFor(account: AccountContent, rest: RawMoney, today: LocalDate): RawMoney? {
    if (!account.isBudgeted) return null
    val reserved = transactionDao.sumReservedByAccount(setOf(account.id), today)[account.id]
    val reservedItems = if (reserved != null && reserved.value != 0L)
      listOf(ReservedAmount(reserved, today.plus(1, DateTimeUnit.DAY))) else emptyList()
    return calculateDailyBalance(rest, today, account.budget, reservedItems)
  }

  private suspend fun Session.loadInitial(): List<MutableLiveEntity<AccountExtendedContent>> {
    val accounts = accountDao.getAll()
    val ids = accounts.mapTo(mutableSetOf()) { it.id }
    val rests = transactionDao.accountRest(ids)
    val today = Clock.System.now().toLocalDate()
    val requiredCurrencies = accounts.mapTo(mutableSetOf()) { it.currency.uuid }
    val currenciesById = currencyRepository.currencies.items
      .first { loaded -> requiredCurrencies.all { id -> loaded.any { it.uuid == id } } }
      .associateBy { it.uuid }
    return accounts.mapNotNull { account ->
      val currency = currenciesById[account.currency.uuid]?.content?.value
      val rest = rests[account.id] ?: RawMoney.ZERO
      if (currency == null) {
        logger.error { "No currency for $account" }
        null
      } else MutableLiveEntity(
        AccountExtendedContent(
          account,
          rest.toBigDecimal(currency.digitsAfterPoint),
          currency,
          dailyBalanceFor(account, rest, today),
        ))
    }
  }

  private suspend fun processDbEvents(
    events: Collection<Event<*>>,
    target: MutableLiveEntityList<AccountExtendedContent>,
  ) {
    val today = Clock.System.now().toLocalDate()
    events.forEach { event ->
      when (val content = event.content) {
        is AccountContent -> {
          val current = target[content.uuid]
          if (current != null) {
            val previous = current.content.value
            val dailyBalance = session.coroDbOp {
              val rest = transactionDao.accountRest(setOf(content.id))[content.id] ?: RawMoney.ZERO
              dailyBalanceFor(content, rest, today)
            }
            current.update(previous.copy(account = content, dailyBalance = dailyBalance))
          } else {
            val rest = session.coroDbOp {
              transactionDao.accountRest(setOf(content.id))[content.id] ?: RawMoney.ZERO
            }
            val currency = currencyRepository.currencies[content.currency.uuid]?.content?.value
            if (currency == null) {
              logger.error { "No currency for $content" }
            } else {
              val dailyBalance = session.coroDbOp { dailyBalanceFor(content, rest, today) }
              target.add(
                MutableLiveEntity(
                  AccountExtendedContent(
                    content,
                    rest.toBigDecimal(currency.digitsAfterPoint),
                    currency,
                    dailyBalance,
                  )
                )
              )
            }
          }
        }
        is AccountRest -> {
          val account = target[content.uuid]?.content?.value ?: return@forEach
          val dailyBalance = session.coroDbOp { dailyBalanceFor(account.account, content.rest, today) }
          target[account.uuid]?.update(
            account.copy(
              rest = content.rest.toBigDecimal(account.currency.digitsAfterPoint),
              dailyBalance = dailyBalance,
            ))
        }
        is CurrencyContent -> {
          target.items.value.forEach { account ->
            val accountContent = account.content.value
            if (accountContent.account.currency == content.id) {
              account.update(accountContent.copy(currency = content))
            }
          }
        }
      }
    }
  }
}
