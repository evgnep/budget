package su.nepom.budget.utils

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.ByDateCoverageRule
import su.nepom.budget.event.CoveragePoolContent
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.ImmediateCoverageRule
import su.nepom.budget.event.NotNeededCoverageRule
import su.nepom.budget.event.ScheduleCoverageRule
import su.nepom.budget.event.SpreadCoverageRule
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.minus
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

// Rules are in docs/coverage.md

/** Converts money between currencies; null if there is no rate. */
fun interface MoneyConverter {
  fun convert(amount: RawMoney, from: CurrencyId, to: CurrencyId): RawMoney?
}

/**
 * Converter by the rates of one day (like [convert], but without Double for the money), the result is rounded
 * HALF_UP to minor units of the target currency.
 */
fun ratesConverter(currencies: Collection<CurrencyContent>, rates: CurrenciesExchangeRatesContent?): MoneyConverter {
  val byId = currencies.associateBy { it.id }
  return MoneyConverter { amount, from, to ->
    if (from == to) return@MoneyConverter amount
    val fromCurrency = byId[from] ?: return@MoneyConverter null
    val toCurrency = byId[to] ?: return@MoneyConverter null
    if (rates == null) return@MoneyConverter null
    val rateFrom = rates.rates[fromCurrency.officialCode.lowercase()]?.takeIf { it != 0.0 } ?: return@MoneyConverter null
    val rateTo = rates.rates[toCurrency.officialCode.lowercase()] ?: return@MoneyConverter null
    amount.toBigDecimal(fromCurrency.digitsAfterPoint)
      .multiply(BigDecimal.valueOf(rateTo))
      .divide(BigDecimal.valueOf(rateFrom), toCurrency.digitsAfterPoint + 10, RoundingMode.HALF_UP)
      .toRawMoney(toCurrency.digitsAfterPoint)
  }
}

/** An account with its rest on today. */
class CoverageAccount(val account: AccountContent, val rest: RawMoney)

class CoverageInput(
  val today: LocalDate,
  val accounts: List<CoverageAccount>,
  val subaccounts: List<SubaccountContent>,
  val pools: List<CoveragePoolContent>,
  val tagGroups: List<TagGroupContent>,
  val targetCurrency: CurrencyId,
  val converter: MoneyConverter,
)

enum class CoverageNeedKind {
  /** a budget account */
  BUDGET,

  /** a money account with a negative rest: the debt is paid with any money */
  DEBT,
}

/**
 * Money of [account] in its currency, needed by [date]. [pool] is null for an account without a pool.
 * A need with a smaller [priority] is covered first.
 */
data class CoverageNeed(
  val kind: CoverageNeedKind,
  val account: AccountContent,
  val pool: CoveragePoolContent?,
  val date: LocalDate,
  val amount: RawMoney,
  val allowedTags: Set<String>,
  val priority: Int = account.coveragePriority,
) {
  val currency: CurrencyId get() = account.currency
}

/** Debts are covered before all budget accounts, their priority is never below 0. */
const val DEBT_COVERAGE_PRIORITY = -1

/** Money of [account] (or of its [subaccount]) in its currency, available from [availableFrom]. */
data class CoverageMoney(
  val account: AccountContent,
  val subaccount: SubaccountContent?,
  val availableFrom: LocalDate,
  val earlyWithdrawal: Boolean,
  val amount: RawMoney,
) {
  val currency: CurrencyId get() = account.currency
}

/** [exchange] - currencies can be exchanged, [early] - deposits with early withdrawal are available today. */
enum class CoverageVariant(val exchange: Boolean, val early: Boolean) {
  STRICT(false, false),
  STRICT_EARLY(false, true),
  EXCHANGE(true, false),
  EXCHANGE_EARLY(true, true),
}

/**
 * Result of one variant. Without exchange the maps are by currency, with exchange there is one entry
 * in the target currency. [gapInTarget] and [freeInTarget] are null if some currency has no rate.
 */
class CoverageVariantResult(
  val variant: CoverageVariant,
  val gap: Map<CurrencyId, RawMoney>,
  val free: Map<CurrencyId, RawMoney>,
  val gapInTarget: RawMoney?,
  val freeInTarget: RawMoney?,
)

