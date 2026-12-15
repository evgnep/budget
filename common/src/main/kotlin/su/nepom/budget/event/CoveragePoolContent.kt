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
 * Budget accounts with one rule: when their money is needed and which money accounts can cover them.
 * See docs/coverage.md.
 */
@Serializable
@SerialName("CoveragePoolContentV1")
data class CoveragePoolContentV1(
  override val id: Uuid,
  val name: String,
  val accounts: List<AccountId>,
  val rule: CoverageRule,
  // empty - any money account fits
  val allowedTags: Set<String> = emptySet(),
  val orderNo: Int = 0,
  override val isHidden: Boolean = false,
) : StorableContent, ActualVersionContent {
  override val objectKind: ObjectKind get() = ObjectKind.COVERAGE_POOL
}

/**
 * Actual version of CoveragePoolContent
 */
typealias CoveragePoolContent = CoveragePoolContentV1

@Serializable
sealed interface CoverageRule

/** The whole rest is needed today */
@Serializable
@SerialName("Immediate")
data object ImmediateCoverageRule : CoverageRule

/** The whole rest is needed by [date] */
@Serializable
@SerialName("ByDate")
data class ByDateCoverageRule(val date: LocalDate) : CoverageRule

/**
 * The rest is split into [months] equal parts. Part `i` is needed by day [day] of month
 * `today + afterMonths + i`.
 */
@Serializable
@SerialName("Spread")
data class SpreadCoverageRule(
  val afterMonths: Int,
  val day: Int,
  val months: Int,
) : CoverageRule

/** Amounts needed by dates; what is left of the rest is needed by the last date */
@Serializable
@SerialName("Schedule")
data class ScheduleCoverageRule(val rows: List<CoverageScheduleRow>) : CoverageRule

@Serializable
data class CoverageScheduleRow(
  val date: LocalDate,
  val amount: RawMoney,
  val currency: CurrencyId,
)

/** The pool does not need to be covered by money */
@Serializable
@SerialName("NotNeeded")
data object NotNeededCoverageRule : CoverageRule

val Session.coveragePoolDao: SimpleObjectDao<CoveragePoolContent>
  get() = simpleObjectDao(ObjectKind.COVERAGE_POOL)

/**
 * Checks only the pool itself. Checks against other pools and accounts (an account in two pools, kind of
 * accounts) are done by the UI: two places can change pools at the same time, and sync must not fail on it.
 */
fun CoveragePoolContent.validate() {
  require(name.isNotBlank()) { "Coverage pool name is empty" }
  require(accounts.size == accounts.toSet().size) { "Coverage pool '$name' has the same account twice" }
  require(allowedTags.none { it.isBlank() }) { "Coverage pool '$name' has an empty tag" }
  when (val r = rule) {
    is SpreadCoverageRule -> {
      require(r.afterMonths >= 0) { "Coverage pool '$name': months before the start must not be negative" }
      require(r.day in 1..28) { "Coverage pool '$name': day must be in 1..28" }
      require(r.months >= 1) { "Coverage pool '$name': number of months must be at least 1" }
    }
    is ScheduleCoverageRule -> {
      require(r.rows.isNotEmpty()) { "Coverage pool '$name': schedule has no rows" }
      require(r.rows.all { it.amount.value > 0 }) { "Coverage pool '$name': schedule amounts must be positive" }
    }
    ImmediateCoverageRule, is ByDateCoverageRule, NotNeededCoverageRule -> {}
  }
}
