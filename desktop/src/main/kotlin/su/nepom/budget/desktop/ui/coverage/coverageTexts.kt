package su.nepom.budget.desktop.ui.coverage

import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import su.nepom.budget.event.ByDateCoverageRule
import su.nepom.budget.event.CoverageRule
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.ImmediateCoverageRule
import su.nepom.budget.event.NotNeededCoverageRule
import su.nepom.budget.event.ScheduleCoverageRule
import su.nepom.budget.event.SpreadCoverageRule
import java.time.format.DateTimeFormatter

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy")

internal fun LocalDate.formatDate(): String = toJavaLocalDate().format(DATE_FORMAT)

/** The symbol of the currency if it has one, else its name. Combo boxes of currencies show names. */
internal fun CurrencyContent?.label(): String = this?.symbol?.ifEmpty { null } ?: this?.name ?: "?"

internal enum class CoverageRuleKind(val label: String) {
    IMMEDIATE("Сразу"),
    BY_DATE("К дате"),
    SPREAD("Делить на месяцы"),
    SCHEDULE("Суммы к датам"),
    NOT_NEEDED("Не требует обеспечения");

    override fun toString() = label

    companion object {
        fun of(rule: CoverageRule): CoverageRuleKind = when (rule) {
            ImmediateCoverageRule -> IMMEDIATE
            is ByDateCoverageRule -> BY_DATE
            is SpreadCoverageRule -> SPREAD
            is ScheduleCoverageRule -> SCHEDULE
            NotNeededCoverageRule -> NOT_NEEDED
        }
    }
}

internal fun CoverageRule.describe(): String = when (this) {
    ImmediateCoverageRule -> "сразу"
    is ByDateCoverageRule -> "к ${date.formatDate()}"
    is SpreadCoverageRule -> "через $afterMonths мес. с $day-го числа, на $months мес."
    is ScheduleCoverageRule -> "суммы к датам: ${rows.size}"
    NotNeededCoverageRule -> "не требует обеспечения"
}
