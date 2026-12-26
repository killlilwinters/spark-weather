package com.sparkweather.app

import androidx.annotation.StringRes
import com.sparkweather.core.model.DetailDay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAccessor
import java.util.Locale

internal fun String.titleFirst(locale: Locale): String =
    replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }

// How a date is written differs from language to language, in its order and in the words between, so
// the patterns stand with the texts.
private fun AppStrings.written(date: TemporalAccessor, @StringRes pattern: Int): String =
    DateTimeFormatter.ofPattern(get(pattern), locale).format(date)

/** "Saturday, December 26, 2026" / "Субота, 26 грудня 2026" / "2026年12月26日土曜日". */
internal fun AppStrings.fullDate(date: LocalDate): String = written(date, R.string.date_full).titleFirst(locale)

/** "Saturday, December 26". */
internal fun AppStrings.weekdayAndDate(date: LocalDate): String =
    written(date, R.string.date_weekday_month).titleFirst(locale)

/** "Dec 26" or "Dec 26, 2026" / "26 груд." or "26 груд. 2026". */
internal fun AppStrings.shortDate(date: LocalDate, withYear: Boolean = false): String =
    written(date, if (withYear) R.string.date_short_year else R.string.date_short)

/** "December 26" / "26 грудня" (genitive month form where the language uses one). */
internal fun AppStrings.dayAndMonth(date: LocalDate): String = written(date, R.string.date_day_month)

/** "Sat, Dec 26" / "Сб, 26 груд.". */
internal fun AppStrings.eventDate(date: LocalDate): String =
    written(date, R.string.date_weekday_month_short).titleFirst(locale)

/** Standalone month and year in nominative form: "December 2026" / "Грудень 2026". */
internal fun AppStrings.monthAndYear(month: YearMonth): String =
    written(month, R.string.date_month_year).titleFirst(locale)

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
