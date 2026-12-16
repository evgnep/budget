package su.nepom.budget.event

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

@Serializable
enum class InterestPayment { DAILY, MONTHLY, AT_END }

/** Terms of a deposit, see docs/deposits.md */
@Serializable
data class DepositInfo(
  val endDate: LocalDate,
  val openDate: LocalDate? = null,
  // TODO percent a year; if floatingRate - the current value
  val rate: Double? = null,
  val floatingRate: Boolean = false,
  val interestPayment: InterestPayment? = null,
  // TODO the interest stays on the deposit
  val interestToDeposit: Boolean = false,
  val autoRenewal: Boolean = false,
  val replenishment: Boolean = false,
  // TODO the money can be taken at any day without losing the interest
  val freeWithdrawal: Boolean = false,
  // TODO the deposit can be closed before endDate, all the interest is lost
  val earlyWithdrawal: Boolean = false,
  val comment: String = "",
)

fun DepositInfo.validate() {
  require(openDate.let { it == null || it <= endDate }) { "Open date $openDate is after end date $endDate" }
  require(rate.let { it == null || (it >= 0 && it.isFinite()) }) { "Wrong rate $rate" }
  require(!(freeWithdrawal && earlyWithdrawal)) { "Early withdrawal makes no sense with free withdrawal" }
}
