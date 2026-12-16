package su.nepom.budget.desktop.ui.deposit

import su.nepom.budget.event.InterestPayment
import java.math.BigDecimal

internal val InterestPayment.label: String
    get() = when (this) {
        InterestPayment.DAILY -> "ежедневно"
        InterestPayment.MONTHLY -> "ежемесячно"
        InterestPayment.AT_END -> "в конце срока"
    }

internal fun formatRate(rate: Double): String = BigDecimal.valueOf(rate).stripTrailingZeros().toPlainString()

/** A rate not less than zero with a point or a comma; null if the text is empty or wrong. */
internal fun parseRate(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }
