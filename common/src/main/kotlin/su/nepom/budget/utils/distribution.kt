package su.nepom.budget.utils

import su.nepom.budget.event.DebtRule
import su.nepom.budget.event.DistributionContent
import su.nepom.budget.event.FixedRule
import su.nepom.budget.event.PercentRule
import su.nepom.budget.event.Pool
import su.nepom.budget.event.Row
import su.nepom.budget.event.Section
import su.nepom.budget.event.SectionKind
import su.nepom.budget.event.ShareRule
import su.nepom.budget.event.ShortageOfRule
import su.nepom.budget.event.TotalRule
import su.nepom.budget.event.Transfer
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import java.math.BigDecimal
import java.math.RoundingMode

// Rules of the distribution of the budget are in docs/distribution.md

/** Rests of the accounts of one article (all currencies) at the date of the document. */
data class ArticleRest(
  val name: String,
  val coverOverspend: Boolean,
  val rests: Map<Uuid, RawMoney>,
)

data class DistributionInput(
  val document: DistributionContent,
  // minor digits of every currency of the document, keyed by currency uuid
  val digits: Map<Uuid, Int>,
  val articles: List<ArticleRest>,
)

data class DistributionResult(
  // sections of the document with calculated rows (and debt rows)
  val sections: List<Section>,
  val transfers: List<Transfer>,
  // pool name -> what is left in the pool (before currency transfers), may be negative
  val unallocated: Map<String, Map<Uuid, RawMoney>>,
  val unallocatedBase: Map<String, RawMoney>,
  val warnings: List<String>,
)

const val DEBTS_SECTION_TITLE = "Долги"

/** Currencies which have any amount in the document. [sourceRests] are rests of the source article. */
fun usedCurrencies(
  pools: List<Pool>,
  sections: List<Section>,
  transfers: List<Transfer>,
  sourceRests: Map<Uuid, RawMoney>,
): Set<Uuid> {
  val rows = sections.flatMap { it.rows }
  val amounts = buildList {
    pools.mapTo(this) { it.amounts }
    rows.mapTo(this) { it.result }
    rows.mapTo(this) { row ->
      when (val rule = row.rule) {
        is FixedRule -> rule.amounts
        is TotalRule -> rule.fixed
        is PercentRule -> rule.fixed
        is ShareRule -> rule.fixed
        else -> emptyMap()
      }
    }
    add(sourceRests)
  }
  val used = amounts.flatMap { map -> map.filterValues { it.value != 0L }.keys }
  return (used + transfers.flatMap { listOf(it.from, it.to) }).toSet()
}

fun calculateDistribution(input: DistributionInput): DistributionResult = Calculator(input).calculate()

private class Calculator(private val input: DistributionInput) {
  private val doc = input.document
  private val base = doc.baseCurrency.uuid
  private val order = listOf(base) + input.digits.keys.filter { it != base }
  private val rates: Map<Uuid, BigDecimal> = doc.rates.associate { r ->
    require(r.value > 0) { "Rate must be positive" }
    r.currency to BigDecimal.valueOf(r.value)
  }
  private val warnings = mutableListOf<String>()

  private val rows: MutableList<MutableList<Row>> = doc.sections.map { it.rows.toMutableList() }.toMutableList()
  private val sections = doc.sections.toMutableList()
  private val allocated = doc.pools.associate { it.name to mutableMapOf<Uuid, Long>() }

  private fun digits(currency: Uuid) = input.digits[currency] ?: error("Unknown currency $currency")

  private fun rate(currency: Uuid) = rates[currency] ?: error("No rate for currency $currency")

  private fun toBase(currency: Uuid, amount: Long): Long =
    if (currency == base || amount == 0L) amount
    else BigDecimal.valueOf(amount, digits(currency)).multiply(rate(currency))
      .movePointRight(digits(base)).setScale(0, RoundingMode.HALF_UP).longValueExact()

  private fun fromBase(currency: Uuid, baseAmount: Long): Long =
    if (currency == base || baseAmount == 0L) baseAmount
    else BigDecimal.valueOf(baseAmount, digits(base)).divide(rate(currency), 20, RoundingMode.HALF_UP)
      .movePointRight(digits(currency)).setScale(0, RoundingMode.HALF_UP).longValueExact()

  private fun baseOf(amounts: Map<Uuid, Long>) = amounts.entries.sumOf { toBase(it.key, it.value) }

  private fun Map<Uuid, RawMoney>.raw() = mapValues { it.value.value }
  private fun Map<Uuid, Long>.money(): Map<Uuid, RawMoney> =
    filterValues { it != 0L }.mapValues { RawMoney(it.value) }

  private fun poolBase(pool: Pool) = baseOf(pool.amounts.raw())

