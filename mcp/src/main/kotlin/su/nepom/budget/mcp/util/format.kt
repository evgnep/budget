package su.nepom.budget.mcp.util

import kotlinx.datetime.LocalDate
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.toBigDecimal
import java.math.BigDecimal

/**
 * Error in the request of an agent. The message is returned to the agent.
 */
internal class ToolError(message: String) : RuntimeException(message)

internal fun formatAmount(money: RawMoney, digitsAfterPoint: Int): String =
    money.toBigDecimal(digitsAfterPoint).toPlainString()

private val amountPattern = Regex("-?\\d+(\\.\\d+)?")

internal fun parseAmount(text: String, digitsAfterPoint: Int): RawMoney {
    if (!amountPattern.matches(text)) throw ToolError("Неверная сумма '$text', пример верной: -1234.56")
    return try {
        RawMoney(BigDecimal(text).movePointRight(digitsAfterPoint).longValueExact())
    } catch (_: ArithmeticException) {
        throw ToolError("Сумма '$text' не подходит: у валюты $digitsAfterPoint знаков после точки")
    }
}

internal fun parseDate(text: String): LocalDate =
    try {
        LocalDate.parse(text)
    } catch (_: IllegalArgumentException) {
        throw ToolError("Неверная дата '$text', нужен формат ГГГГ-ММ-ДД")
    }
