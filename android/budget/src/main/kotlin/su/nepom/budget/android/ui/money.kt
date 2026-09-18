package su.nepom.budget.android.ui

import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.RawMoney
import kotlin.math.abs

fun formatMoney(money: RawMoney, currency: CurrencyContent?): String {
    val digits = currency?.digitsAfterPoint ?: 2
    val scale = generateSequence(1L) { it * 10 }.elementAt(digits)
    val value = money.value
    val sign = if (value < 0) "-" else ""
    val absValue = abs(value)
    val units = absValue / scale
    val fraction = absValue % scale
    val grouped = units.toString().reversed().chunked(3).joinToString(" ").reversed()
    val code = currency?.officialCode?.uppercase() ?: ""
    return if (digits == 0) "$sign$grouped $code".trim()
    else "$sign$grouped,${fraction.toString().padStart(digits, '0')} $code".trim()
}

/** Parse a user-entered amount ("1234,56" / "1234.56") into minor units for [currency]. */
fun parseMoneyOrNull(text: String, currency: CurrencyContent?): RawMoney? {
    val digits = currency?.digitsAfterPoint ?: 2
    val normalized = text.trim().replace(" ", "").replace(" ", "").replace(',', '.')
    if (normalized.isEmpty()) return null
    val negative = normalized.startsWith("-")
    val body = normalized.removePrefix("-")
    val parts = body.split('.')
    if (parts.size > 2) return null
    val intPart = parts[0].ifEmpty { "0" }
    if (!intPart.all { it.isDigit() }) return null
    val fracPart = parts.getOrElse(1) { "" }
    if (!fracPart.all { it.isDigit() }) return null
    if (fracPart.length > digits) return null
    val scale = generateSequence(1L) { it * 10 }.elementAt(digits)
    val units = intPart.toLong()
    val fraction = if (digits == 0) 0L else (fracPart.padEnd(digits, '0')).toLong()
    val total = units * scale + fraction
    return RawMoney(if (negative) -total else total)
}
