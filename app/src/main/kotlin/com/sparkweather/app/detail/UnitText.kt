package com.sparkweather.app.detail

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import java.util.Locale

/** A unit is set this much smaller than its number. */
private val UnitSize = 0.78.em

/** The gap before it is a sliver beside this font's own space, which is as wide as a digit. */
private val UnitGap = 0.3.em

/** A speed's unit is as large as its number, and so stands a little further off. */
private val SpeedGap = 0.5.em

private val Period = Regex("(?<=\\d) ?(AM|PM)$")
private val SpeedUnit = Regex("(?<=\\d) (m/s|km/h|mph)$")
private val MeasureUnit = Regex("(?<=\\d)(%| (mmHg|inHg|mbar|hPa|mm|cm|km|mi|in)| ?(AM|PM))$")

/**
 * Splits a figure from the unit set small after it, or returns the whole text and an empty unit.
 * Speeds keep their unit at full size. AM and PM close up to the time.
 */
internal fun splitUnit(text: String, periodOnly: Boolean = false): Pair<String, String> {
    val match = (if (periodOnly) Period else MeasureUnit).find(text) ?: return text to ""
    val unit = match.value
    return text.substring(0, match.range.first) to if (unit.endsWith("M")) unit.trim() else unit
}

private fun annotate(parts: Pair<String, String>): AnnotatedString = buildAnnotatedString {
    append(parts.first)
    val unit = parts.second.trimStart()
    if (unit.length < parts.second.length) withStyle(SpanStyle(fontSize = UnitGap)) { append(' ') }
    if (unit.isNotEmpty()) withStyle(SpanStyle(fontSize = UnitSize)) { append(unit) }
}

/** [text] with its measuring unit, AM or PM set small. A speed only closes up to its unit. */
internal fun withSmallUnit(text: String): AnnotatedString {
    val speed = SpeedUnit.find(text) ?: return annotate(splitUnit(text))
    return buildAnnotatedString {
        append(text, 0, speed.range.first)
        withStyle(SpanStyle(fontSize = SpeedGap)) { append(' ') }
        append(speed.value.trim())
    }
}

/** A sentence with every AM and PM, and the units of a duration, set small. */
internal fun withSmallPeriods(text: String): AnnotatedString = withSmallCaps(text, PeriodInText)

/** The same for a figure standing alone in the Moon sheet, whose days and distances are small capitals too. */
internal fun withSmallMeasure(text: String): AnnotatedString = withSmallCaps(text, MeasureInText)

private fun withSmallCaps(text: String, units: Regex): AnnotatedString = buildAnnotatedString {
    var from = 0
    for (match in units.findAll(text)) {
        append(text, from, match.range.first)
        withStyle(SpanStyle(fontSize = UnitSize)) { append(smallCaps(match.value)) }
        from = match.range.last + 1
    }
    append(text, from, text.length)
}

private val PeriodInText = Regex("(?<=\\d) ?(AM|PM|HR|MIN)\\b")
private val MeasureInText = Regex("(?<=\\d) ?(AM|PM|days?|km|mi)\\b")

/** Hours close up to their figure; a count of days or a distance keeps its space. */
private fun smallCaps(unit: String): String =
    if (unit.last().isUpperCase()) unit.trim() else unit.uppercase(Locale.US)

/** [text] with only AM or PM set small, for rows where measures stay at full size. */
internal fun withSmallPeriod(text: String): AnnotatedString = annotate(splitUnit(text, periodOnly = true))