/** A need of a gap group which got less money than it needs, by [shortage]. */
data class CoverageGapNeed(val need: CoverageNeed, val shortage: RawMoney) {
  val account: AccountContent get() = need.account
  val date: LocalDate get() = need.date
  val kind: CoverageNeedKind get() = need.kind
}

/**
 * Needs that can't be covered together: the [money] fitting them is all used by them, and [shortage] is left.
 * [needs] got less money than they need, [covered] are the other needs of the group, they took the money.
 * [needAmount] is the sum of all needs of the group. Amounts are in [currency] (the target currency for
 * a variant with exchange).
 */
class CoverageGapGroup(
  val currency: CurrencyId,
  val needs: List<CoverageGapNeed>,
  val covered: List<CoverageNeed>,
  val money: List<CoverageMoney>,
  val needAmount: RawMoney,
  val moneyAmount: RawMoney,
  val shortage: RawMoney,
)

/** One date of the overview: needed and available by this date (cumulative), in the target currency, tags not used. */
data class CoverageOverviewRow(val date: LocalDate, val needed: RawMoney, val available: RawMoney) {
  val difference: RawMoney get() = available - needed
}

sealed interface CoverageWarning {
  data class AccountInSeveralPools(val account: AccountContent, val pools: List<CoveragePoolContent>) : CoverageWarning

  /** subaccounts have [excess] more than the rest of the account, the latest of them were cut */
  data class SubaccountsExceedRest(val account: AccountContent, val excess: RawMoney) : CoverageWarning

  data class NoRate(val currency: CurrencyId) : CoverageWarning

  /** the end date of a deposit has passed, its terms may be new after an auto-renewal */
  data class DepositExpired(val account: AccountContent, val subaccount: SubaccountContent) : CoverageWarning

  /** a budget account with a negative rest */
  data class Overspend(val account: AccountContent, val amount: RawMoney) : CoverageWarning

  /** rows of a schedule are more than the rest of the pool by [amount] in [currency] */
  data class NotAccumulated(val pool: CoveragePoolContent, val currency: CurrencyId, val amount: RawMoney) :
    CoverageWarning
}

class CoverageResult(
  val needs: List<CoverageNeed>,
  val money: List<CoverageMoney>,
  val variants: Map<CoverageVariant, CoverageVariantResult?>,
  /** groups of the main variant [CoverageVariant.STRICT] */
  val gapGroups: List<CoverageGapGroup>,
  val overview: List<CoverageOverviewRow>,
  val warnings: List<CoverageWarning>,
)

fun calculateCoverage(allInput: CoverageInput): CoverageResult {
  val input = with(allInput) {
    CoverageInput(today, accounts.filter { !it.account.excludeFromCoverage }, subaccounts, pools, tagGroups,
      targetCurrency, converter)
  }
  val warnings = mutableListOf<CoverageWarning>()
  val scheduleNoRate = linkedSetOf<CurrencyId>()
  val needs = coverageNeeds(input, warnings, scheduleNoRate)
  val money = coverageMoney(input, warnings)
  warnings += expiredDeposits(allInput)
  val noRate = (needs.map { it.currency } + money.map { it.currency }).distinct()
    .filter { input.converter.convert(RawMoney(1), it, input.targetCurrency) == null }
  (noRate + scheduleNoRate).distinct().forEach { warnings += CoverageWarning.NoRate(it) }
  val matcher = TagMatcher(input.tagGroups)

  var gapGroups = emptyList<CoverageGapGroup>()
  val variants = mutableMapOf<CoverageVariant, CoverageVariantResult?>()
  // variants without exchange go first, they are used to limit the gap of variants with exchange
  for (variant in CoverageVariant.entries.sortedBy { it.exchange }) {
    if (variant.exchange && noRate.isNotEmpty()) {
      variants[variant] = null
      continue
    }
    val calculation = FlowCalculation(input, variant, needs, money, matcher)
    if (variant == CoverageVariant.STRICT) gapGroups = calculation.gapGroups()
    val result = calculation.result()
    variants[variant] = if (variant.exchange) result.limitedBy(variants[variant.withoutExchange()]) else result
  }
  return CoverageResult(needs, money, variants, gapGroups, overview(input, needs, money), warnings)
}

