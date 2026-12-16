package su.nepom.budget.utils

import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import su.nepom.budget.event.DepositInfo
import su.nepom.budget.model.RawMoney
import kotlin.math.roundToLong

/** Negative if the end date has passed. */
fun DepositInfo.daysLeft(today: LocalDate): Int = today.daysUntil(endDate)

/**
 * Rough income for the whole term: replenishment, capitalization and changes of the rate are not counted.
 * Null if there is no open date or rate.
 */
fun DepositInfo.expectedIncome(rest: RawMoney): RawMoney? {
  val open = openDate ?: return null
  val percent = rate ?: return null
  return RawMoney((rest.value * percent / 100 * open.daysUntil(endDate) / 365).roundToLong())
}
