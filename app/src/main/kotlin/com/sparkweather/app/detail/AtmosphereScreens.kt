package com.sparkweather.app.detail

import com.sparkweather.core.model.PressureUnit
import com.sparkweather.core.model.HourPoint
import com.sparkweather.core.designsystem.PixelWeatherPalette
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import com.sparkweather.core.model.DetailDay
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Green to purple, the colours running into each other between the levels. */
internal fun uvColor(value: Float): Int {
    val stops = UvStops
    for (i in 1 until stops.size) {
        val (at, color) = stops[i]
        if (value <= at) {
            val (from, previous) = stops[i - 1]
            return mixArgb(previous, color, (value - from) / (at - from))
        }
    }
    return stops.last().second
}

private val UvStops = listOf(
    0f to 0xFF38E452.toInt(),
    1f to 0xFF8ADE48.toInt(),
    3f to 0xFFF2D83E.toInt(),
    6f to 0xFFFF9640.toInt(),
    8f to 0xFFF0506A.toInt(),
    11f to 0xFFB56BFF.toInt()
)

internal fun SheetContext.uvPage(day: DetailDay): HourlyPage {
    // The index is a whole number, and drawn as one
    val values = series(day) { hour -> hour.uvIndex?.roundToInt()?.toFloat() }
    val range = finiteRange(values)
    val top = maxOf(11f, ceil(range?.second ?: 0f))
    val current = current(day)
    val shown = current?.uvIndex ?: day.hours.span { it.uvIndex }?.max?.value
    val peak = indexOfMax(values, day.hours.size)

    fun headline(value: Float?, caption: String, time: String? = null) = Headline(
        value = value?.roundToInt()?.toString() ?: NO_VALUE,
        secondary = value?.let { uvCategory(it.roundToInt()) },
        caption = caption,
        secondaryIsLevel = true,
        time = time
    )

    return HourlyPage(
        headline = headline(shown, "World Health Organization UVI"),
        scrubbed = { at -> headline(curveAt(values, at).takeIf { !it.isNaN() }, "", timeAt(day, at)) },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = top,
            lines = listOf(
                ChartLine(
                    values, ::uvColor,
                    fill = range?.let { (_, high) ->
                        ChartFill(intArrayOf(withAlpha(uvColor(high), 0x73), withAlpha(uvColor(0f), 0x73)))
                    }
                )
            ),
            yTicks = (0..top.toInt()).map { ChartTick(it.toFloat(), "$it") },
            levels = listOf(
                ChartTick(11f, "Extreme"), ChartTick(8f, "Very High"), ChartTick(6f, "High"),
                ChartTick(3f, "Moderate"), ChartTick(1f, "Low")
            ),
            xTicks = xTicks(day),
            top = ChartTop.Labels(everySecond(day) { it.uvIndex?.roundToInt()?.toString() }),
            // Today is marked where it stands now instead
            markers = listOfNotNull(
                peak?.takeIf { current == null && values[it] >= 1f }?.let {
                    ChartMarker(it.toFloat(), values[it], values[it].roundToInt().toString(), color = uvColor(values[it]))
                }
            ),
            axisWidth = 28.dp,
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = "No UV data for this day".takeIf { range == null }
    )
}

