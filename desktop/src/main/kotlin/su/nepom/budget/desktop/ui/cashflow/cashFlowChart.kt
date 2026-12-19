package su.nepom.budget.desktop.ui.cashflow

import javafx.scene.chart.LineChart
import javafx.scene.chart.NumberAxis
import javafx.scene.chart.XYChart
import javafx.scene.control.Tooltip
import javafx.util.StringConverter
import kotlinx.datetime.LocalDate
import su.nepom.budget.desktop.util.formatDate
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.CashFlowResult
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toBigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import kotlin.math.ceil

private val AXIS_FORMAT = DecimalFormat("#,##0", DecimalFormatSymbols().apply { groupingSeparator = ' ' })

/**
 * A step chart of the rest of the plan from today to [to] with the line of the threshold.
 * Amounts are in the currency of the plan with [digits] after the point, [currency] is added to the texts of the points.
 */
internal fun cashFlowChart(result: CashFlowResult, digits: Int, currency: String, to: LocalDate): LineChart<Number, Number> {
    val from = result.today
    val end = maxOf(to, from.plusDays(1))
    val days = (end.toEpochDays() - from.toEpochDays()).toDouble()
    val xAxis = NumberAxis(from.toEpochDays().toDouble(), end.toEpochDays().toDouble(), ceil(days / 12).coerceAtLeast(1.0))
    xAxis.tickLabelFormatter = object : StringConverter<Number>() {
        override fun toString(value: Number?) = value?.let { LocalDate.fromEpochDays(it.toInt()).formatDate() } ?: ""
        override fun fromString(string: String?): Number? = null
    }
    val yAxis = NumberAxis().apply {
        isForceZeroInRange = false
        isAutoRanging = true
        tickLabelFormatter = object : StringConverter<Number>() {
            override fun toString(value: Number?) = value?.let { AXIS_FORMAT.format(it.toDouble()) } ?: ""
            override fun fromString(string: String?): Number? = null
        }
    }
    val chart = LineChart(xAxis, yAxis).apply {
        title = null
        animated = false
        createSymbols = true
        minHeight = 220.0
        prefHeight = 260.0
    }

    fun value(amount: RawMoney) = amount.toBigDecimal(digits).toDouble()
    fun text(amount: RawMoney) = "${amount.format(digits)} $currency"

    val rest = XYChart.Series<Number, Number>().apply { name = "Остаток" }
    val threshold = XYChart.Series<Number, Number>().apply { name = "Порог" }
    var previous = result.initialBalance
    rest.data += XYChart.Data<Number, Number>(from.toEpochDays(), value(previous), "${from.formatDate()}\nНачало: ${text(previous)}")
    for (line in result.lines.filter { it.amountInPlan != null }) {
        val day = line.date.toEpochDays()
        // the line is a step: the old value up to the date, then the new one
        rest.data += XYChart.Data<Number, Number>(day, value(previous))
        rest.data += XYChart.Data<Number, Number>(
            day, value(line.balance),
            "${line.date.formatDate()}\n${line.description}\n${text(line.amountInPlan!!)}\nОстаток: ${text(line.balance)}",
        )
        previous = line.balance
    }
    rest.data += XYChart.Data<Number, Number>(end.toEpochDays(), value(previous))
    threshold.data += XYChart.Data<Number, Number>(from.toEpochDays(), value(result.threshold))
    threshold.data += XYChart.Data<Number, Number>(end.toEpochDays(), value(result.threshold))
    chart.data.setAll(rest, threshold)

    // symbols are made when a series is added to the chart; only the points of rows have them
    threshold.data.forEach { it.node?.isVisible = false }
    rest.data.forEach { data ->
        val node = data.node ?: return@forEach
        val tooltip = data.extraValue as String?
        if (tooltip == null) {
            node.isVisible = false
        } else {
            node.style = "-fx-padding: 3px;"
            Tooltip.install(node, Tooltip(tooltip))
        }
    }
    return chart
}

private fun LocalDate.plusDays(days: Int): LocalDate = LocalDate.fromEpochDays(toEpochDays() + days)
