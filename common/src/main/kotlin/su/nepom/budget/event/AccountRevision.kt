package su.nepom.budget.event

import kotlinx.datetime.DayOfWeek
import kotlinx.serialization.Serializable

/**
 * How often an account's balance should be checked ("ревизия"). See docs/account-check.md.
 */
@Serializable
enum class RevisionPeriod { DAY, WEEK, MONTH, QUARTER }

/**
 * Revision (balance check) schedule of an account. See docs/account-check.md.
 */
@Serializable
data class RevisionSchedule(
    val period: RevisionPeriod? = null,
    // used when period == WEEK
    val dayOfWeek: DayOfWeek? = null,
    // 1..28, used when period == MONTH or QUARTER
    val dayOfMonth: Int? = null,
    // 1..3, used when period == QUARTER
    val monthInQuarter: Int? = null,
) {
    val isActive: Boolean get() = period != null

    companion object {
        val EMPTY = RevisionSchedule()
    }
}