@Composable
internal fun UvSections(ctx: SheetContext, day: DetailDay, scrub: ScrubState) {
    Column(Modifier.padding(horizontal = SheetMargin + 4.dp)) {
        val isToday = day.dayOffset == 0
        Text(
            withSmallPeriods(
                when {
                    scrub.isActive -> "${if (isToday) "Today" else shortDate(day.date)}, ${ctx.timeAt(day, scrub.position)}"
                    isToday -> "Now, ${ctx.summaries.time(ctx.nowSec)}"
                    else -> shortDate(day.date, withYear = true)
                }
            ),
            style = SheetText.row,
            modifier = Modifier.padding(top = 10.dp, bottom = 8.dp)
        )
        Text(withSmallPeriods(ctx.summaries.uv(day)), style = SheetText.body.copy(color = PixelWeatherPalette.TextPrimary))
        Spacer(Modifier.height(18.dp))
        PixelDivider()
    }
    if (day.dayOffset == 0) {
        val today = day.hours.span { it.uvIndex }?.max?.value
        val yesterday = ctx.yesterday?.hours?.span { it.uvIndex }?.max?.value
        ComparisonSection(
            sentence = ctx.summaries.comparison("The peak UV index", today, yesterday, 1f),
            today = today,
            yesterday = yesterday,
            format = { it?.roundToInt()?.toString() ?: NO_VALUE }
        )
    }
    TextSection(
        "About the UV Index",
        "The UV index rates how strong the sun's ultraviolet radiation is, on a scale set by the " +
            "World Health Organization. The higher it is, the sooner unprotected skin burns. From 3 " +
            "upwards, look for shade around midday and use sunscreen, a hat and covering clothes."
    )
}

internal fun SheetContext.humidityPage(day: DetailDay): HourlyPage {
    val values = series(day) { it.humidityPct?.toFloat() }
    val current = current(day)
    val mean = day.hours.meanOf { it.humidityPct?.toFloat() }
    val dew = series(day) { hour -> hour.dewPointC?.let(units::tempValue) }

    val headline = if (current?.humidityPct != null) {
        Headline(value = "${current.humidityPct}%", caption = "Dew point: ${units.temp(current.dewPointC)}")
    } else {
        Headline(
            value = mean?.let { "${it.roundToInt()}%" } ?: NO_VALUE,
            caption = "Average"
        )
    }

    // Four labels along the top: the average of each quarter of the day
    val quarters = MutableList<String?>(day.hours.size) { null }
    day.hours.chunked(6).forEachIndexed { quarter, hours ->
        val middle = quarter * 6 + hours.size / 2
        hours.meanOf { it.humidityPct?.toFloat() }?.let {
            if (middle < quarters.size) quarters[middle] = "${it.roundToInt()}%"
        }
    }

    return HourlyPage(
        headline = headline,
        scrubbed = { at ->
            val value = curveAt(values, at)
            val dewPoint = curveAt(dew, at)
            Headline(
                value = if (value.isNaN()) NO_VALUE else "${value.roundToInt()}%",
                caption = "Dew point: ${if (dewPoint.isNaN()) NO_VALUE else "${dewPoint.roundToInt()}°"}",
                time = timeAt(day, at)
            )
        },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = 100f,
            lines = listOf(
                ChartLine(
                    values, ::humidityColor, fill = ChartFill(HumidityFill, absolute = true)
                )
            ),
            yTicks = (0..5).map { ChartTick(it * 20f, "${it * 20}%") },
            xTicks = xTicks(day),
            top = ChartTop.Labels(quarters),
            axisWidth = PercentAxisWidth,
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = "No humidity data for this day".takeIf { mean == null }
    )
}

@Composable
internal fun HumiditySections(ctx: SheetContext, day: DetailDay) {
    TextSection("Daily Summary", ctx.summaries.humidity(day))
    if (day.dayOffset == 0) {
        val today = day.hours.meanOf { it.humidityPct?.toFloat() }
        val yesterday = ctx.yesterday?.hours?.meanOf { it.humidityPct?.toFloat() }
        ComparisonSection(
            sentence = ctx.summaries.comparison("The average humidity", today, yesterday, 3f),
            today = today,
            yesterday = yesterday,
            format = { value -> value?.let { "${it.roundToInt()}%" } ?: NO_VALUE }
        )
    }
    TextSection(
        "About Relative Humidity",
        "Relative humidity is how much water vapour the air holds compared with the most it could " +
            "hold at that temperature. Warm air can hold more. Near 100%, dew or fog is likely."
    )
    TextSection(
        "About Dew Point",
        "The dew point is the temperature the air would have to cool to before water condenses out " +
            "of it. The higher it is, the muggier it feels; below about 10 degrees Celsius the air " +
            "feels dry."
    )
}

