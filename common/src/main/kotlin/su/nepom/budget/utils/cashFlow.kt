package su.nepom.budget.utils

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CashFlowPlanContent
import su.nepom.budget.event.CashFlowRowContent
import su.nepom.budget.event.MonthlyCashFlowSchedule
import su.nepom.budget.event.OnceCashFlowSchedule
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import java.time.YearMonth
import kotlin.math.abs

// Rules are in docs/cash-flow.md

/** Days around the date of a transaction in which a row can be made done by it. */
const val CASH_FLOW_MATCH_DAYS = 7

/** Percent of the amount of a row: so much the turnover of a transaction can differ. */
const val CASH_FLOW_MATCH_PERCENT = 10

/** The date until rules without an end are built. */
fun CashFlowPlanContent.effectiveHorizon(today: LocalDate): LocalDate = horizon ?: today.plus(12, DateTimeUnit.MONTH)

class CashFlowInput(
  val today: LocalDate,
  val plan: CashFlowPlanContent,
  /** all accounts with the rest on today: accounts of the plan and cards of the rows */
  val accounts: List<CoverageAccount>,
  val subaccounts: List<SubaccountContent>,
  /** rows of other plans are skipped */
  val rows: List<CashFlowRowContent>,
  val converter: MoneyConverter,
  /** null - the horizon of the plan */
  val horizon: LocalDate? = null,
)

/**
 * A row of a plan, or one instance of a rule: [instance] is the date of the instance, then [row] is the rule.
 * Actions for an instance make an exception.
 */
data class CashFlowRef(val row: CashFlowRowContent, val instance: LocalDate? = null) {
  private fun base(): CashFlowRowContent = if (instance == null) row else row.exceptionFor(instance)

  fun done(doneBy: Uuid? = null): CashFlowRowContent = base().copy(done = true, doneBy = doneBy)

  fun moved(date: LocalDate): CashFlowRowContent = base().copy(schedule = OnceCashFlowSchedule(date))

  fun deleted(): CashFlowRowContent = base().copy(isHidden = true)
}

/** The exception for the instance of the rule: the same fields, a single row on the date of the instance. */
fun CashFlowRowContent.exceptionFor(occurrence: LocalDate, id: Uuid = Uuid.generate()): CashFlowRowContent =
  copy(
    id = id, schedule = OnceCashFlowSchedule(occurrence), ruleId = uuid, occurrence = occurrence,
    done = false, doneBy = null, isHidden = false,
  )

enum class CashFlowLineKind {
  /** a single row */
  SINGLE,

  /** an instance of a rule */
  REPEAT,

  /** a row which replaces an instance of a rule */
  EXCEPTION,

  /** the end of a deposit of the plan accounts */
  DEPOSIT,

  /** the reservation of a row: its amount leaves the rest on this date, [CashFlowLine.ownDate] is the date of the row */
  RESERVE,
}

/** One line of the flow: [amount] is in [currency], the rest [balance] is after the line, in the currency of the plan. */
data class CashFlowLine(
  /** the date when the line is counted: today for an overdue row */
  val date: LocalDate,
  /** the date of the row itself */
  val ownDate: LocalDate,
  val description: String,
  val account: AccountContent?,
  val amount: RawMoney,
  val currency: CurrencyId,
  /** null if there is no rate, the line is not counted then */
  val amountInPlan: RawMoney?,
  val balance: RawMoney,
  val belowThreshold: Boolean,
  val kind: CashFlowLineKind,
  /** null for a deposit */
  val ref: CashFlowRef?,
  val subaccount: SubaccountContent? = null,
  val overdue: Boolean = false,
  val uncertain: Boolean = false,
  val remind: Boolean = false,
  /** the date of the reservation of the row: its amount is counted there, not in this line */
  val reservedOn: LocalDate? = null,
)

/**
 * Lines with the flag "remind" which are overdue or are in [days] days from today (including). The order of the
 * lines is kept.
 */
fun CashFlowResult.reminders(days: Int): List<CashFlowLine> {
  val last = today.plus(days, DateTimeUnit.DAY)
  return lines.filter { it.remind && it.ownDate <= last }
}

