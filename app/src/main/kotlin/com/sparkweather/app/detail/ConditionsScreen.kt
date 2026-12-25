package com.sparkweather.app.detail

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.core.model.DetailDay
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
    val fill = shownRange?.let {
        // The line's own colours at each height, dimmed onto the sheet
        ChartFill(IntArray(9) { withAlpha(color(axis.max + (axis.min - axis.max) * it / 8f), 0x73) }, absolute = true)
    }

    val lines = if (feelsLike) {
        listOf(
            ChartLine(actual, solid(0xFF3F3F44), tracked = false),
            ChartLine(feels, color)
        )
    } else {
        listOf(ChartLine(actual, color, fill = fill))
    }
    val markers = listOfNotNull(
        indexOfMin(shown, count)?.let {
            ChartMarker(it.toFloat(), shown[it], strings.get(R.string.chart_marker_low), color = color(shown[it]))
        },
        indexOfMax(shown, count)?.let {
            ChartMarker(it.toFloat(), shown[it], strings.get(R.string.chart_marker_high), color = color(shown[it]))
        }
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
            caption = if (feelsLike) {
                strings.get(R.string.conditions_actual_caption, units.temp(current.tempC))
            } else {
                strings.get(R.string.conditions_high_low_caption, temp(high), temp(low))
            },
            icon = current.icon
        )
    } else {
        Headline(
            value = temp(high),
            secondary = temp(low),
            caption = if (feelsLike) strings.get(R.string.conditions_feels_like_caption) else units.tempName,
            icon = day.hours.getOrNull(count / 2)?.icon
        )
    }

    return HourlyPage(
        headline = headline,
        scrubbed = { at ->
            Headline(
                value = temp(curveAt(shown, at).takeIf { !it.isNaN() }),
                caption = if (feelsLike) {
                    strings.get(R.string.conditions_actual_caption, temp(curveAt(actual, at).takeIf { !it.isNaN() }))
                } else {
                    ""
                },
                time = timeAt(day, at)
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
            axisWidth = 34.dp,
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = strings.get(R.string.conditions_empty).takeIf { shownRange == null }
    )
}

@Composable
internal fun ConditionsSections(ctx: SheetContext, day: DetailDay, slide: DaySlide) {
    ChanceOfPrecipitationSection(ctx, day, slide)
    PrecipitationTotalsSection(ctx, day)
    TextSection(
        stringResource(if (day.dayOffset == 0) R.string.detail_section_forecast else R.string.detail_section_daily_summary),
        ctx.summaries.temperature(day, ctx.current(day), ctx.data.next24h(ctx.nowSec).take(12))
    )
    if (day.dayOffset == 0) {
        val yesterday = ctx.yesterday
        RangeComparisonSection(
            sentence = ctx.summaries.comparison(ComparisonMetric.TEMPERATURE, day.high(), yesterday?.high(), 1.5f),
            today = day.tempRange(),
            yesterday = yesterday?.tempRange(),
            units = ctx.units,
            now = ctx.current(day)?.tempC
        )
    }
    TextSection(
        stringResource(R.string.about_feels_like_title),
        stringResource(R.string.about_feels_like_body)
    )
    OptionsSection(ctx.menus, ctx.pickers.temperature(), ctx.pickers.precipitation())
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
    -20f to 0xFF5C86F0.toInt(),
    -9f to 0xFF40A4F8.toInt(),
    -5.5f to 0xFF47B2FA.toInt(),
    -3f to 0xFF50BEFA.toInt(),
    1f to 0xFF5CCDED.toInt(),
    5f to 0xFF61D0E3.toInt(),
    8.5f to 0xFF64D8CF.toInt(),
    14.5f to 0xFFBBD481.toInt(),
    16f to 0xFFD8D063.toInt(),
    18f to 0xFFEDCB34.toInt(),
    20f to 0xFFF5B609.toInt(),
    22f to 0xFFF69B0C.toInt(),
    28f to 0xFFF67A22.toInt(),
    33f to 0xFFEE4A34.toInt(),
    40f to 0xFFD5203A.toInt()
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
