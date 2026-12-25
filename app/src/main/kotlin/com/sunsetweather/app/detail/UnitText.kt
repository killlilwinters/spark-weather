package com.sunsetweather.app.detail

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em

/** A unit is set this much smaller than its number. */
private val UnitSize = 0.68.em

private val Period = Regex("(?<=\\d) ?(AM|PM)$")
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
    if (parts.second.isNotEmpty()) withStyle(SpanStyle(fontSize = UnitSize)) { append(parts.second) }
}

/** [text] with its measuring unit, AM or PM set small. */
internal fun withSmallUnit(text: String): AnnotatedString = annotate(splitUnit(text))

/** [text] with only AM or PM set small, for rows where measures stay at full size. */
internal fun withSmallPeriod(text: String): AnnotatedString = annotate(splitUnit(text, periodOnly = true))
