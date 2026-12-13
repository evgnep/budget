package su.nepom.budget.utils

import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.RawMoney

/**
 * Converts [raw] from one currency to another. Rates are given for the base currency, so the sum
 * goes through it. Null if a rate is missing (a sum in the same currency needs no rate).
 */
fun convert(raw: RawMoney, from: CurrencyContent, to: CurrencyContent, rates: CurrenciesExchangeRatesContent?): Double? {
  val amount = raw.toBigDecimal(from.digitsAfterPoint).toDouble()
  if (from.id == to.id) return amount
  if (rates == null) return null
  val rateFrom = rates.rates[from.officialCode.lowercase()]?.takeIf { it != 0.0 } ?: return null
  val rateTo = rates.rates[to.officialCode.lowercase()] ?: return null
  return amount / rateFrom * rateTo
}
