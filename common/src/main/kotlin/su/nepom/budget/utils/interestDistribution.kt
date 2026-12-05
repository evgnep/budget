package su.nepom.budget.utils

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import su.nepom.budget.model.RawMoney
import java.math.BigInteger

// Rules of the distribution of interest are in docs/interest.md

data class DatedAmount(val date: LocalDate, val amount: RawMoney)

data class Distribution(
  // in the order of the weights
  val amounts: List<RawMoney>,
  val unallocated: RawMoney,
)

/** Number of days in `[from, to]`. */
fun periodDays(from: LocalDate, to: LocalDate): Int = from.daysUntil(to) + 1

/**
 * Sum of the rests at the end of every day of `[from, to]`, negative rests count as zero.
 * [restBefore] is the rest before [from]. Movements outside of the period are ignored.
 */
fun balanceWeight(restBefore: RawMoney, movements: List<DatedAmount>, from: LocalDate, to: LocalDate): Long {
  require(from <= to) { "Period start $from is after its end $to" }
  val byDay = movements.groupBy({ it.date }, { it.amount.value }).mapValues { it.value.sum() }
  var rest = restBefore.value
  var weight = 0L
  var day = from
  while (day <= to) {
    rest += byDay[day] ?: 0L
    weight = Math.addExact(weight, rest.coerceAtLeast(0))
    day = day.plus(1, DateTimeUnit.DAY)
  }
  return weight
}

/**
 * Splits [total] in proportion to [weights] with the largest remainder method, so the sum is exact.
 * [fixed] amounts (index in [weights] -> amount) are taken as is, other items share what is left.
 * Money which nobody can get stays unallocated.
 */
fun distribute(total: RawMoney, weights: List<Long>, fixed: Map<Int, RawMoney> = emptyMap()): Distribution {
  require(total.value >= 0) { "Total must not be negative" }
  require(weights.all { it >= 0 }) { "Weights must not be negative" }
  require(fixed.all { it.key in weights.indices && it.value.value >= 0 }) { "Wrong fixed amounts: $fixed" }
  val rest = total.value - fixed.values.sumOf { it.value }
  require(rest >= 0) { "Fixed amounts are greater than total" }

  val amounts = LongArray(weights.size) { fixed[it]?.value ?: 0L }
  val free = weights.indices.filter { it !in fixed && weights[it] > 0 }
  if (free.isEmpty()) return Distribution(amounts.map(::RawMoney), RawMoney(rest))

  val bigRest = BigInteger.valueOf(rest)
  val weightSum = free.fold(BigInteger.ZERO) { acc, i -> acc + BigInteger.valueOf(weights[i]) }
  val remainders = free.associateWith { i ->
    val (share, remainder) = (bigRest * BigInteger.valueOf(weights[i])).divideAndRemainder(weightSum)
    amounts[i] = share.longValueExact()
    remainder
  }
  val leftover = rest - free.sumOf { amounts[it] }
  // the sort is stable, so equal remainders are taken in the order of the list
  free.sortedByDescending { remainders.getValue(it) }
    .take(leftover.toInt())
    .forEach { amounts[it]++ }
  return Distribution(amounts.map(::RawMoney), RawMoney.ZERO)
}

/**
 * Default start of the period which ends on [to]: the day after the previous distribution,
 * or a month before [to] if there was none.
 */
fun defaultInterestPeriodStart(lastDistribution: LocalDate?, to: LocalDate): LocalDate {
  val from = lastDistribution?.plus(1, DateTimeUnit.DAY)
    ?: to.minus(1, DateTimeUnit.MONTH).plus(1, DateTimeUnit.DAY)
  return minOf(from, to)
}
