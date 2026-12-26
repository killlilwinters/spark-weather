package com.sparkweather.app.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import com.sparkweather.app.AppStrings
import com.sparkweather.app.R
import com.sparkweather.app.rememberAppStrings
import java.util.Locale

/** A unit is set this much smaller than its number. */
private val UnitSize = 0.78.em

/** The gap before it is a sliver beside this font's own space, which is as wide as a digit. */
private val UnitGap = 0.3.em

/** A speed's unit is as large as its number, and so stands a little further off. */
private val SpeedGap = 0.5.em

private val Period = Regex("(?<=\\d) ?(AM|PM)$")

/**
 * Unit-splitting patterns built from the active locale's string resources, so any language's unit
 * names get the same small-unit and small-caps typography without hard-coding them in Kotlin.
 */
internal class UnitTextRules(
    val locale: Locale,
    speedUnits: List<String>,
    measureUnits: List<String>,
    durationUnits: List<String>,
    dayWords: List<String>
) {
    private val speedUnit: Regex = Regex("(?<=\\d) (${alternation(speedUnits)})$")
    private val measureUnit: Regex = Regex("(?<=\\d)(%| (${alternation(measureUnits)})| ?(AM|PM))$")
    private val periodInText: Regex = unitInText(durationUnits)
    private val measureInText: Regex = unitInText(dayWords + measureUnits)

    /**
     * Splits a figure from the unit set small after it, or returns the whole text and an empty unit.
     * Speeds keep their unit at full size. AM and PM close up to the time.
     */
    fun splitUnit(text: String, periodOnly: Boolean = false): Pair<String, String> {
        val match = (if (periodOnly) Period else measureUnit).find(text) ?: return text to ""
        val unit = match.value
        return text.substring(0, match.range.first) to if (unit.endsWith("M")) unit.trim() else unit
    }

    /** [text] with its measuring unit, AM or PM set small. A speed only closes up to its unit. */
    fun withSmallUnit(text: String): AnnotatedString {
        val speed = speedUnit.find(text) ?: return annotate(splitUnit(text))
        return buildAnnotatedString {
            append(text, 0, speed.range.first)
            withStyle(SpanStyle(fontSize = SpeedGap)) { append(' ') }
            append(speed.value.trim())
        }
    }

    /** A sentence with every AM and PM, and the units of a duration, set small. */
    fun withSmallPeriods(text: String): AnnotatedString = withSmallCaps(text, periodInText)

    /** The same for a figure standing alone in the Moon sheet, whose days and distances are small capitals too. */
    fun withSmallMeasure(text: String): AnnotatedString = withSmallCaps(text, measureInText)

    private fun withSmallCaps(text: String, units: Regex): AnnotatedString = buildAnnotatedString {
        var from = 0
        for (match in units.findAll(text)) {
            append(text, from, match.range.first)
            withStyle(SpanStyle(fontSize = UnitSize)) { append(smallCaps(match.value)) }
            from = match.range.last + 1
        }
        append(text, from, text.length)
    }

    /** Hours close up to their figure; a count of days or a distance keeps its space. */
    private fun smallCaps(unit: String): String =
        if (unit.last().isUpperCase()) unit.trim() else unit.uppercase(locale)

    companion object {
        /** Chinese, Japanese and Korean put the next word right after AM and PM. */
        private fun unitInText(units: List<String>) =
            Regex("(?<=\\d) ?(?:(?:AM|PM)(?![A-Za-z0-9])|(?:${alternation(units)})(?![\\p{L}\\p{N}]))")

        private fun alternation(tokens: List<String>): String = tokens
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedByDescending { it.length }
            .joinToString("|") { Regex.escape(it) }

        fun from(strings: AppStrings): UnitTextRules {
            val speedUnits = listOf(
                strings.get(R.string.unit_ms),
                strings.get(R.string.unit_kmh),
                strings.get(R.string.unit_mph)
            )
            val measureUnits = listOf(
                strings.get(R.string.unit_mmhg),
                strings.get(R.string.unit_inhg),
                strings.get(R.string.unit_mbar),
                strings.get(R.string.unit_hpa),
                strings.get(R.string.unit_mm),
                strings.get(R.string.unit_cm),
                strings.get(R.string.unit_km),
                strings.get(R.string.unit_mi),
                strings.get(R.string.unit_in),
                strings.get(R.string.unit_m),
                strings.get(R.string.unit_ft)
            )
            val durationUnits = listOf(
                strings.get(R.string.unit_hr_short),
                strings.get(R.string.unit_min_short)
            )
            val dayWords = listOf(1, 2, 5, 0)
                .map { n -> strings.plural(R.plurals.days_count, n, n).removePrefix("$n").trim() }
                .filter { it.isNotEmpty() }
            return UnitTextRules(
                locale = strings.locale,
                speedUnits = speedUnits,
                measureUnits = measureUnits,
                durationUnits = durationUnits,
                dayWords = dayWords
            )
        }
    }
}

private fun annotate(parts: Pair<String, String>): AnnotatedString = buildAnnotatedString {
    append(parts.first)
    val unit = parts.second.trimStart()
    if (unit.length < parts.second.length) withStyle(SpanStyle(fontSize = UnitGap)) { append(' ') }
    if (unit.isNotEmpty()) withStyle(SpanStyle(fontSize = UnitSize)) { append(unit) }
}

/** [text] with only AM or PM set small, for rows where measures stay at full size. */
internal fun withSmallPeriod(text: String): AnnotatedString {
    val match = Period.find(text) ?: return AnnotatedString(text)
    return annotate(text.substring(0, match.range.first) to match.value.trim())
}

@Composable
internal fun rememberUnitTextRules(): UnitTextRules {
    val strings = rememberAppStrings()
    return remember(strings) { UnitTextRules.from(strings) }
}