/** A part of the start rest: the rest of an account or a deposit taken from it. */
data class CashFlowInitialPart(
  val account: AccountContent,
  /** set for a deposit, the amount is negative then */
  val subaccount: SubaccountContent?,
  val amount: RawMoney,
  val amountInPlan: RawMoney,
)

data class CashFlowPoint(val date: LocalDate, val balance: RawMoney)

class CashFlowGap(val from: LocalDate, val shortage: RawMoney)

sealed interface CashFlowWarning {
  data class NoRate(val currency: CurrencyId) : CashFlowWarning

  data class DuplicateException(val ruleId: Uuid, val occurrence: LocalDate, val rows: List<CashFlowRowContent>) :
    CashFlowWarning

  data class DepositExpired(val account: AccountContent, val subaccount: SubaccountContent) : CashFlowWarning

  data class PlanAccountDeleted(val id: AccountId, val account: AccountContent?) : CashFlowWarning

  data class SeveralCardDebtRows(val card: AccountId, val rows: List<CashFlowRowContent>) : CashFlowWarning

  data class CardDebtOfPlanAccount(val card: AccountId, val row: CashFlowRowContent) : CashFlowWarning
}

class CashFlowResult(
  val today: LocalDate,
  val horizon: LocalDate,
  val currency: CurrencyId,
  val threshold: RawMoney,
  val initialBalance: RawMoney,
  val initialParts: List<CashFlowInitialPart>,
  val lines: List<CashFlowLine>,
  /** the smallest rest and its first date, the start rest is on today */
  val minimum: CashFlowPoint,
  val gap: CashFlowGap?,
  val warnings: List<CashFlowWarning>,
)

/** A row or an instance of a rule with the date of its own. */
internal class PlannedRow(val row: CashFlowRowContent, val date: LocalDate) {
  val ref get() = if (row.isRule) CashFlowRef(row, date) else CashFlowRef(row)

  val kind
    get() = when {
      row.isRule -> CashFlowLineKind.REPEAT
      row.isException -> CashFlowLineKind.EXCEPTION
      else -> CashFlowLineKind.SINGLE
    }
}

internal class ExpandedRows(val rows: List<PlannedRow>, val duplicates: List<CashFlowWarning.DuplicateException>)

private const val MAX_INSTANCES = 1200

/** The date of the monthly rule in the month: the last day of the month if it is shorter. */
fun monthlyDate(year: Int, month: Int, day: Int): LocalDate =
  LocalDate(year, month, minOf(day, YearMonth.of(year, month).lengthOfMonth()))

/** Dates of instances of the rule up to [until] (the end of the rule is more important if it is set). */
fun MonthlyCashFlowSchedule.instances(until: LocalDate): List<LocalDate> {
  val end = to ?: until
  val result = mutableListOf<LocalDate>()
  var month = YearMonth.of(from.year, from.monthNumber)
  while (result.size < MAX_INSTANCES) {
    val date = monthlyDate(month.year, month.monthValue, day)
    if (date > end) break
    if (date >= from) result += date
    month = month.plusMonths(1)
  }
  return result
}

/**
 * Rows that are not done and not deleted: single rows, instances of rules (the ones which have an exception are
 * skipped) and exceptions. Of several exceptions of one instance the done one is taken, then the one with the
 * smaller id.
 */
internal fun expandRows(rows: List<CashFlowRowContent>, horizon: LocalDate): ExpandedRows {
  val groups = rows.filter { it.isException }.groupBy { it.ruleId!! to it.occurrence!! }
  val order = compareBy<CashFlowRowContent>({ !it.done }, { it.uuid.id })
  // a deleted exception is not a duplicate of a live one: the user can't see it and can't fix the warning
  val live = groups.mapValues { (_, list) -> list.filter { !it.isHidden }.sortedWith(order) }
  val chosen = groups.mapValues { (key, list) -> live.getValue(key).firstOrNull() ?: list.minWith(order) }
  // the first row of the list is the one which is counted, the others are shown to the user to delete them
  val duplicates = live.filterValues { it.size > 1 }.map { (key, list) ->
    CashFlowWarning.DuplicateException(key.first, key.second, list)
  }
  val result = mutableListOf<PlannedRow>()
  for (row in rows) {
    if (row.isHidden || row.isException) continue
    when (val schedule = row.schedule) {
      is OnceCashFlowSchedule -> if (!row.done) result += PlannedRow(row, schedule.date)
      is MonthlyCashFlowSchedule -> schedule.instances(horizon)
        .filter { (row.uuid to it) !in chosen }
        .forEach { result += PlannedRow(row, it) }
    }
  }
  for (exception in chosen.values) {
    val schedule = exception.schedule as? OnceCashFlowSchedule ?: continue
    if (!exception.isHidden && !exception.done) result += PlannedRow(exception, schedule.date)
  }
  return ExpandedRows(result, duplicates)
}