private fun CoverageVariant.withoutExchange() = if (early) CoverageVariant.STRICT_EARLY else CoverageVariant.STRICT

/**
 * Exchange can only make the gap smaller. Amounts are converted one by one, so rounding can give a gap of
 * a few minor units where there is none without exchange; such a gap is cut.
 */
private fun CoverageVariantResult.limitedBy(withoutExchange: CoverageVariantResult?): CoverageVariantResult {
  val limit = withoutExchange?.gapInTarget ?: return this
  val gapValue = gapInTarget ?: return this
  if (gapValue.value <= limit.value) return this
  val gap = if (limit.value == 0L) emptyMap() else gap.mapValues { limit }
  return CoverageVariantResult(variant, gap, free, limit, freeInTarget)
}

// --- needs ---

private fun coverageNeeds(
  input: CoverageInput,
  warnings: MutableList<CoverageWarning>,
  noRateCurrencies: MutableSet<CurrencyId>,
): List<CoverageNeed> {
  val today = input.today
  val accountsById = input.accounts.associateBy { it.account.id }
  val pools = input.pools.filter { !it.isHidden }.sortedWith(compareBy({ it.orderNo }, { it.uuid.id }))

  val poolOf = mutableMapOf<AccountId, CoveragePoolContent>()
  for (account in input.accounts.map { it.account }.filter { it.kind == AccountKind.BUDGET }) {
    val accountPools = pools.filter { account.id in it.accounts }
    if (accountPools.size > 1) warnings += CoverageWarning.AccountInSeveralPools(account, accountPools)
    accountPools.firstOrNull()?.let { poolOf[account.id] = it }
  }

  val needs = mutableListOf<CoverageNeed>()
  val positive = mutableListOf<CoverageAccount>()
  for (item in input.accounts) {
    val account = item.account
    when {
      account.kind == AccountKind.MONEY -> if (item.rest.value < 0) {
        needs += CoverageNeed(CoverageNeedKind.DEBT, account, null, today, RawMoney(-item.rest.value), emptySet(),
          DEBT_COVERAGE_PRIORITY)
      }
      item.rest.value < 0 -> warnings += CoverageWarning.Overspend(account, RawMoney(-item.rest.value))
      item.rest.value > 0 -> positive += item
    }
  }

  // budget accounts without a pool
  for (item in positive.filter { it.account.id !in poolOf }) {
    needs += CoverageNeed(CoverageNeedKind.BUDGET, item.account, null, today, item.rest, emptySet())
  }
  for (pool in pools) {
    val members = pool.accounts.mapNotNull { accountsById[it] }
      .filter { it.account.kind == AccountKind.BUDGET && poolOf[it.account.id] == pool && it.rest.value > 0 }
    needs += poolNeeds(pool, members, input, warnings, noRateCurrencies)
  }
  return needs
}

private fun poolNeeds(
  pool: CoveragePoolContent,
  members: List<CoverageAccount>,
  input: CoverageInput,
  warnings: MutableList<CoverageWarning>,
  noRateCurrencies: MutableSet<CurrencyId>,
): List<CoverageNeed> {
  val today = input.today
  fun need(account: AccountContent, date: LocalDate, amount: RawMoney) =
    CoverageNeed(CoverageNeedKind.BUDGET, account, pool, maxOf(date, today), amount, pool.allowedTags)

  return when (val rule = pool.rule) {
    ImmediateCoverageRule -> members.map { need(it.account, today, it.rest) }
    is ByDateCoverageRule -> members.map { need(it.account, rule.date, it.rest) }
    NotNeededCoverageRule -> emptyList()
    is SpreadCoverageRule -> members.flatMap { member ->
      val start = LocalDate(today.year, today.monthNumber, rule.day).plus(rule.afterMonths, DateTimeUnit.MONTH)
      val part = member.rest.value / rule.months
      (0 until rule.months).map { i ->
        val amount = if (i == rule.months - 1) member.rest.value - part * (rule.months - 1) else part
        need(member.account, start.plus(i, DateTimeUnit.MONTH), RawMoney(amount))
      }.filter { it.amount.value > 0 }
    }
    is ScheduleCoverageRule -> scheduleNeeds(pool, rule, members, input, warnings, noRateCurrencies, ::need)
  }
}

