package su.nepom.budget.desktop.util

import kotlinx.datetime.Instant
import kotlinx.datetime.toJavaInstant
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinInstant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val zone: ZoneId = ZoneId.systemDefault()
private val dateTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")
private val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("dd-MM-yyyy")
private val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun LocalDate.toStartOfDayInstant(): Instant =
    atStartOfDay(zone).toInstant().toKotlinInstant()

fun LocalDate.toEndOfDayInstant(): Instant =
    atTime(LocalTime.MAX).atZone(zone).toInstant().toKotlinInstant()

fun Instant.toLocalDate(): LocalDate =
    toJavaInstant().atZone(zone).toLocalDate()

fun Instant.formatDateTime(): String =
    dateTimeFormat.format(toJavaInstant().atZone(zone))

fun Instant.formatTime(): String =
    timeFormat.format(toJavaInstant().atZone(zone))

fun LocalDate.formatDate(): String =
    dateFormat.format(this)

fun kotlinx.datetime.LocalDate.formatDate(): String = toJavaLocalDate().formatDate()