fun calculateCashFlow(input: CashFlowInput): CashFlowResult = CashFlowCalculation(input).calculate()

private class CashFlowCalculation(private val input: CashFlowInput) {
  private val today = input.today
  private val plan = input.plan
  private val accounts = input.accounts.associateBy { it.account.id }
  private val noRate = linkedSetOf<CurrencyId>()
  private val warnings = mutableListOf<CashFlowWarning>()

  fun calculate(): CashFlowResult {
    val horizon = input.horizon ?: plan.effectiveHorizon(today)
    val planRows = input.rows.filter { it.planId == plan.uuid }
    // an instance after the horizon can have its reservation before it
    val expanded = expandRows(planRows, horizon.plus(1, DateTimeUnit.MONTH))
    warnings += expanded.duplicates
    val planned = expanded.rows.filter { !it.row.isRule || it.date <= horizon || it.row.reserve }

    val (parts, depositLines) = initialRest()
    val initial = parts.sumOf { it.amountInPlan.value }
    val drafts = rowLines(planned, horizon, planRows.associateBy { it.uuid }) + depositLines
    val sorted = drafts.sortedWith(
      compareBy<CashFlowLine>({ it.date }, { if (isIncome(it)) 0 else 1 }, { it.description.lowercase() },
        { it.ref?.row?.uuid?.id ?: it.subaccount?.uuid?.id ?: "" }, { it.ownDate })
    )

    var balance = initial
    var minimum = CashFlowPoint(today, RawMoney(initial))
    var gapFrom: LocalDate? = if (initial < plan.threshold.value) today else null
    val lines = sorted.map { line ->
      if (line.reservedOn == null) balance += line.amountInPlan?.value ?: 0L
      if (balance < minimum.balance.value) minimum = CashFlowPoint(line.date, RawMoney(balance))
      val below = balance < plan.threshold.value
      if (below && gapFrom == null) gapFrom = line.date
      line.copy(balance = RawMoney(balance), belowThreshold = below)
    }
    val gap = gapFrom?.let { CashFlowGap(it, RawMoney(plan.threshold.value - minimum.balance.value)) }
    noRate.forEach { warnings += CashFlowWarning.NoRate(it) }
    return CashFlowResult(today, horizon, plan.currency, plan.threshold, RawMoney(initial), parts, lines, minimum, gap,
      warnings.toList())
  }

  private fun isIncome(line: CashFlowLine) = (line.amountInPlan ?: line.amount).value > 0

  private fun convert(amount: RawMoney, from: CurrencyId, to: CurrencyId): RawMoney? {
    if (from == to) return amount
    return input.converter.convert(amount, from, to).also { if (it == null) noRate += from }
  }

  /** The start rest by accounts and deposits, and the lines of the end of deposits. */
  private fun initialRest(): Pair<List<CashFlowInitialPart>, List<CashFlowLine>> {
    val parts = mutableListOf<CashFlowInitialPart>()
    val lines = mutableListOf<CashFlowLine>()
    for (id in plan.accounts) {
      val item = accounts[id]
      if (item == null || item.account.hidden) warnings += CashFlowWarning.PlanAccountDeleted(id, item?.account)
      if (item == null) continue
      val account = item.account
      val rest = convert(item.rest, account.currency, plan.currency) ?: continue
      parts += CashFlowInitialPart(account, null, item.rest, rest)
      if (account.kind != AccountKind.MONEY) continue
      for (money in depositMoney(item)) {
        val subaccount = money.subaccount ?: continue
        val deposit = subaccount.deposit ?: continue
        val inPlan = convert(money.amount, account.currency, plan.currency) ?: continue
        if (deposit.endDate < today) warnings += CashFlowWarning.DepositExpired(account, subaccount)
        parts += CashFlowInitialPart(account, subaccount, RawMoney(-money.amount.value), RawMoney(-inPlan.value))
        lines += CashFlowLine(
          date = money.availableFrom, ownDate = money.availableFrom,
          description = "Вклад ${subaccount.name} (${account.name})", account = account,
          amount = money.amount, currency = account.currency, amountInPlan = inPlan, balance = RawMoney.ZERO,
          belowThreshold = false, kind = CashFlowLineKind.DEPOSIT, ref = null, subaccount = subaccount,
        )
      }
    }
    return parts to lines
  }

