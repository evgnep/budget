package su.nepom.budget.desktop.ui.distribution

import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.DebtRule
import su.nepom.budget.event.FixedRule
import su.nepom.budget.event.PercentRule
import su.nepom.budget.event.Rule
import su.nepom.budget.event.ShareRule
import su.nepom.budget.event.ShortageOfRule
import su.nepom.budget.event.TotalRule
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toRawMoneyOrNull
import java.math.BigDecimal

/** Formatting and parsing of amounts and rules of the document */
internal class DistributionFormat(
    val currencies: Map<Uuid, CurrencyContent>,
    val base: Uuid,
    // currencies which the user does not want to see in the forms
    hiddenByUser: Set<Uuid> = emptySet(),
) {
    // the base currency goes first
    val ordered: List<CurrencyContent> =
        currencies.values.filter { !it.hidden }.sortedBy { if (it.id.uuid == base) 0 else 1 }

    val visible: List<CurrencyContent> = ordered.filter { it.id.uuid !in hiddenByUser }
    fun digits(currency: Uuid) = currencies[currency]?.digitsAfterPoint ?: 2

    fun name(currency: Uuid) = currencies[currency]?.name ?: "?"

    fun symbol(currency: Uuid) = currencies[currency]?.let { it.symbol.ifEmpty { it.name } } ?: "?"

    fun money(currency: Uuid, amount: RawMoney) = "${amount.format(digits(currency))} ${symbol(currency)}"

    fun amounts(amounts: Map<Uuid, RawMoney>): String =
        ordered.mapNotNull { c -> amounts[c.id.uuid]?.takeIf { it.value != 0L }?.let { money(c.id.uuid, it) } }
            .joinToString(" + ")

    // blank text is zero, null is an error
    fun parse(currency: Uuid, text: String?): RawMoney? =
        if (text.isNullOrBlank()) RawMoney.ZERO else text.toRawMoneyOrNull(digits(currency))

    // text of an input field, zero is an empty field
    fun inputText(currency: Uuid, amount: RawMoney): String =
        if (amount.value == 0L) "" else amount.format(digits(currency))

    fun rule(rule: Rule): String = when (rule) {
        is FixedRule -> "Фиксированные суммы"
        is TotalRule -> "Итог ${money(base, rule.total)}"
        is PercentRule -> "${number(rule.percent)}% пула"
        is ShareRule -> "${number(rule.percent)}% остатка"
        is ShortageOfRule -> "Нехватка пула \"${rule.pool}\""
        DebtRule -> "Долг"
    }

    fun number(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()
}
