package su.nepom.budget.utils

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.event.TransactionContentItemAndTransaction
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.RawMoney
import kotlin.time.Duration.Companion.milliseconds

private const val PAGE_SIZE = 500

/** [balanceWeight] of every account of [accounts] for the days `[from, to]`. */
fun TransactionDao.balanceWeights(
  accounts: Set<AccountId>,
  from: LocalDate,
  to: LocalDate,
  timeZone: TimeZone = TimeZone.currentSystemDefault(),
): Map<AccountId, Long> {
  // empty set means "all accounts" for the dao
  if (accounts.isEmpty()) return emptyMap()
  val start = from.atStartOfDayIn(timeZone)
  val restsBefore = accountRest(accounts, start - 1.milliseconds)
  val filter = TransactionDao.Filter(from = start, to = to.endOfDay(timeZone), accounts = accounts)
  val movements = items(filter).groupBy(
    { it.item.account },
    { DatedAmount(it.content.date.toLocalDate(timeZone), it.item.money) },
  )
  return accounts.associateWith {
    balanceWeight(restsBefore[it]?.takeIf { m -> m.value > 0 } ?: RawMoney.ZERO, movements[it].orEmpty(), from, to)
  }
}

/** Rest of the account at the end of [date]. */
fun TransactionDao.restAtEndOf(
  account: AccountId,
  date: LocalDate,
  timeZone: TimeZone = TimeZone.currentSystemDefault(),
): RawMoney = accountRest(setOf(account), date.endOfDay(timeZone))[account] ?: RawMoney.ZERO

/** Date of the last transaction which moved money from [source] to any of [targets]. */
fun TransactionDao.lastInterestDistributionDate(
  source: AccountId,
  targets: Set<AccountId>,
  timeZone: TimeZone = TimeZone.currentSystemDefault(),
): LocalDate? = itemSequence(TransactionDao.Filter(accounts = setOf(source)))
  .firstOrNull { row ->
    row.item.money.value < 0 && row.content.items.any { it.account in targets && it.money.value > 0 }
  }
  ?.content?.date?.toLocalDate(timeZone)

private fun LocalDate.endOfDay(timeZone: TimeZone): Instant =
  plus(1, DateTimeUnit.DAY).atStartOfDayIn(timeZone) - 1.milliseconds

private fun TransactionDao.items(filter: TransactionDao.Filter): List<TransactionContentItemAndTransaction> =
  itemSequence(filter).toList()

// newest first, pages are loaded only when needed
private fun TransactionDao.itemSequence(filter: TransactionDao.Filter): Sequence<TransactionContentItemAndTransaction> =
  generateSequence(0) { it + PAGE_SIZE }
    .map { getItemsByQuery(TransactionDao.Query(filter, offset = it, limit = PAGE_SIZE)) }
    .takeWhile { it.isNotEmpty() }
    .flatten()