  /** Money of the account which is on deposits (not with free withdrawal), by the rules of the coverage. */
  private fun depositMoney(item: CoverageAccount): List<CoverageMoney> {
    val own = input.subaccounts.filter { it.accountId == item.account.id }
    val visible = withAutoRest(own, item.rest).filter { !it.isHidden && it.rest.value > 0 }
    return accountMoney(item, visible, today, mutableListOf())
      .filter { money -> money.subaccount?.deposit?.let { !it.freeWithdrawal } == true }
  }

  /** Lines of rows and of their reservations. An instance of a rule after the horizon gives only its reservation. */
  private fun rowLines(
    planned: List<PlannedRow>,
    horizon: LocalDate,
    rows: Map<Uuid, CashFlowRowContent>,
  ): List<CashFlowLine> {
    fun effective(row: PlannedRow) = maxOf(row.date, today)
    val debtAmounts = cardDebts(planned, ::effective)
    return planned.flatMap { p ->
      val row = p.row
      val debtAccount = if (row.isCardDebt) row.account?.let { accounts[it]?.account } else null
      val currency = if (row.isCardDebt) debtAccount?.currency ?: plan.currency else row.currency ?: plan.currency
      val amount = if (row.isCardDebt) debtAmounts[p] ?: RawMoney.ZERO else row.amount!!
      val line = CashFlowLine(
        date = effective(p), ownDate = p.date, description = row.description,
        account = row.account?.let { accounts[it]?.account }, amount = amount, currency = currency,
        amountInPlan = convert(amount, currency, plan.currency), balance = RawMoney.ZERO, belowThreshold = false,
        kind = p.kind, ref = p.ref, overdue = p.date < today, uncertain = row.uncertain,
        remind = row.remind,
      )
      val afterHorizon = row.isRule && p.date > horizon
      val reservedOn = if (row.reserve && amount.value != 0L) reserveDate(p, rows, line.date) else null
      when {
        reservedOn == null -> if (afterHorizon) emptyList() else listOf(line)
        afterHorizon && reservedOn > horizon -> emptyList()
        else -> {
          val reservation = line.copy(
            date = reservedOn, description = "Бронь: ${row.description}", kind = CashFlowLineKind.RESERVE,
            overdue = false, remind = false,
          )
          if (afterHorizon) listOf(reservation) else listOf(reservation, line.copy(reservedOn = reservedOn))
        }
      }
    }
  }

  /**
   * The day after the previous instance of the rule (for an instance or an exception), today for a single row or
   * if there is no previous instance; not before today and not after the date when the row is counted.
   */
  private fun reserveDate(p: PlannedRow, rows: Map<Uuid, CashFlowRowContent>, counted: LocalDate): LocalDate {
    val row = p.row
    val rule = if (row.isException) rows[row.ruleId!!] else row
    val occurrence = row.occurrence ?: p.date
    val schedule = rule?.schedule as? MonthlyCashFlowSchedule
    val previous = schedule?.let {
      val month = YearMonth.of(occurrence.year, occurrence.monthNumber).minusMonths(1)
      monthlyDate(month.year, month.monthValue, it.day).takeIf { date -> date >= it.from }
    }
    val start = previous?.plus(1, DateTimeUnit.DAY) ?: today
    return minOf(maxOf(start, today), counted)
  }