/** Violet for damp air through blue to teal for dry. */
private fun humidityColor(percent: Float): Int = when {
    percent >= 88f -> mixArgb(0xFF7865F5.toInt(), 0xFFAA45EC.toInt(), (percent - 88f) / 9f)
    percent >= 60f -> mixArgb(0xFF3A8FE0.toInt(), 0xFF7865F5.toInt(), (percent - 60f) / 28f)
    else -> mixArgb(0xFF35C28A.toInt(), 0xFF3A8FE0.toInt(), percent / 60f)
}

/** What each tenth of humidity looks like under the line, from a hundred percent down. */
private val HumidityFill = intArrayOf(
    0xFF5A3590.toInt(), 0xFF4B3B86.toInt(), 0xFF2C497F.toInt(), 0xFF16537E.toInt(), 0xFF1E5981.toInt(),
    0xFF21607F.toInt(), 0xFF24667F.toInt(), 0xFF2A6D7F.toInt(), 0xFF297270.toInt(), 0xFF277353.toInt(),
    0xFF28743A.toInt()
)

internal fun SheetContext.visibilityPage(day: DetailDay): HourlyPage {
    val values = series(day) { hour -> hour.visibilityKm?.let(units::distanceValue) }
    val range = finiteRange(values)
    // One scale for the week
    val farthest = rangeOverDays { hour -> hour.visibilityKm?.let(units::distanceValue) }?.second
    val axis = niceAxis(0f, (farthest ?: 10f) * 1.15f, count = 9, minStep = 1f)
    val span = day.hours.span { it.visibilityKm }
    val current = current(day)

    val nowKm = current?.visibilityKm
    val headline = when {
        nowKm != null -> Headline(
            value = units.distanceText(nowKm),
            caption = visibilityWord(nowKm).titled()
        )
        span != null -> Headline(
            value = "${units.distanceNumber(span.min.value)} to ${units.distanceText(span.max.value)}",
            caption = if (visibilityWord(span.min.value) == visibilityWord(span.max.value)) {
                visibilityWord(span.min.value).titled()
            } else {
                "${visibilityWord(span.min.value).titled()} to ${visibilityWord(span.max.value).titled()}"
            }
        )
        else -> Headline(value = NO_VALUE, caption = "")
    }

    return HourlyPage(
        headline = headline,
        scrubbed = { at ->
            val shown = curveAt(values, at)
            val km = day.hours.getOrNull(at.toInt())?.visibilityKm
            Headline(
                value = if (shown.isNaN()) NO_VALUE else "${shown.roundToInt()} ${units.distance.label}",
                caption = km?.let { visibilityWord(it).titled() }.orEmpty(),
                time = timeAt(day, at)
            )
        },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = axis.max,
            lines = listOf(
                ChartLine(
                    values, solid(0xFFFFFFFF),
                    fill = ChartFill(
                        intArrayOf(
                            0xFF27272A.toInt(), 0xFF2A2A2D.toInt(), 0xFF313134.toInt(), 0xFF48484B.toInt(),
                            0xFF626265.toInt()
                        )
                    )
                )
            ),
            yTicks = axis.ticks { if (it == 0f) "0 ${units.distance.label}" else "${it.roundToInt()}" },
            axisWidth = 44.dp,
            xTicks = xTicks(day),
            top = ChartTop.Labels(everySecond(day) { hour -> hour.visibilityKm?.let { units.distanceValue(it).roundToInt().toString() } }),
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = "No visibility data for this day".takeIf { range == null }
    )
}

