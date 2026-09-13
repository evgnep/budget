package su.nepom.budget.desktop.ui.filter

import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.ComboBox
import javafx.scene.control.DatePicker
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import su.nepom.budget.desktop.util.fx.setupFlexibleDateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

enum class DateRangePreset(val label: String) {
    ALL("За все время"),
    TODAY("Сегодня"),
    LAST_7_DAYS("За 7 дней"),
    THIS_WEEK("За неделю"),
    THIS_MONTH("За месяц"),
    CUSTOM("По выбору");

    override fun toString() = label
}

private val PERIOD_HINT_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy")

class DateRangeFilterWidget(
    id: String,
    defaultPreset: DateRangePreset = DateRangePreset.ALL,
) : AbstractFilterWidget<DateRangeCondition>(id, DateRangeCondition(null, null)) {

    private val dateRangeComboBox = ComboBox<DateRangePreset>().apply {
        items.setAll(*DateRangePreset.entries.toTypedArray())
        selectionModel.select(defaultPreset)
    }
    private val fromDatePicker = DatePicker().apply { prefWidth = 150.0; setupFlexibleDateFormat() }
    private val toDatePicker = DatePicker().apply { prefWidth = 150.0; setupFlexibleDateFormat() }
    private val customDateBox = HBox(5.0, Label("с"), fromDatePicker, Label("по"), toDatePicker)
        .apply { alignment = Pos.CENTER_LEFT }
    private val periodHintLabel = Label().apply { style = "-fx-text-fill: #8b95a2; -fx-font-family: monospace;" }

    override val node: Node = HBox(5.0).apply {
        alignment = Pos.CENTER_LEFT
        children += Label("Период")
        children += dateRangeComboBox
        children += periodHintLabel
        children += customDateBox
    }

    init {
        dateRangeComboBox.valueProperty().addListener { _, _, _ -> update() }
        fromDatePicker.valueProperty().addListener { _, _, _ -> update() }
        toDatePicker.valueProperty().addListener { _, _, _ -> update() }
        update()
    }

    fun currentRange(): Pair<LocalDate?, LocalDate?> = resolveRange()

    fun setCustomRange(from: LocalDate?, to: LocalDate?) {
        dateRangeComboBox.selectionModel.select(if (from == null && to == null) DateRangePreset.ALL else DateRangePreset.CUSTOM)
        fromDatePicker.value = from
        toDatePicker.value = to
    }

    override fun reset() {
        dateRangeComboBox.selectionModel.select(DateRangePreset.ALL)
        fromDatePicker.value = null
        toDatePicker.value = null
        flush()
    }

    private fun resolveRange(): Pair<LocalDate?, LocalDate?> {
        val today = LocalDate.now()
        return when (dateRangeComboBox.value) {
            DateRangePreset.ALL -> null to null
            DateRangePreset.TODAY -> today to today
            DateRangePreset.LAST_7_DAYS -> today.minusDays(6) to today
            DateRangePreset.THIS_WEEK ->
                today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) to
                    today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
            DateRangePreset.THIS_MONTH ->
                today.withDayOfMonth(1) to today.withDayOfMonth(today.lengthOfMonth())
            DateRangePreset.CUSTOM, null -> fromDatePicker.value to toDatePicker.value
        }
    }

    private fun update() {
        val custom = dateRangeComboBox.value == DateRangePreset.CUSTOM
        customDateBox.isVisible = custom
        customDateBox.isManaged = custom
        val (from, to) = resolveRange()
        updateCondition(DateRangeCondition(from, to))
        updateHint(from, to)
    }

    private fun updateHint(from: LocalDate?, to: LocalDate?) {
        val preset = dateRangeComboBox.value
        periodHintLabel.text = when {
            preset == null || preset == DateRangePreset.ALL || preset == DateRangePreset.CUSTOM -> ""
            from == null || to == null -> ""
            from == to -> from.format(PERIOD_HINT_FORMAT)
            else -> "${from.format(PERIOD_HINT_FORMAT)} — ${to.format(PERIOD_HINT_FORMAT)}"
        }
    }
}
