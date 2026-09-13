package su.nepom.budget.utils

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import su.nepom.budget.event.RevisionPeriod
import su.nepom.budget.event.RevisionSchedule

class AccountRevisionTest {

    private fun date(s: String) = LocalDate.parse(s)

    @Test
    fun `no period means no schedule`() {
        assertThat(lastScheduledOnOrBefore(date("2026-09-13"), RevisionSchedule.EMPTY)).isNull()
        assertThat(nextScheduledAfter(date("2026-09-13"), RevisionSchedule.EMPTY)).isNull()
        assertThat(needsCheck(RevisionSchedule.EMPTY, date("2026-09-13"), null)).isFalse()
    }

    @Test
    fun `daily schedule is always due today and tomorrow`() {
        val schedule = RevisionSchedule(period = RevisionPeriod.DAY)
        val today = date("2026-09-13")
        assertThat(lastScheduledOnOrBefore(today, schedule)).isEqualTo(today)
        assertThat(nextScheduledAfter(today, schedule)).isEqualTo(date("2026-09-14"))
    }

    @Test
    fun `weekly schedule on friday`() {
        // 2026-09-13 is a Sunday
        val schedule = RevisionSchedule(period = RevisionPeriod.WEEK, dayOfWeek = DayOfWeek.FRIDAY)
        assertThat(lastScheduledOnOrBefore(date("2026-09-13"), schedule)).isEqualTo(date("2026-09-11"))
        assertThat(nextScheduledAfter(date("2026-09-13"), schedule)).isEqualTo(date("2026-09-18"))
        // today is the scheduled day itself
        val friday = date("2026-09-11")
        assertThat(lastScheduledOnOrBefore(friday, schedule)).isEqualTo(friday)
        assertThat(nextScheduledAfter(friday, schedule)).isEqualTo(date("2026-09-18"))
    }

    @Test
    fun `monthly schedule`() {
        val schedule = RevisionSchedule(period = RevisionPeriod.MONTH, dayOfMonth = 10)
        assertThat(lastScheduledOnOrBefore(date("2026-09-01"), schedule)).isEqualTo(date("2026-08-10"))
        assertThat(nextScheduledAfter(date("2026-09-01"), schedule)).isEqualTo(date("2026-09-10"))
        assertThat(lastScheduledOnOrBefore(date("2026-09-10"), schedule)).isEqualTo(date("2026-09-10"))
        assertThat(nextScheduledAfter(date("2026-09-10"), schedule)).isEqualTo(date("2026-10-10"))
    }

    @Test
    fun `quarterly schedule`() {
        // 2nd month of the quarter, day 15 - e.g. Feb 15 / May 15 / Aug 15 / Nov 15
        val schedule = RevisionSchedule(period = RevisionPeriod.QUARTER, monthInQuarter = 2, dayOfMonth = 15)
        assertThat(lastScheduledOnOrBefore(date("2026-09-13"), schedule)).isEqualTo(date("2026-08-15"))
        assertThat(nextScheduledAfter(date("2026-09-13"), schedule)).isEqualTo(date("2026-11-15"))
        assertThat(lastScheduledOnOrBefore(date("2026-08-15"), schedule)).isEqualTo(date("2026-08-15"))
        assertThat(lastScheduledOnOrBefore(date("2026-01-01"), schedule)).isEqualTo(date("2025-11-15"))
    }

    @Test
    fun `needsCheck is true when not checked since the last planned date`() {
        val schedule = RevisionSchedule(period = RevisionPeriod.WEEK, dayOfWeek = DayOfWeek.FRIDAY)
        val today = date("2026-09-13")
        assertThat(needsCheck(schedule, today, null)).isTrue()
        assertThat(needsCheck(schedule, today, date("2026-09-04"))).isTrue() // older Friday
        assertThat(needsCheck(schedule, today, date("2026-09-11"))).isFalse() // last Friday, already checked
        assertThat(needsCheck(schedule, today, today)).isFalse() // checked today, after the planned date
    }
}
