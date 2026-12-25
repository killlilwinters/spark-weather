package com.pixelweather.app.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pixelweather.core.designsystem.PixelTheme
import com.pixelweather.core.designsystem.PixelWeatherPalette
import com.pixelweather.core.model.ClimateNormals
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Today against climate normals: temperature and 30-day precipitation. */
@Composable
internal fun AveragesScreen(
    normals: ClimateNormals,
    ctx: SheetContext?,
    units: UnitFormat,
    summaries: DetailSummaries,
    todayHighC: Float?,
    openMenu: (MenuSpec) -> Unit,
    pickers: UnitPickers
) {
    var tab by remember { mutableIntStateOf(0) }
    SegmentedToggle(listOf("Temperature", "Precipitation"), tab, { tab = it })
    if (tab == 0) {
        TemperatureAverages(normals, ctx, units, summaries, todayHighC)
        OptionsSection(openMenu, pickers.temperature())
    } else {
        PrecipitationAverages(normals, units, summaries)
        OptionsSection(openMenu, pickers.precipitation())
    }
}

@Composable
private fun TemperatureAverages(
    normals: ClimateNormals,
    ctx: SheetContext?,
    units: UnitFormat,
    summaries: DetailSummaries,
    todayHighC: Float?
) {
    val delta = todayHighC?.let { units.tempDelta(it - normals.avgHighC) }
    BigFigure(
        value = when {
            delta == null -> NO_VALUE
            delta == 0 -> "Right on average"
            else -> "${if (delta > 0) "+" else "−"}${abs(delta)}° ${if (delta > 0) "above" else "below"} average"
        },
        caption = "Average high: ${units.temp(normals.avgHighC)}"
    )

    // Today's forecast hours over the usual spread for the same hours
    val today = ctx?.data?.day(0)
    val scrub = remember { ScrubState() }
    val spec = remember(normals, today, units, ctx?.nowSec, ctx?.is24Hour) {
        val slots = today?.hours?.size ?: 24
        val hourly = normals.hourlyP10C.size == 24 && normals.hourlyP90C.size == 24
        fun normal(values: List<Float>, flat: Float) = FloatArray(slots + 1) { i ->
            val hour = today?.hours?.getOrNull(i)?.let { h -> ctx?.let { h.localHour(it.zone) } } ?: i
            units.tempValue(if (hourly) values[hour % 24] else flat)
        }
        val low = normal(normals.hourlyP10C, normals.normalLowC)
        val high = normal(normals.hourlyP90C, normals.normalHighC)
        val line = if (ctx != null && today != null) {
            ctx.series(today) { h -> h.tempC?.let(units::tempValue) }
        } else {
            FloatArray(slots + 1) { Float.NaN }
        }
        val range = finiteRange(low, high, line)
        val axis = niceAxis(range?.first ?: 0f, range?.second ?: 10f, count = 7)
        val peak = indexOfMax(line, slots)
        ChartSpec(
            slots = slots,
            min = axis.min,
            max = axis.max,
            band = ChartBand(low, high, ChartFill(intArrayOf(0xB03B7C99.toInt(), 0xD01F4E82.toInt()))),
            lines = listOf(ChartLine(line, solid(0xFF62D0F0), thickness = 3)),
            yTicks = axis.ticks { "${it.roundToInt()}°" },
            xTicks = if (ctx != null && today != null) ctx.xTicks(today) else emptyList(),
            markers = listOfNotNull(peak?.let { ChartMarker(it.toFloat(), line[it], "H") }),
            now = today?.nowPosition(ctx?.nowSec ?: 0L)
        )
    }
    val index = scrub.index
    Readout(
        if (index >= 0 && ctx != null && today != null) {
            val hour = today.hours.getOrNull(index)
            val local = hour?.localHour(ctx.zone) ?: index
            val normal = if (normals.hourlyP10C.size == 24 && normals.hourlyP90C.size == 24) {
                "${units.temp(normals.hourlyP10C[local])} to ${units.temp(normals.hourlyP90C[local])}"
            } else {
                "${units.temp(normals.normalLowC)} to ${units.temp(normals.normalHighC)}"
            }
            "${ctx.timeAt(today, index)}: ${units.temp(hour?.tempC)}, normal $normal"
        } else {
            "Today's high: ${units.temp(todayHighC)}"
        }
    )
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        PixelChart(spec, scrub, plotHeight = 220.dp)
    }
    Legend(
        Color(0xFF62D0F0) to "Today",
        Color(0xFF2F6590) to "Normal range (${units.temp(normals.normalLowC)} to ${units.temp(normals.normalHighC)})"
    )

    TextSection("Summary", summaries.averageTemperature(normals, todayHighC))

    SectionTitle("Monthly Averages")
    DetailCard {
        val from = normals.months.minOfOrNull { it.avgLowC } ?: 0f
        val to = normals.months.maxOfOrNull { it.avgHighC } ?: 1f
        normals.months.forEach { month ->
            RangeRow(
                label = monthName(month.month),
                range = month.avgLowC to month.avgHighC,
                from = from,
                to = to,
                units = units,
                color = Color(temperatureColor(month.avgHighC)),
                labelWidth = 44.dp
            )
        }
    }

    val years = "${normals.firstYear} to ${normals.lastYear}"
    TextSection(
        "About the Normal Range",
        if (normals.hourlyP10C.size == 24 && normals.hourlyP90C.size == 24) {
            "The shaded band holds about eight in ten of the temperatures seen at each hour around " +
                "this date from $years. A line above it is warmer than nine years in ten; below it, " +
                "colder than nine in ten."
        } else {
            "Hour by hour history isn't available right now, so the band is flat. Its top is warmer " +
                "than nine in ten daily highs around this date from $years, and its bottom colder " +
                "than nine in ten daily lows."
        }
    )
    TextSection(
        "About Averages",
        "The average high is the typical warmest temperature for this date over " +
            "${normals.firstYear}–${normals.lastYear}. Monthly figures average every day's low and high " +
            "in that month over the same years. They come from reanalysis of past weather, not from a " +
            "single station."
    )
}