private fun scheduleNeeds(
  pool: CoveragePoolContent,
  rule: ScheduleCoverageRule,
  members: List<CoverageAccount>,
  input: CoverageInput,
  warnings: MutableList<CoverageWarning>,
  noRateCurrencies: MutableSet<CurrencyId>,
  need: (AccountContent, LocalDate, RawMoney) -> CoverageNeed,
): List<CoverageNeed> {
  val left = members.associate { it.account.id to it.rest.value }.toMutableMap()
  val needs = mutableListOf<CoverageNeed>()
  val notAccumulated = mutableMapOf<CurrencyId, Long>()
  val rows = rule.rows.sortedBy { it.date }
  for (row in rows) {
    var rest = row.amount.value
    var noRate = false
    // accounts in the currency of the row first, then the others
    val ordered = members.filter { it.account.currency == row.currency } +
        members.filter { it.account.currency != row.currency }
    for (member in ordered) {
      if (rest <= 0) break
      val account = member.account
      val available = left.getValue(account.id)
      if (available <= 0) continue
      val wanted = input.converter.convert(RawMoney(rest), row.currency, account.currency)?.value
      if (wanted == null) {
        noRate = true
        continue
      }
      // less than one minor unit of the account currency is left
      if (wanted <= 0) {
        rest = 0
        break
      }
      val taken = minOf(available, wanted)
      needs += need(account, row.date, RawMoney(taken))
      left[account.id] = available - taken
      rest = if (taken == wanted) 0 else {
        val back = input.converter.convert(RawMoney(taken), account.currency, row.currency)?.value
        if (back == null) {
          noRate = true
          0
        } else maxOf(rest - back, 0)
      }
    }
    // without a rate the money of the pool may be enough, so it is not "not accumulated"
    if (rest > 0 && noRate) noRateCurrencies += row.currency
    else if (rest > 0) notAccumulated.merge(row.currency, rest, Long::plus)
  }
  notAccumulated.forEach { (currency, amount) -> warnings += CoverageWarning.NotAccumulated(pool, currency, RawMoney(amount)) }
  val lastDate = rows.last().date
  for (member in members) {
    val rest = left.getValue(member.account.id)
    if (rest > 0) needs += need(member.account, lastDate, RawMoney(rest))
  }
  return needs
}

// --- money ---

private fun coverageMoney(input: CoverageInput, warnings: MutableList<CoverageWarning>): List<CoverageMoney> {
  val today = input.today
  val rests = input.accounts.associate { it.account.id to it.rest }
  val subaccountsOf = input.subaccounts.groupBy { it.accountId }
    .mapValues { (accountId, list) ->
      withAutoRest(list, rests[accountId] ?: RawMoney.ZERO).filter { !it.isHidden && it.rest.value > 0 }
    }
  val result = mutableListOf<CoverageMoney>()
  for (item in input.accounts) {
    if (item.account.kind != AccountKind.MONEY) continue
    result += accountMoney(item, subaccountsOf[item.account.id].orEmpty(), today, warnings)
  }
  return result
}

/**
 * Money of one money account split by its [subaccounts] (visible, with a rest above zero, the rest of an automatic
 * one is already computed). The latest subaccounts are cut first if they are more than the rest of the account.
 */
