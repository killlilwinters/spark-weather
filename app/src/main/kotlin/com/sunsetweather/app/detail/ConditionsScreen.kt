package com.sunsetweather.app.detail

import androidx.compose.runtime.Composable
import com.sunsetweather.core.model.DetailDay
import kotlin.math.roundToInt

/** Temperature, actual or felt, over one day. */
internal fun SheetContext.conditionsPage(day: DetailDay, feelsLike: Boolean): HourlyPage {
    val actual = series(day) { hour -> hour.tempC?.let(units::tempValue) }
    val feels = series(day) { hour -> hour.feelsLikeC?.let(units::tempValue) }
    val shown = if (feelsLike) feels else actual
    val count = day.hours.size

    val range = temperatureRange
    val axis = temperatureAxis(range?.first ?: 0f, range?.second ?: 10f, units.useFahrenheit)
    val color: (Float) -> Int = { value ->
        temperatureColor(if (units.useFahrenheit) (value - 32f) * 5f / 9f else value)
    }
    val shownRange = finiteRange(shown)
    val fill = shownRange?.let { (low, high) ->
        ChartFill(intArrayOf(withAlpha(color(high), 0xA8), withAlpha(color(low), 0x30)))
    }

    val lines = if (feelsLike) {
        listOf(
            ChartLine(actual, solid(0x66C4CEDB), tracked = true),
            ChartLine(feels, color)
        )
    } else {
        listOf(ChartLine(actual, color, fill = fill))
    }
    val markers = listOfNotNull(
        indexOfMin(shown, count)?.let { ChartMarker(it.toFloat(), shown[it], "L", color = color(shown[it])) },
        indexOfMax(shown, count)?.let { ChartMarker(it.toFloat(), shown[it], "H", color = color(shown[it])) }
    )

    fun temp(value: Float?) = value?.let { "${it.roundToInt()}°" } ?: NO_VALUE
    val high = indexOfMax(shown, count)?.let { shown[it] }
    val low = indexOfMin(shown, count)?.let { shown[it] }
    val current = current(day)
    val currentValue = if (feelsLike) current?.feelsLikeC else current?.tempC

    // Today leads with the temperature now; other days with the day's range
    val headline = if (current != null) {
        Headline(
            value = units.temp(currentValue),
            caption = if (feelsLike) "Actual: ${units.temp(current.tempC)}" else "H:${temp(high)} L:${temp(low)}",
            icon = current.icon
        )
    } else {
        Headline(
            value = temp(high),
            secondary = temp(low),
            caption = if (feelsLike) "Feels Like" else units.tempName,
            icon = day.hours.getOrNull(count / 2)?.icon
        )
    }

    return HourlyPage(
        headline = headline,
        scrubbed = { i ->
            val hour = day.hours.getOrNull(i)
            val other = if (feelsLike) "Actual ${units.temp(hour?.tempC)}" else "Feels ${units.temp(hour?.feelsLikeC)}"
            Headline(
                value = units.temp(if (feelsLike) hour?.feelsLikeC else hour?.tempC),
                caption = "${timeAt(day, i)} · $other",
                icon = hour?.icon
            )
        },
        chart = ChartSpec(
            slots = count.coerceAtLeast(1),
            min = axis.min,
            max = axis.max,
            lines = lines,
            yTicks = axis.ticks { "${it.roundToInt()}°" },
            xTicks = xTicks(day),
            top = ChartTop.Icons(day.hours.map { it.icon }),
            markers = markers,
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = "No temperature data for this day".takeIf { shownRange == null }
    )
}

@Composable
internal fun ConditionsSections(ctx: SheetContext, day: DetailDay) {
    ChanceOfPrecipitationSection(ctx, day)
    PrecipitationTotalsSection(ctx, day)
    TextSection(
        if (day.dayOffset == 0) "Forecast" else "Daily Summary",
        ctx.summaries.temperature(day, ctx.current(day))
    )
    if (day.dayOffset == 0) {
        val yesterday = ctx.yesterday
        RangeComparisonSection(
            sentence = ctx.summaries.comparison("The high temperature", day.high(), yesterday?.high(), 1.5f),
            today = day.tempRange(),
            yesterday = yesterday?.tempRange(),
            units = ctx.units,
            now = ctx.current(day)?.tempC
        )
    }
    TextSection(
        "About Feels Like",
        "Feels Like is an estimate of how warm or cold the air is on your skin. Wind carries heat away " +
            "and makes it colder; humidity slows sweat from drying and direct sun adds warmth."
    )
    OptionsSection(ctx.openMenu, ctx.pickers.temperature(), ctx.pickers.precipitation())
}

internal fun DetailDay.high(): Float? = highC ?: hours.span { it.tempC }?.max?.value

internal fun DetailDay.low(): Float? = lowC ?: hours.span { it.tempC }?.min?.value

private fun DetailDay.tempRange(): Pair<Float, Float>? {
    val low = low() ?: return null
    val high = high() ?: return null
    return low to high
}

/** Cold to hot, matching the colours of the temperature bars on the main screen. */
internal fun temperatureColor(celsius: Float): Int {
    val stops = TemperatureStops
    if (celsius <= stops.first().first) return stops.first().second
    for (i in 1 until stops.size) {
        val (at, color) = stops[i]
        if (celsius <= at) {
            val (from, previous) = stops[i - 1]
            return mixArgb(previous, color, (celsius - from) / (at - from))
        }
    }
    return stops.last().second
}

private val TemperatureStops = listOf(
    -20f to 0xFF8E9BFF.toInt(),
    -5f to 0xFF5AB8FF.toInt(),
    5f to 0xFF5FD7F0.toInt(),
    12f to 0xFF6FE0B4.toInt(),
    18f to 0xFFC8E46A.toInt(),
    24f to 0xFFFFCE54.toInt(),
    30f to 0xFFFF9145.toInt(),
    38f to 0xFFF25560.toInt()
)

internal fun mixArgb(a: Int, b: Int, t: Float): Int {
    fun channel(shift: Int): Int {
        val from = (a ushr shift) and 0xFF
        val to = (b ushr shift) and 0xFF
        return (from + (to - from) * t.coerceIn(0f, 1f)).roundToInt()
    }
    return (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

internal fun withAlpha(argb: Int, alpha: Int): Int = (argb and 0xFFFFFF) or (alpha shl 24)
