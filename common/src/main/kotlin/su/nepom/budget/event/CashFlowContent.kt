package su.nepom.budget.event

import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.SimpleObjectDao
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

/**
 * A cash flow plan: accounts for the start rest, the currency and the threshold. Rows are separate
 * objects ([CashFlowRowContent]). See docs/cash-flow.md.
 */
@Serializable
@SerialName("CashFlowPlanContentV1")
data class CashFlowPlanContentV1(
  override val id: Uuid,
  val name: String,
  val currency: CurrencyId,
  val accounts: List<AccountId> = emptyList(),
  // a rest below the threshold is a gap, in the currency of the plan
  val threshold: RawMoney = RawMoney.ZERO,
  // until this date rules without an end are built; null - today plus 12 months
  val horizon: LocalDate? = null,
  val orderNo: Int = 0,
  override val isHidden: Boolean = false,
) : StorableContent, ActualVersionContent {
  override val objectKind: ObjectKind get() = ObjectKind.CASH_FLOW_PLAN
}

/**
 * Actual version of CashFlowPlanContent
 */
typealias CashFlowPlanContent = CashFlowPlanContentV1

/** One expected movement of money, or a monthly rule. See docs/cash-flow.md. */
@Serializable
@SerialName("CashFlowRowContentV1")
data class CashFlowRowContentV1(
  override val id: Uuid,
  val planId: Uuid,
  val description: String,
  // the account which must be in the transaction
  val account: AccountId? = null,
  // plus - income, minus - expense; null - the debt of the card, see docs/cash-flow.md
  val amount: RawMoney? = null,
  // null - the currency of the plan
  val currency: CurrencyId? = null,
  val uncertain: Boolean = false,
  val schedule: CashFlowSchedule,
  // an exception replaces one instance of the rule: the rule and the date of the instance
  val ruleId: Uuid? = null,
  val occurrence: LocalDate? = null,
  val done: Boolean = false,
  // the transaction which made the row done
  val doneBy: Uuid? = null,
  override val isHidden: Boolean = false,
  // only for a card debt: the amount (plus) which is spent on the card each month, the next instances of the rule take it
  val expectedSpend: RawMoney? = null,
  // show the row in the widget "Напоминания потока"
  val remind: Boolean = false,
  // the amount leaves the rest before the date of the row, on the date of the reservation
  val reserve: Boolean = false,
) : StorableContent, ActualVersionContent {
  override val objectKind: ObjectKind get() = ObjectKind.CASH_FLOW_ROW

  val isRule: Boolean get() = schedule is MonthlyCashFlowSchedule

  val isException: Boolean get() = ruleId != null

  /** The row is the debt of a card: its amount is computed. */
  val isCardDebt: Boolean get() = amount == null
}

/**
 * Actual version of CashFlowRowContent
 */
typealias CashFlowRowContent = CashFlowRowContentV1

@Serializable
sealed interface CashFlowSchedule

@Serializable
@SerialName("Once")
data class OnceCashFlowSchedule(val date: LocalDate) : CashFlowSchedule

/**
 * Every month on [day] (1..31) from [from] to [to] (including). If the month is shorter, the last day
 * of the month is used.
 */
@Serializable
@SerialName("Monthly")
data class MonthlyCashFlowSchedule(
  val day: Int,
  val from: LocalDate,
  val to: LocalDate? = null,
) : CashFlowSchedule

val Session.cashFlowPlanDao: SimpleObjectDao<CashFlowPlanContent>
  get() = simpleObjectDao(ObjectKind.CASH_FLOW_PLAN)

val Session.cashFlowRowDao: SimpleObjectDao<CashFlowRowContent>
  get() = simpleObjectDao(ObjectKind.CASH_FLOW_ROW)

/**
 * Checks only the plan itself. Checks which need other objects are done by the UI: two places can
 * change the data at the same time, and sync must not fail on it.
 */
fun CashFlowPlanContent.validate() {
  require(name.isNotBlank()) { "Cash flow plan name is empty" }
  require(accounts.size == accounts.toSet().size) { "Cash flow plan '$name' has the same account twice" }
}

/** Checks only the row itself, see [validate] of the plan. */
fun CashFlowRowContent.validate() {
  require(amount?.value != 0L) { "Cash flow row '$description': amount must not be zero" }
  val schedule = schedule
  require(amount != null || account != null) {
    "Cash flow row '$description': a card debt must have an account"
  }
  require(expectedSpend == null || (amount == null && expectedSpend.value > 0)) {
    "Cash flow row '$description': expected spend must be positive and only for a card debt"
  }
  require(!reserve || amount == null || amount.value < 0) {
    "Cash flow row '$description': only an expense or a card debt can be reserved"
  }
  if (schedule is MonthlyCashFlowSchedule) {
    require(schedule.day in 1..31) { "Cash flow row '$description': day must be in 1..31" }
    require(schedule.to.let { it == null || it >= schedule.from }) {
      "Cash flow row '$description': end date is before start date"
    }
  }
  require((ruleId == null) == (occurrence == null)) {
    "Cash flow row '$description': an exception needs both the rule and the occurrence"
  }
  require(ruleId == null || schedule is OnceCashFlowSchedule) {
    "Cash flow row '$description': an exception must be a single row"
  }
}