internal fun accountMoney(
  item: CoverageAccount,
  subaccounts: List<SubaccountContent>,
  today: LocalDate,
  warnings: MutableList<CoverageWarning>,
): List<CoverageMoney> {
  val account = item.account
  val available = maxOf(item.rest.value, 0)
  val sorted = subaccounts.sortedWith(compareBy({ it.availableFrom(today) }, { it.name }, { it.uuid.id }))
  val subaccountsSum = sorted.sumOf { it.rest.value }
  if (subaccountsSum > available) {
    warnings += CoverageWarning.SubaccountsExceedRest(account, RawMoney(subaccountsSum - available))
  }
  val result = mutableListOf<CoverageMoney>()
  var left = available
  for (subaccount in sorted) {
    val amount = minOf(subaccount.rest.value, left)
    left -= amount
    if (amount > 0) {
      result += CoverageMoney(account, subaccount, subaccount.availableFrom(today),
        subaccount.deposit?.earlyWithdrawal == true, RawMoney(amount))
    }
  }
  if (left > 0) result += CoverageMoney(account, null, today, false, RawMoney(left))
  return result
}

/** The first day when the money of the subaccount can be taken without losses, not before [today]. */
private fun SubaccountContent.availableFrom(today: LocalDate): LocalDate {
  val deposit = deposit ?: return today
  return if (deposit.freeWithdrawal) today else maxOf(deposit.endDate, today)
}

private fun expiredDeposits(input: CoverageInput): List<CoverageWarning> {
  val accounts = input.accounts.associateBy { it.account.id }
  return input.subaccounts
    .filter { subaccount -> !subaccount.isHidden && subaccount.deposit?.let { it.endDate < input.today } == true }
    .mapNotNull { subaccount ->
      accounts[subaccount.accountId]?.let { CoverageWarning.DepositExpired(it.account, subaccount) }
    }
}

// --- tags ---

/**
 * Tags of one group are joined by "or", different groups and tags without a group by "and". A tag of several
 * groups goes only to the groups where other tags (of this group only) are chosen too; if there are no such
 * groups, it goes to all its groups.
 */
internal class TagMatcher(tagGroups: List<TagGroupContent>) {
  private val groups = tagGroups.filter { !it.isHidden && AccountKind.MONEY in it.accountKinds }
  private val shared = groups.flatMap { it.tags.distinct() }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
  private val cache = mutableMapOf<Set<String>, List<Set<String>>>()

  fun matches(allowedTags: Set<String>, accountTags: Set<String>): Boolean =
    conditions(allowedTags).all { condition -> condition.any { it in accountTags } }

  /** Every set is one condition: the account must have one of its tags. */
  private fun conditions(allowedTags: Set<String>): List<Set<String>> = cache.getOrPut(allowedTags) {
    val chosen = groups.map { group -> group.tags.filter { it in allowedTags }.toSet() }.filter { it.isNotEmpty() }
    val (withOwn, onlyShared) = chosen.partition { tags -> tags.any { it !in shared } }
    val placed = withOwn.flatten().toSet()
    val sharedConditions = onlyShared.map { tags -> tags.filter { it !in placed }.toSet() }.filter { it.isNotEmpty() }
    val inGroups = chosen.flatten().toSet()
    withOwn + sharedConditions + allowedTags.filter { it !in inGroups }.map { setOf(it) }
  }
}

// --- flow ---

private val LEVEL_ORDER: Comparator<Pair<Int, LocalDate>> = compareBy({ it.first }, { it.second })