  private fun unallocated(pool: Pool): Map<Uuid, Long> =
    (order.toSet() + pool.amounts.keys + allocated.getValue(pool.name).keys).associateWith {
      (pool.amounts[it]?.value ?: 0L) - (allocated.getValue(pool.name)[it] ?: 0L)
    }

  fun calculate(): DistributionResult {
    val articleTransfers = addDebts()

    val pools = doc.pools.sortedBy { it.manual } // stable: the normal pool goes first
    pools.forEach { calculatePool(it) }

    val unallocated = pools.associate { it.name to unallocated(it) }
    val total = order.associateWith { c -> unallocated.values.sumOf { it[c] ?: 0L } }
    val sourceTransfers = coverNegatives(doc.sourceArticle, total, "источнике")

    return DistributionResult(
      sections = sections.mapIndexed { i, s -> s.copy(rows = rows[i]) },
      transfers = articleTransfers + sourceTransfers,
      unallocated = unallocated.mapValues { it.value.money() },
      unallocatedBase = unallocated.mapValues { RawMoney(baseOf(it.value)) },
      warnings = warnings,
    )
  }

  // adds debt rows and returns transfers of currencies inside of articles
  private fun addDebts(): List<Transfer> {
    val transfers = mutableListOf<Transfer>()
    val debtRows = mutableListOf<Row>()
    for (article in input.articles.filter { it.coverOverspend }) {
      val rests = order.associateWith { article.rests[it]?.value ?: 0L }.toMutableMap()
      val net = baseOf(rests)
      if (net < 0) {
        val negatives = order.filter { rests.getValue(it) < 0 }
        val currency = if (negatives.size == 1 || base !in negatives) negatives.first() else base
        val amount = fromBase(currency, -net)
        rests[currency] = rests.getValue(currency) + amount
        debtRows += Row(article.name, DebtRule, result = mapOf(currency to RawMoney(amount)))
      }
      transfers += coverNegatives(article.name, rests, "статье ${article.name}")
    }
    if (debtRows.isEmpty()) return transfers

    var index = sections.indexOfFirst { it.kind == SectionKind.DEBTS }
    if (index < 0) {
      val pool = doc.pools.firstOrNull { !it.manual } ?: doc.pools.firstOrNull()
      if (pool == null) {
        warnings += "Есть долги, но нет пулов для них"
        return transfers
      }
      sections += Section(DEBTS_SECTION_TITLE, pool.name, SectionKind.DEBTS)
      rows += mutableListOf<Row>()
      index = sections.lastIndex
    }
    rows[index].apply {
      clear()
      addAll(debtRows)
    }
    return transfers
  }

  // moves money from currencies with plus to currencies with minus, base currency first
  private fun coverNegatives(article: String, balances: Map<Uuid, Long>, where: String): List<Transfer> {
    val bal = balances.toMutableMap()
    val transfers = mutableListOf<Transfer>()
    for (negative in order) {
      var need = -(bal[negative] ?: 0L)
      for (positive in order) {
        if (need <= 0) break
        val available = bal[positive] ?: 0L
        if (positive == negative || available <= 0) continue
        val needBase = toBase(negative, need)
        val availableBase = toBase(positive, available)
        val from: Long
        val to: Long
        if (availableBase >= needBase) {
          from = minOf(available, fromBase(positive, needBase))
          to = need
        } else {
          from = available
          to = minOf(need, fromBase(negative, availableBase))
        }
        if (from <= 0 || to <= 0) continue
        bal[positive] = available - from
        bal[negative] = (bal[negative] ?: 0L) + to
        need -= to
        transfers += Transfer(article, positive, RawMoney(from), negative, RawMoney(to))
      }
      if (need > 0) warnings += "Не хватает денег для покрытия минуса в $where"
    }
    return transfers
  }

