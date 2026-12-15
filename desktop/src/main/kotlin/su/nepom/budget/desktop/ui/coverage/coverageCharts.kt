package su.nepom.budget.desktop.ui.coverage

import javafx.scene.chart.LineChart
import javafx.scene.chart.NumberAxis
import javafx.scene.chart.XYChart
import javafx.scene.control.Tooltip
import javafx.util.StringConverter
import kotlinx.datetime.LocalDate
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.CoverageOverviewRow
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toBigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import kotlin.math.ceil

private val AXIS_FORMAT = DecimalFormat("#,##0", DecimalFormatSymbols().apply { groupingSeparator = ' ' })

/**
 * A step chart of needed and available money by dates (cumulative) and their difference, from [from] to [to].
 * Amounts are in one currency with [digits] after the point, [currency] is added to the texts of the points.
 */
internal fun coverageChart(
    title: String,
    rows: List<CoverageOverviewRow>,
    digits: Int,
    currency: String,
    from: LocalDate,
    to: LocalDate,
): LineChart<Number, Number> {
    val days = (to.toEpochDays() - from.toEpochDays()).toDouble()
    val xAxis = NumberAxis(from.toEpochDays().toDouble(), to.toEpochDays().toDouble(), ceil(days / 12).coerceAtLeast(1.0))
    xAxis.tickLabelFormatter = object : StringConverter<Number>() {
        override fun toString(value: Number?) = value?.let { LocalDate.fromEpochDays(it.toInt()).formatDate() } ?: ""
        override fun fromString(string: String?): Number? = null
    }
    val yAxis = NumberAxis().apply {
        isForceZeroInRange = true
        tickLabelFormatter = object : StringConverter<Number>() {
            override fun toString(value: Number?) = value?.let { AXIS_FORMAT.format(it.toDouble()) } ?: ""
            override fun fromString(string: String?): Number? = null
        }
    }
    val chart = LineChart(xAxis, yAxis).apply {
        this.title = title
        animated = false
        createSymbols = true
        minHeight = 280.0
        prefHeight = 300.0
    }

    fun value(amount: RawMoney) = amount.toBigDecimal(digits).toDouble()
    fun text(amount: RawMoney) = "${amount.format(digits)} $currency"

    val needed = XYChart.Series<Number, Number>().apply { name = "Нужно к дате" }
    val available = XYChart.Series<Number, Number>().apply { name = "Есть к дате" }
    val difference = XYChart.Series<Number, Number>().apply { name = "Разница" }
    val lines = listOf(
        needed to { row: CoverageOverviewRow -> row.needed },
        available to { row: CoverageOverviewRow -> row.available },
        difference to { row: CoverageOverviewRow -> row.difference },
    )
    rows.forEachIndexed { index, row ->
        val day = row.date.toEpochDays()
        val tooltip = "${row.date.formatDate()}\nНужно: ${text(row.needed)}\nЕсть: ${text(row.available)}\n" +
            "Разница: ${text(row.difference)}"
        lines.forEach { (series, amountOf) ->
            // the line is a step: the old value up to the date, then the new one
            if (index > 0) series.data += XYChart.Data<Number, Number>(day, value(amountOf(rows[index - 1])))
            series.data += XYChart.Data<Number, Number>(day, value(amountOf(row)), tooltip)
        }
    }
    rows.lastOrNull()?.let { last ->
        lines.forEach { (series, amountOf) -> series.data += XYChart.Data<Number, Number>(to.toEpochDays(), value(amountOf(last))) }
    }
    chart.data.setAll(needed, available, difference)

    // symbols are made when a series is added to the chart; only the points of dates have them
    lines.forEach { (series, _) ->
        series.data.forEach { data ->
            val node = data.node ?: return@forEach
            val tooltip = data.extraValue as String?
            if (tooltip == null) {
                node.isVisible = false
            } else {
                node.style = "-fx-padding: 3px;"
                Tooltip.install(node, Tooltip(tooltip))
            }
        }
    }
    return chart
}