private class FlowCalculation(
  private val input: CoverageInput,
  private val variant: CoverageVariant,
  needs: List<CoverageNeed>,
  money: List<CoverageMoney>,
  matcher: TagMatcher,
) {
  private data class NeedKey(val date: LocalDate, val currency: CurrencyId, val tags: Set<String>, val priority: Int)

  private class NeedNode(val date: LocalDate, val currency: CurrencyId, val tags: Set<String>, val priority: Int) {
    val level get() = priority to date
    val needs = mutableListOf<CoverageNeed>()
    var amount = 0L
  }

  private class MoneyNode(val account: AccountContent, val date: LocalDate, val currency: CurrencyId) {
    val money = mutableListOf<CoverageMoney>()
    var amount = 0L
  }

  private val needNodes: List<NeedNode>
  private val moneyNodes: List<MoneyNode>
  private val flow: MaxFlow
  private val source = 0
  private val sink = 1
  private val needEdges: List<Int>
  private val moneyEdges: List<Int>
  private val neighbours: List<List<Int>>

  init {
    val needMap = linkedMapOf<NeedKey, NeedNode>()
    for (need in needs) {
      val currency = currencyOf(need.currency)
      val node = needMap.getOrPut(NeedKey(need.date, currency, need.allowedTags, need.priority)) {
        NeedNode(need.date, currency, need.allowedTags, need.priority)
      }
      node.needs += need
      node.amount += amountOf(need.amount, need.currency)
    }
    val moneyMap = linkedMapOf<Pair<AccountId, LocalDate>, MoneyNode>()
    for (item in money) {
      val date = if (variant.early && item.earlyWithdrawal) input.today else item.availableFrom
      val node = moneyMap.getOrPut(item.account.id to date) { MoneyNode(item.account, date, currencyOf(item.currency)) }
      node.money += item
      node.amount += amountOf(item.amount, item.currency)
    }
    needNodes = needMap.values.toList()
    moneyNodes = moneyMap.values.toList()

    flow = MaxFlow(2 + needNodes.size + moneyNodes.size)
    moneyEdges = moneyNodes.mapIndexed { j, node -> flow.addEdge(moneyIndex(j), sink, node.amount) }
    neighbours = needNodes.mapIndexed { i, need ->
      moneyNodes.indices.filter { j ->
        val m = moneyNodes[j]
        m.currency == need.currency && m.date <= need.date && matcher.matches(need.tags, m.account.tags)
      }.onEach { j -> flow.addEdge(needIndex(i), moneyIndex(j), UNLIMITED_CAPACITY) }
    }
    // level by level (priority, then date): adding the needs of the next level does not take money from the needs
    // of the previous ones
    val edges = IntArray(needNodes.size)
    needNodes.indices.groupBy { needNodes[it].level }.toSortedMap(LEVEL_ORDER).values.forEach { level ->
      level.forEach { i -> edges[i] = flow.addEdge(source, needIndex(i), needNodes[i].amount) }
      flow.run(source, sink)
    }
    needEdges = edges.toList()
  }

  private fun needIndex(i: Int) = 2 + i
  private fun moneyIndex(j: Int) = 2 + needNodes.size + j

  private fun currencyOf(currency: CurrencyId) = if (variant.exchange) input.targetCurrency else currency

  // with exchange every currency has a rate, it is checked before
  private fun amountOf(amount: RawMoney, currency: CurrencyId): Long =
    if (variant.exchange) input.converter.convert(amount, currency, input.targetCurrency)!!.value else amount.value

  fun result(): CoverageVariantResult {
    val gap = mutableMapOf<CurrencyId, Long>()
    needNodes.forEachIndexed { i, node -> gap.merge(node.currency, node.amount - flow.flowOf(needEdges[i]), Long::plus) }
    val free = mutableMapOf<CurrencyId, Long>()
    moneyNodes.forEachIndexed { j, node -> free.merge(node.currency, node.amount - flow.flowOf(moneyEdges[j]), Long::plus) }
    val gapMoney = gap.filterValues { it != 0L }.mapValues { RawMoney(it.value) }
    val freeMoney = free.filterValues { it != 0L }.mapValues { RawMoney(it.value) }
    return CoverageVariantResult(variant, gapMoney, freeMoney, inTarget(gapMoney), inTarget(freeMoney))
  }

  private fun inTarget(amounts: Map<CurrencyId, RawMoney>): RawMoney? {
    var total = 0L
    for ((currency, amount) in amounts) {
      total += input.converter.convert(amount, currency, input.targetCurrency)?.value ?: return null
    }
    return RawMoney(total)
  }

  /**
   * Needs reachable from the source after the flow are those that can't be covered, together with the needs
   * which share money with them (also covered needs of a higher priority). All money fitting them is used by
   * them only, so in every connected part the shortage is the sum of the needs minus the sum of the money,
   * and it is above zero.
   */
  fun gapGroups(): List<CoverageGapGroup> {
    val reachable = flow.reachable(source)
    val needsInCut = needNodes.indices.filter { reachable[needIndex(it)] }
    val seen = BooleanArray(needNodes.size)
    val groups = mutableListOf<CoverageGapGroup>()
    for (start in needsInCut) {
      if (seen[start]) continue
      val needIds = mutableListOf<Int>()
      val moneyIds = sortedSetOf<Int>()
      val queue = ArrayDeque(listOf(start))
      seen[start] = true
      while (queue.isNotEmpty()) {
        val i = queue.removeFirst()
        needIds += i
        for (j in neighbours[i]) {
          if (!moneyIds.add(j)) continue
          for (other in needsInCut) {
            if (!seen[other] && j in neighbours[other]) {
              seen[other] = true
              queue.add(other)
            }
          }
        }
      }
      // levels go one by one, so the flow of a node shows what it really got
      fun shortageOf(i: Int) = needNodes[i].amount - flow.flowOf(needEdges[i])
      val ordered = needIds.sortedWith(compareBy(LEVEL_ORDER) { needNodes[it].level })
      val (short, covered) = ordered.partition { shortageOf(it) > 0 }
      if (short.isEmpty()) continue
      val needAmount = needIds.sumOf { needNodes[it].amount }
      val moneyAmount = moneyIds.sumOf { moneyNodes[it].amount }
      groups += CoverageGapGroup(
        currency = needNodes[start].currency,
        needs = short.flatMap { splitShortage(needNodes[it], shortageOf(it)) },
        covered = covered.flatMap { needNodes[it].needs },
        money = moneyIds.flatMap { moneyNodes[it].money },
        needAmount = RawMoney(needAmount),
        moneyAmount = RawMoney(moneyAmount),
        shortage = RawMoney(needAmount - moneyAmount),
      )
    }
    return groups
  }

  /** The shortage of a node is split between its needs by their amounts, the remainder goes to the last one. */
  private fun splitShortage(node: NeedNode, shortage: Long): List<CoverageGapNeed> {
    var left = shortage
    return node.needs.mapIndexed { index, need ->
      val amount = amountOf(need.amount, need.currency)
      val part = if (index == node.needs.lastIndex) left else
        BigInteger.valueOf(shortage).multiply(BigInteger.valueOf(amount)).divide(BigInteger.valueOf(node.amount)).toLong()
      left -= part
      CoverageGapNeed(need, RawMoney(part))
    }.filter { it.shortage.value > 0 }
  }
}