@Composable
private fun PrecipitationAverages(normals: ClimateNormals, units: UnitFormat, summaries: DetailSummaries) {
    val actual = normals.last30DaysMm.lastOrNull()
    val average = normals.average30DaysMm.lastOrNull()
    BigFigure(
        value = if (actual == null || average == null) {
            NO_VALUE
        } else {
            val diff = actual - average
            val amount = units.precipAmount(abs(diff))
            when {
                abs(diff) < 1f -> "Close to average"
                diff > 0 -> "$amount above average"
                else -> "$amount below average"
            }
        },
        caption = "30-day average: ${units.precipAmount(average)}"
    )

    val hasRecent = normals.last30DaysMm.isNotEmpty()
    val scrub = remember { ScrubState() }
    val days = maxOf(normals.last30DaysMm.size, normals.average30DaysMm.size)
    val spec = remember(normals, units) {
        val slots = (days - 1).coerceAtLeast(1)
        fun series(values: List<Float>) =
            FloatArray(slots + 1) { i -> values.getOrNull(i)?.let(units::precipValue) ?: Float.NaN }
        val so = series(normals.last30DaysMm)
        val usual = series(normals.average30DaysMm)
        val top = finiteRange(so, usual)?.second ?: 0f
        val minStep = units.precipValue(5f)
        val axis = niceAxis(0f, maxOf(top * 1.2f, minStep * 4), count = 4, minStep = minStep)
        ChartSpec(
            slots = slots,
            min = 0f,
            max = axis.max,
            lines = listOf(
                ChartLine(usual, solid(0xFF8C97A6), thickness = 2, dashed = true),
                ChartLine(so, solid(0xFF45D6F7), thickness = 3)
            ),
            yTicks = axis.ticks {
                if (axis.step < 1f) UnitFormat.decimals(it, 1) else it.roundToInt().toString()
            },
            xTicks = listOf(ChartTick(0f, "30 days ago"), ChartTick(slots * 0.82f, "Today")),
            markers = listOfNotNull(
                so.indexOfLast { !it.isNaN() }.takeIf { it >= 0 }?.let { ChartMarker(it.toFloat(), so[it]) }
            )
        )
    }
    val index = scrub.index
    Readout(
        if (index >= 0) {
            val ago = days - 1 - index
            val label = if (ago <= 0) "Today" else if (ago == 1) "Yesterday" else "$ago days ago"
            "$label: ${units.precipAmount(normals.last30DaysMm.getOrNull(index))}, " +
                "usually ${units.precipAmount(normals.average30DaysMm.getOrNull(index))}"
        } else {
            "Last 30 days: ${units.precipAmount(actual)} (${units.precip.label})"
        }
    )
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        PixelChart(spec, scrub, plotHeight = 200.dp)
    }
    if (hasRecent) {
        Legend(Color(0xFF45D6F7) to "Last 30 days", Color(0xFF8C97A6) to "Average")
    } else {
        Legend(Color(0xFF8C97A6) to "Average")
        Footnote("Recent rain and snow couldn't be loaded, so only the average is drawn.")
    }

    TextSection("Summary", summaries.averagePrecipitation(normals))

    SectionTitle("Monthly Averages")
    DetailCard {
        val most = normals.months.maxOfOrNull { it.avgPrecipMm }?.coerceAtLeast(1f) ?: 1f
        normals.months.forEach { month ->
            AmountRow(monthName(month.month), month.avgPrecipMm / most, units.precipAmount(month.avgPrecipMm))
        }
    }
    TextSection(
        "About Average Precipitation",
        "Averages cover ${normals.firstYear}–${normals.lastYear} and count snow as the water it melts " +
            "into, not its depth. The chart adds up rain and snow day by day over the last 30 days " +
            "and sets it against what the same stretch usually brings."
    )
}

