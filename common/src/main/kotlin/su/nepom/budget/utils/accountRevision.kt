package su.nepom.budget.utils

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import su.nepom.budget.event.RevisionPeriod
import su.nepom.budget.event.RevisionSchedule

/**
 * The last planned revision date on or before [today], or null if the schedule is not active.
 * See docs/account-check.md.
 */
fun lastScheduledOnOrBefore(today: LocalDate, schedule: RevisionSchedule): LocalDate? =
    when (schedule.period) {
        null -> null
        RevisionPeriod.DAY -> today
        RevisionPeriod.WEEK -> lastDayOfWeekOnOrBefore(today, requireNotNull(schedule.dayOfWeek))
        RevisionPeriod.MONTH -> lastMonthlyDateOnOrBefore(today, requireNotNull(schedule.dayOfMonth))
        RevisionPeriod.QUARTER ->
            lastQuarterlyDateOnOrBefore(today, requireNotNull(schedule.monthInQuarter), requireNotNull(schedule.dayOfMonth))
    }

/**
 * The next planned revision date, strictly after [today], or null if the schedule is not active.
 */
fun nextScheduledAfter(today: LocalDate, schedule: RevisionSchedule): LocalDate? =
    when (schedule.period) {
        null -> null
        RevisionPeriod.DAY -> today.plus(1, DateTimeUnit.DAY)
        RevisionPeriod.WEEK -> nextDayOfWeekAfter(today, requireNotNull(schedule.dayOfWeek))
        RevisionPeriod.MONTH -> nextMonthlyDateAfter(today, requireNotNull(schedule.dayOfMonth))
        RevisionPeriod.QUARTER ->
            nextQuarterlyDateAfter(today, requireNotNull(schedule.monthInQuarter), requireNotNull(schedule.dayOfMonth))
    }

/**
 * True if the account must be checked: the latest planned revision date on or before [today] is
 * strictly after [lastCheckedDate] (or there was no check at all).
 */
fun needsCheck(schedule: RevisionSchedule, today: LocalDate, lastCheckedDate: LocalDate?): Boolean =
    lastScheduledOnOrBefore(today, schedule)
        ?.let { planned -> lastCheckedDate == null || planned > lastCheckedDate }
        ?: false

private fun lastDayOfWeekOnOrBefore(today: LocalDate, dayOfWeek: DayOfWeek): LocalDate {
    val diff = (today.dayOfWeek.isoDayNumber - dayOfWeek.isoDayNumber + 7) % 7
    return today.minus(diff, DateTimeUnit.DAY)
}

private fun nextDayOfWeekAfter(today: LocalDate, dayOfWeek: DayOfWeek): LocalDate {
    val diff = (dayOfWeek.isoDayNumber - today.dayOfWeek.isoDayNumber + 7) % 7
    return today.plus(if (diff == 0) 7 else diff, DateTimeUnit.DAY)
}

private fun lastMonthlyDateOnOrBefore(today: LocalDate, dayOfMonth: Int): LocalDate {
    val thisMonth = LocalDate(today.year, today.monthNumber, dayOfMonth)
    return if (today >= thisMonth) thisMonth else thisMonth.minus(1, DateTimeUnit.MONTH)
}

private fun nextMonthlyDateAfter(today: LocalDate, dayOfMonth: Int): LocalDate {
    val thisMonth = LocalDate(today.year, today.monthNumber, dayOfMonth)
    return if (today < thisMonth) thisMonth else thisMonth.plus(1, DateTimeUnit.MONTH)
}

// the scheduled date (dayOfMonth of the monthInQuarter-th month) of the quarter that [today] falls into
private fun quarterlyDateIn(today: LocalDate, monthInQuarter: Int, dayOfMonth: Int): LocalDate {
    val quarterStartMonth = ((today.monthNumber - 1) / 3) * 3 + 1
    val targetMonth = LocalDate(today.year, quarterStartMonth, 1).plus(monthInQuarter - 1, DateTimeUnit.MONTH)
    return LocalDate(targetMonth.year, targetMonth.monthNumber, dayOfMonth)
}

private fun lastQuarterlyDateOnOrBefore(today: LocalDate, monthInQuarter: Int, dayOfMonth: Int): LocalDate {
    val candidate = quarterlyDateIn(today, monthInQuarter, dayOfMonth)
    return if (today >= candidate) candidate else candidate.minus(3, DateTimeUnit.MONTH)
}

private fun nextQuarterlyDateAfter(today: LocalDate, monthInQuarter: Int, dayOfMonth: Int): LocalDate {
    val candidate = quarterlyDateIn(today, monthInQuarter, dayOfMonth)
    return if (today < candidate) candidate else candidate.plus(3, DateTimeUnit.MONTH)
}