@Composable
internal fun VisibilitySections(ctx: SheetContext, day: DetailDay) {
    TextSection("Daily Summary", ctx.summaries.visibility(day))
    if (day.dayOffset == 0) {
        val today = day.hours.span { it.visibilityKm }?.max?.value
        val yesterday = ctx.yesterday?.hours?.span { it.visibilityKm }?.max?.value
        ComparisonSection(
            sentence = ctx.summaries.comparison("Visibility", today, yesterday, 2f, more = "greater"),
            today = today,
            yesterday = yesterday,
            format = ctx.units::distanceText
        )
    }
    TextSection(
        "About Visibility",
        "Visibility is how far away you can still make out a large object. It drops with fog, rain, " +
            "snow, smoke and haze, and says nothing about how dark it is. Ten kilometres or more " +
            "counts as a clear view."
    )
    OptionsSection(ctx.openMenu, ctx.pickers.distance())
}

internal fun SheetContext.pressurePage(day: DetailDay): HourlyPage {
    val values = series(day) { hour -> hour.pressureHpa?.let(units::pressureValue) }
    val range = finiteRange(values)
    // One scale for the week
    val week = rangeOverDays { hour -> hour.pressureHpa?.let(units::pressureValue) }
    val axis = niceAxis(
        week?.first ?: units.pressureValue(1008f),
        week?.second ?: units.pressureValue(1018f),
        count = 6,
        minStep = units.pressureValue(1f)
    )
    val tickLabel: (Float) -> String = {
        if (axis.step < 1f) String.format(Locale.US, "%.1f", it) else grouped(it.roundToInt())
    }
    val current = current(day)
    val currentIndex = day.hours.indexOfFirst { it.epochSec == current?.epochSec }
    val mean = day.hours.meanOf { it.pressureHpa }

    val headline = if (current?.pressureHpa != null) {
        Headline(
            value = units.pressureText(current.pressureHpa),
            caption = pressureTrend(day.hours, currentIndex)?.let { it.name.lowercase(Locale.US).capitalised() } ?: ""
        )
    } else {
        Headline(value = units.pressureText(mean), caption = "Average")
    }

    return HourlyPage(
        headline = headline,
        scrubbed = { at ->
            val shown = curveAt(values, at)
            Headline(
                value = when {
                    shown.isNaN() -> NO_VALUE
                    units.pressure == PressureUnit.INHG -> "${UnitFormat.decimals(shown, 2)} ${units.pressure.label}"
                    else -> "${grouped(shown.roundToInt())} ${units.pressure.label}"
                },
                caption = "",
                time = timeAt(day, at)
            )
        },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            // The scale has no floor, so it runs on past its first and last figure
            min = axis.min - axis.step * 0.5f,
            max = axis.max + axis.step * 0.5f,
            lines = listOf(
                ChartLine(
                    values, solid(0xFFC813E8),
                    fill = ChartFill(intArrayOf(0xFF4A1954.toInt(), 0xFF411A49.toInt()))
                )
            ),
            yTicks = axis.ticks(tickLabel),
            axisWidth = 48.dp,
            xTicks = xTicks(day),
            top = ChartTop.Trends(List(day.hours.size) { pressureTrend(day.hours, it) }),
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = "No pressure data for this day".takeIf { range == null }
    )
}

@Composable
internal fun PressureSections(ctx: SheetContext, day: DetailDay) {
    TextSection("Daily Summary", ctx.summaries.pressure(day, ctx.current(day)))
    TextSection(
        "About Pressure",
        "Air pressure is the weight of the atmosphere above you, reduced to sea level so places can " +
            "be compared. A quick fall often comes before wind and rain; a steady rise usually " +
            "means calmer, drier weather."
    )
    OptionsSection(ctx.openMenu, ctx.pickers.pressure())
}

private fun everySecond(day: DetailDay, label: (com.sparkweather.core.model.HourPoint) -> String?): List<String?> =
    List(day.hours.size) { if (it % 2 == 1) label(day.hours[it]) else null }

/** "Fairly Clear". */
private fun String.titled(): String = split(" ").joinToString(" ") { it.capitalised() }

internal fun String.capitalised(): String = replaceFirstChar { it.uppercase(Locale.US) }