@Composable
private fun AmountRow(label: String, fraction: Float, value: String) {
    val cell = LocalPixelCell.current
    val style = PixelTheme.typography.metricValue
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = style, modifier = Modifier.width(44.dp))
        Canvas(Modifier.weight(1f).height(8.dp).padding(horizontal = 6.dp)) {
            val height = floor(size.height / cell / 1.5f).coerceAtLeast(2f) * cell
            val width = floor(size.width * fraction.coerceIn(0f, 1f) / cell) * cell
            drawRect(DetailColors.Accent, Offset(0f, floor((size.height - height) / 2f / cell) * cell), Size(width, height))
        }
        Text(
            value,
            style = style.copy(color = DetailColors.Rain),
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(72.dp)
        )
    }
}

@Composable
private fun BigFigure(value: String, caption: String) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) {
        Text(value, style = PixelTheme.typography.metricValueLarge.copy(color = PixelWeatherPalette.TextPrimary))
        Text(caption, style = PixelTheme.typography.caption.copy(color = DetailColors.Muted))
    }
}

@Composable
private fun Readout(text: String) {
    Text(
        text,
        style = PixelTheme.typography.caption.copy(color = PixelWeatherPalette.TextPrimary),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp)
    )
}

@Composable
private fun Legend(vararg entries: Pair<Color, String>) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        entries.forEach { (color, label) ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f, fill = false)) {
                PixelDot(color)
                Spacer(Modifier.width(6.dp))
                Text(label, style = PixelTheme.typography.caption.copy(color = DetailColors.Muted))
            }
        }
    }
}

private fun monthName(month: Int): String =
    Month.of(month.coerceIn(1, 12)).getDisplayName(TextStyle.SHORT, Locale.US)