// --- overview and timelines ---

private fun overview(input: CoverageInput, needs: List<CoverageNeed>, money: List<CoverageMoney>): List<CoverageOverviewRow> =
  coverageTimeline(needs, money, input.today, early = false) { amount, currency ->
    input.converter.convert(amount, currency, input.targetCurrency)?.value ?: 0L
  }

/**
 * Needed and available money by dates (cumulative), tags are not used. [amountOf] gives the amount in the
 * currency of the line. With [early] the money of deposits with early withdrawal is available [today].
 */
fun coverageTimeline(
  needs: List<CoverageNeed>,
  money: List<CoverageMoney>,
  today: LocalDate,
  early: Boolean,
  amountOf: (RawMoney, CurrencyId) -> Long,
): List<CoverageOverviewRow> {
  val needed = needs.groupBy { it.date }.mapValues { (_, list) -> list.sumOf { amountOf(it.amount, it.currency) } }
  val available = money.groupBy { if (early && it.earlyWithdrawal) today else it.availableFrom }
    .mapValues { (_, list) -> list.sumOf { amountOf(it.amount, it.currency) } }
  var neededSum = 0L
  var availableSum = 0L
  return (needed.keys + available.keys).sorted().map { date ->
    neededSum += needed[date] ?: 0L
    availableSum += available[date] ?: 0L
    CoverageOverviewRow(date, RawMoney(neededSum), RawMoney(availableSum))
  }
}

/** [coverageTimeline] for every currency of the needs and money, in this currency. */
fun coverageTimelinesByCurrency(result: CoverageResult, today: LocalDate, early: Boolean): Map<CurrencyId, List<CoverageOverviewRow>> {
  val currencies = (result.needs.map { it.currency } + result.money.map { it.currency }).distinct()
  return currencies.associateWith { currency ->
    coverageTimeline(result.needs.filter { it.currency == currency }, result.money.filter { it.currency == currency },
      today, early) { amount, _ -> amount.value }
  }
}
