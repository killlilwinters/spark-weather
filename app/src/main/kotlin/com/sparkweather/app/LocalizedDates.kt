package com.sparkweather.app

import androidx.annotation.StringRes
import com.sparkweather.core.model.DetailDay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

internal fun String.titleFirst(locale: Locale): String =
    replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }

/** "Saturday, 26 December 2026" / "Субота, 26 грудня 2026". */
internal fun formatFullDate(date: LocalDate, locale: Locale): String =
    date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", locale)).titleFirst(locale)

/** "26 Dec" or "26 Dec 2026" / "26 груд." or "26 груд. 2026". */
internal fun formatShortDate(date: LocalDate, locale: Locale, withYear: Boolean = false): String =
    date.format(DateTimeFormatter.ofPattern(if (withYear) "d MMM yyyy" else "d MMM", locale))

/** "26 December" / "26 грудня" (genitive month form where the language uses one). */
internal fun formatDayAndMonth(date: LocalDate, locale: Locale): String =
    date.format(DateTimeFormatter.ofPattern("d MMMM", locale))

/** "Sat, 26 Dec" / "Сб, 26 груд.". */
internal fun formatEventDate(time: ZonedDateTime, locale: Locale): String =
    time.format(DateTimeFormatter.ofPattern("EEE, d MMM", locale)).titleFirst(locale)

/** Standalone month and year in nominative form: "December 2026" / "Грудень 2026". */
internal fun formatMonthYear(month: YearMonth, locale: Locale): String =
    month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)).titleFirst(locale)

/** Standalone short month name: "Dec" / "Гру". */
internal fun formatShortMonth(month: Month, locale: Locale): String =
    month.getDisplayName(TextStyle.SHORT_STANDALONE, locale).titleFirst(locale)

/** Standalone short weekday name: "Sat" / "Сб". */
internal fun formatShortWeekday(day: DayOfWeek, locale: Locale): String =
    day.getDisplayName(TextStyle.SHORT_STANDALONE, locale).titleFirst(locale)

/** Standalone single-letter weekday: "S" / "С". */
internal fun formatNarrowWeekday(day: DayOfWeek, locale: Locale): String =
    day.getDisplayName(TextStyle.NARROW_STANDALONE, locale).uppercase(locale)

@StringRes
internal fun onWeekdayRes(day: DayOfWeek): Int = when (day) {
    DayOfWeek.MONDAY -> R.string.weekday_on_mon
    DayOfWeek.TUESDAY -> R.string.weekday_on_tue
    DayOfWeek.WEDNESDAY -> R.string.weekday_on_wed
    DayOfWeek.THURSDAY -> R.string.weekday_on_thu
    DayOfWeek.FRIDAY -> R.string.weekday_on_fri
    DayOfWeek.SATURDAY -> R.string.weekday_on_sat
    DayOfWeek.SUNDAY -> R.string.weekday_on_sun
}

@StringRes
internal fun possessiveDayRes(day: DetailDay): Int = when (day.dayOffset) {
    0 -> R.string.day_possessive_today
    -1 -> R.string.day_possessive_yesterday
    else -> when (runCatching { LocalDate.parse(day.date).dayOfWeek }.getOrNull()) {
        DayOfWeek.MONDAY -> R.string.day_possessive_mon
        DayOfWeek.TUESDAY -> R.string.day_possessive_tue
        DayOfWeek.WEDNESDAY -> R.string.day_possessive_wed
        DayOfWeek.THURSDAY -> R.string.day_possessive_thu
        DayOfWeek.FRIDAY -> R.string.day_possessive_fri
        DayOfWeek.SATURDAY -> R.string.day_possessive_sat
        DayOfWeek.SUNDAY -> R.string.day_possessive_sun
        null -> R.string.day_possessive_other
    }
}

@StringRes
internal fun subjectDayRes(day: DetailDay): Int = when (day.dayOffset) {
    0 -> R.string.day_subject_today
    -1 -> R.string.day_subject_yesterday
    else -> when (runCatching { LocalDate.parse(day.date).dayOfWeek }.getOrNull()) {
        DayOfWeek.MONDAY -> R.string.day_subject_mon
        DayOfWeek.TUESDAY -> R.string.day_subject_tue
        DayOfWeek.WEDNESDAY -> R.string.day_subject_wed
        DayOfWeek.THURSDAY -> R.string.day_subject_thu
        DayOfWeek.FRIDAY -> R.string.day_subject_fri
        DayOfWeek.SATURDAY -> R.string.day_subject_sat
        DayOfWeek.SUNDAY -> R.string.day_subject_sun
        null -> R.string.day_subject_other
    }
}

@StringRes
internal fun chanceSubtitleRes(day: DetailDay): Int = when (day.dayOffset) {
    0 -> R.string.precip_chance_subtitle_today
    -1 -> R.string.precip_chance_subtitle_yesterday
    else -> when (runCatching { LocalDate.parse(day.date).dayOfWeek }.getOrNull()) {
        DayOfWeek.MONDAY -> R.string.precip_chance_subtitle_mon
        DayOfWeek.TUESDAY -> R.string.precip_chance_subtitle_tue
        DayOfWeek.WEDNESDAY -> R.string.precip_chance_subtitle_wed
        DayOfWeek.THURSDAY -> R.string.precip_chance_subtitle_thu
        DayOfWeek.FRIDAY -> R.string.precip_chance_subtitle_fri
        DayOfWeek.SATURDAY -> R.string.precip_chance_subtitle_sat
        DayOfWeek.SUNDAY -> R.string.precip_chance_subtitle_sun
        null -> R.string.precip_chance_subtitle_other
    }
}

@StringRes
internal fun forMonthRes(month: Month): Int = when (month) {
    Month.JANUARY -> R.string.month_for_1
    Month.FEBRUARY -> R.string.month_for_2
    Month.MARCH -> R.string.month_for_3
    Month.APRIL -> R.string.month_for_4
    Month.MAY -> R.string.month_for_5
    Month.JUNE -> R.string.month_for_6
    Month.JULY -> R.string.month_for_7
    Month.AUGUST -> R.string.month_for_8
    Month.SEPTEMBER -> R.string.month_for_9
    Month.OCTOBER -> R.string.month_for_10
    Month.NOVEMBER -> R.string.month_for_11
    Month.DECEMBER -> R.string.month_for_12
}
