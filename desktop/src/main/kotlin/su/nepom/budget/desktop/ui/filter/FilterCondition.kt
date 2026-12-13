package su.nepom.budget.desktop.ui.filter

import su.nepom.budget.model.AccountId
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import java.time.LocalDate

sealed interface FilterCondition

data class DateRangeCondition(val from: LocalDate?, val to: LocalDate?) : FilterCondition
data class CurrencyCondition(val currency: CurrencyId?) : FilterCondition
data class TextCondition(val text: String) : FilterCondition
data class BooleanCondition(val value: Boolean) : FilterCondition
data class AccountsCondition(val accounts: Set<AccountId>) : FilterCondition
data class TagCondition(val tag: String?) : FilterCondition
data class TagsCondition(val tags: Set<String>) : FilterCondition
data class YearRangeCondition(val from: Int?, val to: Int?) : FilterCondition
data class IntRangeCondition(val from: Int?, val to: Int?) : FilterCondition
data class SelectCondition<T>(val value: T?) : FilterCondition
data class FlagCondition(val flag: Boolean?) : FilterCondition
data class DateCondition(val date: LocalDate?) : FilterCondition

enum class AmountFilterMode(val label: String) {
    ANY("любая"),
    GTE("не менее"),
    LTE("не более"),
    BETWEEN("от...до");

    override fun toString() = label
}

data class AmountFilterCondition(val mode: AmountFilterMode, val min: RawMoney?, val max: RawMoney?) : FilterCondition
