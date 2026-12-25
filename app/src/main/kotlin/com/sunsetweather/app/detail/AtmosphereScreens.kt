package com.sunsetweather.app.detail

import androidx.compose.runtime.Composable
import com.sunsetweather.core.model.DetailDay
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

internal fun uvColor(value: Float): Int = when {
    value < 2.5f -> 0xFF45E06A.toInt()
    value < 5.5f -> 0xFFFFD84A.toInt()
    value < 7.5f -> 0xFFFF9640.toInt()
    value < 10.5f -> 0xFFF0506A.toInt()
    else -> 0xFFB56BFF.toInt()
}

internal fun SheetContext.uvPage(day: DetailDay): HourlyPage {
    val values = series(day) { it.uvIndex }
    val range = finiteRange(values)
    val top = maxOf(11f, ceil(range?.second ?: 0f))
    val current = current(day)
    val shown = current?.uvIndex ?: day.hours.span { it.uvIndex }?.max?.value
    val peak = indexOfMax(values, day.hours.size)

    fun headline(value: Float?, caption: String) = Headline(
        value = value?.roundToInt()?.toString() ?: NO_VALUE,
        secondary = value?.let { uvCategory(it.roundToInt()) },
        caption = caption
    )

    return HourlyPage(
        headline = headline(shown, if (current != null) "Now, WHO UV index" else "Peak, WHO UV index"),
        scrubbed = { i -> headline(day.hours.getOrNull(i)?.uvIndex, timeAt(day, i)) },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = top,
            lines = listOf(
                ChartLine(
                    values, ::uvColor, thickness = 3,
                    fill = range?.let { (_, high) ->
                        ChartFill(intArrayOf(withAlpha(uvColor(high), 0xB0), 0x3845E06A))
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
            markers = listOfNotNull(
                peak?.takeIf { values[it] >= 0.5f }
                    ?.let { ChartMarker(it.toFloat(), values[it], values[it].roundToInt().toString()) }
            ),
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = "No UV data for this day".takeIf { range == null }
    )
}

@Composable
internal fun UvSections(ctx: SheetContext, day: DetailDay) {
    TextSection("Daily Summary", ctx.summaries.uv(day))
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
    val dew = day.hours.span { it.dewPointC }

    val headline = if (current?.humidityPct != null) {
        Headline(value = "${current.humidityPct}%", caption = "Dew point: ${units.temp(current.dewPointC)}")
    } else {
        Headline(
            value = mean?.let { "${it.roundToInt()}%" } ?: NO_VALUE,
            secondary = "average",
            caption = "Dew point: ${units.temp(dew?.min?.value)} to ${units.temp(dew?.max?.value)}"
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
        scrubbed = { i ->
            val hour = day.hours.getOrNull(i)
            Headline(
                value = hour?.humidityPct?.let { "$it%" } ?: NO_VALUE,
                caption = "${timeAt(day, i)} · Dew point ${units.temp(hour?.dewPointC)}"
            )
        },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = 100f,
            lines = listOf(
                ChartLine(
                    values, solid(0xFF9B6BFF), thickness = 3,
                    fill = ChartFill(
                        intArrayOf(0xB08A4FD8.toInt(), 0xB01F5F96.toInt(), 0xA02C7C8E.toInt(), 0x982E7D45.toInt())
                    )
                )
            ),
            yTicks = (0..5).map { ChartTick(it * 20f, "${it * 20}%") },
            xTicks = xTicks(day),
            top = ChartTop.Labels(quarters),
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = "No humidity data for this day".takeIf { mean == null }
    )
}

@Composable
internal fun HumiditySections(ctx: SheetContext, day: DetailDay) {
    TextSection("Daily Summary", ctx.summaries.humidity(day, ctx.current(day)))
    if (day.dayOffset == 0) {
        val today = day.hours.meanOf { it.humidityPct?.toFloat() }
        val yesterday = ctx.yesterday?.hours?.meanOf { it.humidityPct?.toFloat() }
        ComparisonSection(
            sentence = ctx.summaries.comparison("Average humidity", today, yesterday, 3f),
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
    OptionsSection(ctx.openMenu, ctx.pickers.temperature())
}

internal fun SheetContext.visibilityPage(day: DetailDay): HourlyPage {
    val values = series(day) { hour -> hour.visibilityKm?.let(units::distanceValue) }
    val range = finiteRange(values)
    val axis = niceAxis(0f, (range?.second ?: 10f) * 1.2f, count = 6, minStep = 2f)
    val span = day.hours.span { it.visibilityKm }
    val current = current(day)

    val nowKm = current?.visibilityKm
    val headline = when {
        nowKm != null -> Headline(
            value = units.distanceText(nowKm),
            caption = visibilityWord(nowKm).capitalised()
        )
        span != null -> Headline(
            value = "${units.distanceNumber(span.min.value)} to ${units.distanceText(span.max.value)}",
            caption = if (visibilityWord(span.min.value) == visibilityWord(span.max.value)) {
                visibilityWord(span.min.value).capitalised()
            } else {
                "${visibilityWord(span.min.value).capitalised()} to ${visibilityWord(span.max.value)}"
            }
        )
        else -> Headline(value = NO_VALUE, caption = "")
    }

    return HourlyPage(
        headline = headline,
        scrubbed = { i ->
            val km = day.hours.getOrNull(i)?.visibilityKm
            Headline(
                value = units.distanceText(km),
                caption = timeAt(day, i) + (km?.let { " · ${visibilityWord(it).capitalised()}" } ?: "")
            )
        },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = axis.max,
            lines = listOf(
                ChartLine(
                    values, solid(0xFFF2F7FF), thickness = 3,
                    fill = ChartFill(intArrayOf(0x50C9D4E3, 0x90A7B4C6.toInt()))
                )
            ),
            yTicks = axis.ticks { "${it.roundToInt()}" },
            xTicks = xTicks(day),
            top = ChartTop.Labels(everySecond(day) { hour -> hour.visibilityKm?.let { units.distanceValue(it).roundToInt().toString() } }),
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = "No visibility data for this day".takeIf { range == null }
    )
}

@Composable
internal fun VisibilitySections(ctx: SheetContext, day: DetailDay) {
    TextSection("Daily Summary", ctx.summaries.visibility(day, ctx.current(day)))
    if (day.dayOffset == 0) {
        val today = day.hours.span { it.visibilityKm }?.max?.value
        val yesterday = ctx.yesterday?.hours?.span { it.visibilityKm }?.max?.value
        ComparisonSection(
            sentence = ctx.summaries.comparison("The best visibility", today, yesterday, 2f),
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
    val pad = units.pressureValue(5f)
    val axis = niceAxis(
        (range?.first ?: units.pressureValue(1008f)) - pad,
        (range?.second ?: units.pressureValue(1018f)) + pad,
        count = 6,
        minStep = units.pressureValue(1f)
    )
    val tickLabel: (Float) -> String = {
        if (axis.step < 1f) String.format(Locale.US, "%.1f", it) else it.roundToInt().toString()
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
        Headline(value = units.pressureText(mean), caption = "Average for the day")
    }

    return HourlyPage(
        headline = headline,
        scrubbed = { i ->
            val trend = pressureTrend(day.hours, i)?.let { " · ${it.name.lowercase(Locale.US).capitalised()}" } ?: ""
            Headline(
                value = units.pressureText(day.hours.getOrNull(i)?.pressureHpa),
                caption = timeAt(day, i) + trend
            )
        },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = axis.min,
            max = axis.max,
            lines = listOf(
                ChartLine(
                    values, solid(0xFFD02BEA), thickness = 3,
                    fill = ChartFill(intArrayOf(0x88A020C0.toInt(), 0x60701888))
                )
            ),
            yTicks = axis.ticks(tickLabel),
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
    if (day.dayOffset == 0) {
        val today = day.hours.meanOf { it.pressureHpa }
        val yesterday = ctx.yesterday?.hours?.meanOf { it.pressureHpa }
        ComparisonSection(
            sentence = ctx.summaries.comparison("Average pressure", today, yesterday, 2f),
            today = today,
            yesterday = yesterday,
            format = ctx.units::pressureText
        )
    }
    TextSection(
        "About Pressure",
        "Air pressure is the weight of the atmosphere above you, reduced to sea level so places can " +
            "be compared. A quick fall often comes before wind and rain; a steady rise usually " +
            "means calmer, drier weather."
    )
    OptionsSection(ctx.openMenu, ctx.pickers.pressure())
}

private fun everySecond(day: DetailDay, label: (com.sunsetweather.core.model.HourPoint) -> String?): List<String?> =
    List(day.hours.size) { if (it % 2 == 1) label(day.hours[it]) else null }

internal fun String.capitalised(): String = replaceFirstChar { it.uppercase(Locale.US) }
