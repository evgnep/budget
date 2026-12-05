package su.nepom.budget.utils

import kotlinx.datetime.Instant
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinInstant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

fun LocalDate.toStartOfDayInstant(zone: ZoneId = ZoneId.systemDefault()): Instant =
    atStartOfDay(zone).toInstant().toKotlinInstant()

fun LocalDate.toEndOfDayInstant(zone: ZoneId = ZoneId.systemDefault()): Instant =
    atTime(LocalTime.MAX).atZone(zone).toInstant().toKotlinInstant()

fun kotlinx.datetime.LocalDate.toStartOfDayInstant(): Instant = toJavaLocalDate().toStartOfDayInstant()

fun kotlinx.datetime.LocalDate.toEndOfDayInstant(): Instant = toJavaLocalDate().toEndOfDayInstant()