  private fun calculatePool(pool: Pool) {
    val sectionIds = sections.indices.filter { sections[it].pool == pool.name }
    val rowRefs = sectionIds.flatMap { s -> rows[s].indices.map { s to it } }

    fun ruleOf(ref: Pair<Int, Int>) = rows[ref.first][ref.second].rule

    // 1. shortage of other pools
    rowRefs.filter { ruleOf(it) is ShortageOfRule }.forEach { setResult(pool, it, shortage(pool, ruleOf(it) as ShortageOfRule)) }
    // 2. fixed, total and debts
    rowRefs.forEach { ref ->
      val rule = ruleOf(ref)
      val row = rows[ref.first][ref.second]
      when (rule) {
        is FixedRule -> setResult(pool, ref, rule.amounts.raw())
        is TotalRule -> setResult(pool, ref, split(rule.total.value, rule.fixed.raw(), rule.restCurrency))
        is DebtRule -> add(pool, row.result.raw())
        else -> {}
      }
    }
    // 3. percents of the whole pool
    val percents = rowRefs.filter { ruleOf(it) is PercentRule }
    val percentTotals = roundPercents(percents.map { (ruleOf(it) as PercentRule).percent }, poolBase(pool), pool, "Проценты")
    percents.forEachIndexed { i, ref ->
      val rule = ruleOf(ref) as PercentRule
      setResult(pool, ref, split(percentTotals[i], rule.fixed.raw(), rule.restCurrency))
    }
    // 4. shares of what is left
    val shares = rowRefs.filter { ruleOf(it) is ShareRule }
    if (shares.isNotEmpty()) {
      val left = maxOf(0L, baseOf(unallocated(pool)))
      val shareTotals = roundPercents(shares.map { (ruleOf(it) as ShareRule).percent }, left, pool, "Доли")
      shares.forEachIndexed { i, ref ->
        val rule = ruleOf(ref) as ShareRule
        setResult(pool, ref, split(shareTotals[i], rule.fixed.raw(), rule.restCurrency))
      }
    }
  }

  private fun setResult(pool: Pool, ref: Pair<Int, Int>, result: Map<Uuid, Long>) {
    val row = rows[ref.first][ref.second]
    rows[ref.first][ref.second] = row.copy(result = result.money())
    add(pool, result)
    val rule = row.rule
    if (rule is ShortageOfRule) {
      // the money goes to another pool
      val target = allocated[rule.pool] ?: return
      result.forEach { (c, v) -> target.merge(c, -v, Long::plus) }
    }
  }

  private fun add(pool: Pool, amounts: Map<Uuid, Long>) {
    val target = allocated.getValue(pool.name)
    amounts.forEach { (c, v) -> target.merge(c, v, Long::plus) }
  }

  private fun shortage(pool: Pool, rule: ShortageOfRule): Map<Uuid, Long> {
    val target = doc.pools.firstOrNull { it.name == rule.pool }
    if (!pool.manual || target == null || target.name == pool.name) {
      warnings += "Строка покрытия нехватки в пуле ${pool.name} не может покрыть ${rule.pool}"
      return emptyMap()
    }
    val left = unallocated(target)
    val totalBase = rule.manualTotal?.value ?: maxOf(0L, -baseOf(left))
    var remaining = totalBase
    val result = mutableMapOf<Uuid, Long>()
    val negatives = order.filter { (left[it] ?: 0L) < 0 }.sortedByDescending { toBase(it, -left.getValue(it)) }
    for (currency in negatives) {
      if (remaining <= 0) break
      val negativeBase = toBase(currency, -left.getValue(currency))
      val take = minOf(remaining, negativeBase)
      result[currency] = if (take == negativeBase) -left.getValue(currency) else fromBase(currency, take)
      remaining -= take
    }
    if (remaining > 0) result.merge(base, remaining, Long::plus)
    return result
  }

  // total in base currency -> amounts: fixed parts as they are, the rest in restCurrency
  private fun split(totalBase: Long, fixed: Map<Uuid, Long>, restCurrency: Uuid): Map<Uuid, Long> {
    val rest = totalBase - baseOf(fixed)
    if (rest < 0) warnings += "Фиксированные части больше итога"
    val result = fixed.toMutableMap()
    val restAmount = fromBase(restCurrency, maxOf(0L, rest))
    result.merge(restCurrency, restAmount, Long::plus)
    return result
  }

  // Percents which sum to 100 are rounded with the largest remainder method, so the total is exact
  private fun roundPercents(percents: List<Double>, whole: Long, pool: Pool, what: String): List<Long> {
    if (percents.isEmpty()) return emptyList()
    val exact = percents.map { BigDecimal.valueOf(whole).multiply(BigDecimal.valueOf(it)).movePointLeft(2) }
    val sum = percents.sumOf { BigDecimal.valueOf(it) }
    val hundred = BigDecimal(100).compareTo(sum) == 0
    if (what == "Доли" && !hundred) warnings += "Доли пула ${pool.name} дают ${sum.stripTrailingZeros().toPlainString()}%, а не 100%"
    if (!hundred) return exact.map { it.setScale(0, RoundingMode.HALF_UP).longValueExact() }

    val floors = exact.map { it.setScale(0, RoundingMode.FLOOR).longValueExact() }.toMutableList()
    val leftover = (whole - floors.sum()).toInt()
    exact.indices.sortedByDescending { exact[it] - BigDecimal.valueOf(floors[it]) }
      .take(leftover)
      .forEach { floors[it]++ }
    return floors
  }
}
