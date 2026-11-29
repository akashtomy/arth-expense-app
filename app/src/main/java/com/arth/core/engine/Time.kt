package com.arth.core.engine

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object Time {
    val IST: ZoneId = ZoneId.of("Asia/Kolkata")

    fun zoned(ms: Long): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(IST)
    fun date(ms: Long): LocalDate = zoned(ms).toLocalDate()
    fun month(ms: Long): YearMonth = YearMonth.from(zoned(ms))
    fun hour(ms: Long): Int = zoned(ms).hour

    fun startOfMonth(m: YearMonth): Long = m.atDay(1).atStartOfDay(IST).toInstant().toEpochMilli()
    fun endOfMonthExclusive(m: YearMonth): Long = startOfMonth(m.plusMonths(1))
    fun at(date: LocalDate, hour: Int, minute: Int): Long = date.atTime(hour, minute).atZone(IST).toInstant().toEpochMilli()

    private val dayFmt = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val monthFmt = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)

    fun day(ms: Long): String = zoned(ms).format(dayFmt)
    fun clock(ms: Long): String = zoned(ms).format(timeFmt).lowercase()
    fun monthLabel(m: YearMonth): String = m.format(monthFmt)

    const val MINUTE = 60_000L
    const val HOUR = 60 * MINUTE
    const val DAY = 24 * HOUR
}