  /**
   * Amounts of rows "card debt" by the planned row, in the currency of the card (minus or zero). One card has one
   * logical row (a single row or a rule with its exceptions): the first instance takes the debt, the next ones take
   * the expected spending.
   */
  private fun cardDebts(planned: List<PlannedRow>, effective: (PlannedRow) -> LocalDate): Map<PlannedRow, RawMoney> {
    val result = mutableMapOf<PlannedRow, RawMoney>()
    val debtRows = planned.filter { it.row.isCardDebt && it.row.account != null }
    for ((cardId, rows) in debtRows.groupBy { it.row.account!! }) {
      val ordered = rows.sortedWith(compareBy({ effective(it) }, { it.row.uuid.id }))
      val logical = ordered.groupBy { it.row.ruleId ?: it.row.uuid }
      if (logical.size > 1) {
        warnings += CashFlowWarning.SeveralCardDebtRows(cardId, logical.values.map { it.first().row })
      }
      val chain = logical.values.first()
      ordered.filter { it !in chain }.forEach { result[it] = RawMoney.ZERO }
      val first = chain.first()
      chain.drop(1).forEach { result[it] = RawMoney(-(it.row.expectedSpend?.value ?: 0L)) }
      if (cardId in plan.accounts) {
        warnings += CashFlowWarning.CardDebtOfPlanAccount(cardId, first.row)
        chain.forEach { result[it] = RawMoney.ZERO }
        continue
      }
      val card = accounts[cardId]
      if (card == null) {
        chain.forEach { result[it] = RawMoney.ZERO }
        continue
      }
      val debt = maxOf(0L, -card.rest.value)
      val date = effective(first)
      val scheduled = planned.filter { !it.row.isCardDebt && it.row.account == cardId && effective(it) <= date }
        .sumOf { p ->
          val amount = p.row.amount!!
          if (amount.value >= 0) return@sumOf 0L
          val converted = convert(RawMoney(-amount.value), p.row.currency ?: plan.currency, card.account.currency)
          converted?.value ?: 0L
        }
      result[first] = RawMoney(-maxOf(0L, debt - scheduled))
    }
    return result
  }
}

/** A row or an instance which can be made done by a transaction. */
data class CashFlowCandidate(
  val plan: CashFlowPlanContent,
  val ref: CashFlowRef,
  /** the date of the row or of the instance */
  val date: LocalDate,
  val account: AccountContent,
)

/**
 * Rows of not deleted plans which a transaction could make done, by the account, the date and the amount. A card
 * debt has no amount to check. Rows without an account are never found. The result is sorted by date.
 */
fun findCashFlowCandidates(
  today: LocalDate,
  transactionDate: LocalDate,
  items: List<TransactionContentItem>,
  plans: List<CashFlowPlanContent>,
  rows: List<CashFlowRowContent>,
  accounts: Collection<AccountContent>,
  converter: MoneyConverter,
): List<CashFlowCandidate> {
  val turnovers = items.groupBy { it.account.uuid }.mapValues { (_, list) -> list.sumOf { it.money.value } }
  if (turnovers.isEmpty()) return emptyList()
  val accountsById = accounts.associateBy { it.uuid }
  val limit = transactionDate.plus(CASH_FLOW_MATCH_DAYS, DateTimeUnit.DAY)
  val result = mutableListOf<CashFlowCandidate>()
  for (plan in plans.filter { !it.isHidden }) {
    val horizon = maxOf(plan.effectiveHorizon(today), limit)
    val planned = expandRows(rows.filter { it.planId == plan.uuid }, horizon).rows
    for (p in planned) {
      val row = p.row
      val accountId = row.account ?: continue
      val account = accountsById[accountId.uuid] ?: continue
      val turnover = turnovers[accountId.uuid] ?: continue
      val overdue = p.date < today
      val inRange = abs(p.date.daysUntil(transactionDate)) <= CASH_FLOW_MATCH_DAYS || (overdue && p.date <= limit)
      if (!inRange) continue
      val amount = row.amount
      if (amount != null) {
        val expected = converter.convert(amount, row.currency ?: plan.currency, account.currency) ?: continue
        val expectedAbs = abs(expected.value)
        if (abs(abs(turnover) - expectedAbs) * 100 > expectedAbs * CASH_FLOW_MATCH_PERCENT) continue
      }
      result += CashFlowCandidate(plan, p.ref, p.date, account)
    }
  }
  return result.sortedWith(compareBy({ it.date }, { it.plan.name.lowercase() }, { it.ref.row.description.lowercase() }))
}
