package su.nepom.budget.desktop.ui.account

import kotlinx.datetime.DayOfWeek
import su.nepom.budget.event.RevisionPeriod
import su.nepom.budget.event.RevisionSchedule
import su.nepom.budget.model.RestMark

internal fun restMarkText(mark: RestMark?): String = when (mark) {
    RestMark.OFF, null -> "Выкл"
    RestMark.IF_ZERO -> "Если 0"
    RestMark.IF_NOT_ZERO -> "Если не 0"
    RestMark.IF_NEGATIVE -> "Если < 0"
    RestMark.IF_POSITIVE -> "Если > 0"
}

internal fun revisionPeriodText(period: RevisionPeriod?): String = when (period) {
    null -> "Не задано"
    RevisionPeriod.DAY -> "Ежедневно"
    RevisionPeriod.WEEK -> "Еженедельно"
    RevisionPeriod.MONTH -> "Ежемесячно"
    RevisionPeriod.QUARTER -> "Ежеквартально"
}

internal fun dayOfWeekText(day: DayOfWeek): String = when (day) {
    DayOfWeek.MONDAY -> "Понедельник"
    DayOfWeek.TUESDAY -> "Вторник"
    DayOfWeek.WEDNESDAY -> "Среда"
    DayOfWeek.THURSDAY -> "Четверг"
    DayOfWeek.FRIDAY -> "Пятница"
    DayOfWeek.SATURDAY -> "Суббота"
    DayOfWeek.SUNDAY -> "Воскресенье"
}

// short text for a table cell, empty when there is no schedule
internal fun revisionScheduleText(schedule: RevisionSchedule): String {
    val period = schedule.period ?: return ""
    val details = when (period) {
        RevisionPeriod.DAY -> null
        RevisionPeriod.WEEK -> schedule.dayOfWeek?.let { dayOfWeekText(it).lowercase() }
        RevisionPeriod.MONTH -> schedule.dayOfMonth?.let { "$it число" }
        RevisionPeriod.QUARTER -> listOfNotNull(
            schedule.monthInQuarter?.let { "$it мес." },
            schedule.dayOfMonth?.let { "$it число" },
        ).joinToString(", ").ifEmpty { null }
    }
    return listOfNotNull(revisionPeriodText(period), details).joinToString(", ")
}
