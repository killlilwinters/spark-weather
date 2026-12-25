package com.sunsetweather.app.detail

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.model.ClimateNormals
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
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

    // Today's forecast hours over the usual spread for the same hours
    val today = ctx?.data?.day(0)
    val scrub = remember { ScrubState() }
    val spec = remember(normals, today, units, ctx?.nowSec, ctx?.is24Hour, todayHighC) {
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
        // The same scale as the forecast's temperature chart, widened to hold the normal range
        val forecast = ctx?.temperatureRange?.let { (from, to) -> floatArrayOf(from, to) } ?: FloatArray(0)
        val todayValue = floatArrayOf(todayHighC?.let(units::tempValue) ?: Float.NaN)
        val range = finiteRange(low, high, line, forecast, todayValue)
        val axis = temperatureAxis(range?.first ?: 0f, range?.second ?: 10f, units.useFahrenheit)
        // Room under the top edge for the figure written there
        val highest = finiteRange(high, line)?.second ?: axis.min
        val top = if (axis.max - highest < (axis.max - axis.min) * 0.22f) axis.max + axis.step else axis.max
        val peak = indexOfMax(line, slots)
        ChartSpec(
            slots = slots,
            min = axis.min,
            max = top,
            band = ChartBand(low, high, ChartFill(intArrayOf(0xB03B7C99.toInt(), 0xD01F4E82.toInt()))),
            lines = listOf(ChartLine(line, solid(TODAY_LINE.toLong()))),
            // The top edge is the frame's, and goes unlabelled
            yTicks = Axis(axis.min, top, axis.step).ticks { if (it > top - 0.5f) "" else "${it.roundToInt()}°" },
            xTicks = if (ctx != null && today != null) ctx.xTicks(today) else emptyList(),
            markers = listOfNotNull(peak?.let { ChartMarker(it.toFloat(), line[it], color = TODAY_LINE) }),
            axisRule = true,
            figures = listOf(ChartFigure("Today's High", units.temp(todayHighC)))
        )
    }

    val index = scrub.index
    BigFigure(
        value = when {
            delta == null -> NO_VALUE
            delta == 0 -> "Right on average"
            else -> "${if (delta > 0) "+" else "−"}${abs(delta)}° ${if (delta > 0) "above" else "below"} average"
        },
        caption = if (index >= 0 && ctx != null && today != null) {
            val hour = today.hours.getOrNull(index)
            val local = hour?.localHour(ctx.zone) ?: index
            val normal = if (normals.hourlyP10C.size == 24 && normals.hourlyP90C.size == 24) {
                "${units.temp(normals.hourlyP10C[local])} to ${units.temp(normals.hourlyP90C[local])}"
            } else {
                "${units.temp(normals.normalLowC)} to ${units.temp(normals.normalHighC)}"
            }
            "${ctx.timeAt(today, index)}: ${units.temp(hour?.tempC)}, normal $normal"
        } else {
            "Average high: ${units.temp(normals.avgHighC)}"
        }
    )
    FramedChart {
        PixelChart(
            spec,
            scrub,
            plotHeight = 272.dp,
            description = "Today's temperature over the normal range. Today's high ${units.temp(todayHighC)}."
        )
    }
    Legend(
        Color(TODAY_LINE) to "Today",
        Color(0xFF2F6590) to "Normal range (${units.temp(normals.normalLowC)} to ${units.temp(normals.normalHighC)})"
    )

    TextSection("Summary", summaries.averageTemperature(normals, todayHighC))

    SectionTitle("Monthly Averages")
    DetailCard(padding = 0.dp) {
        val from = normals.months.minOfOrNull { it.avgLowC } ?: 0f
        val to = normals.months.maxOfOrNull { it.avgHighC } ?: 1f
        normals.months.forEachIndexed { i, month ->
            if (i > 0) RowRule()
            Box(Modifier.padding(horizontal = 16.dp)) {
                RangeRow(
                    label = monthName(month.month),
                    range = month.avgLowC to month.avgHighC,
                    from = from,
                    to = to,
                    units = units,
                    color = Color(temperatureColor(month.avgHighC)),
                    labelWidth = MonthWidth,
                    height = SheetRowHeight
                )
            }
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
        // Headroom for the two figures written along the top
        val axis = niceAxis(0f, maxOf(top * 1.4f, minStep * 4), count = 4, minStep = minStep)
        ChartSpec(
            slots = slots,
            min = 0f,
            max = axis.max,
            lines = listOf(
                ChartLine(usual, solid(0xFF8C97A6), width = 3.5f, dashed = true),
                ChartLine(so, solid(0xFF45D6F7), width = 3.5f)
            ),
            yTicks = axis.ticks {
                if (axis.step < 1f) UnitFormat.decimals(it, 1) else it.roundToInt().toString()
            },
            xTicks = listOf(ChartTick(0f, "30 days ago"), ChartTick(slots * 0.82f, "Today")),
            markers = listOfNotNull(
                so.indexOfLast { !it.isNaN() }.takeIf { it >= 0 }?.let { ChartMarker(it.toFloat(), so[it]) }
            ),
            axisRule = true,
            figures = listOfNotNull(
                ChartFigure(null, units.precipAmount(average), muted = true),
                actual?.let { ChartFigure(null, units.precipAmount(it), atEnd = true) }
            )
        )
    }
    val index = scrub.index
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
        caption = if (index >= 0) {
            val ago = days - 1 - index
            val label = if (ago <= 0) "Today" else if (ago == 1) "Yesterday" else "$ago days ago"
            "$label: ${units.precipAmount(normals.last30DaysMm.getOrNull(index))}, " +
                "usually ${units.precipAmount(normals.average30DaysMm.getOrNull(index))}"
        } else {
            "30-day average: ${units.precipAmount(average)}"
        }
    )
    FramedChart {
        PixelChart(
            spec,
            scrub,
            plotHeight = 240.dp,
            description = "Rain and snow added up over 30 days. Last 30 days ${units.precipAmount(actual)}, " +
                "average ${units.precipAmount(average)}."
        )
    }


    if (hasRecent) {
        Legend(Color(0xFF45D6F7) to "Last 30 days", Color(0xFF8C97A6) to "Average")
    } else {
        Legend(Color(0xFF8C97A6) to "Average")
        Footnote("Recent rain and snow couldn't be loaded, so only the average is drawn.")
    }

    TextSection("Summary", summaries.averagePrecipitation(normals))

    SectionTitle("Monthly Averages")
    DetailCard(padding = 0.dp) {
        val most = normals.months.maxOfOrNull { it.avgPrecipMm }?.coerceAtLeast(1f) ?: 1f
        normals.months.forEachIndexed { i, month ->
            if (i > 0) RowRule()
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
    val style = SheetText.row
    Row(
        modifier = Modifier.fillMaxWidth().height(SheetRowHeight).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = style, modifier = Modifier.width(MonthWidth))
        RowBar(Modifier.weight(1f)) { span(0f, fraction, DetailColors.Accent) }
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
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp)) {
        Text(
            withSmallUnit(value),
            style = PixelTheme.typography.metricValueLarge.copy(fontSize = 23.sp, lineHeight = 28.sp)
        )
        Text(caption, style = SheetText.subtitle, maxLines = 1)
    }
}

@Composable
private fun FramedChart(chart: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = SheetMargin).pixelFrame(ChartRaster.FRAME_RADIUS_DP.dp)) {
        chart()
    }
}

@Composable
private fun Legend(vararg entries: Pair<Color, String>) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(32.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        entries.forEachIndexed { i, (color, label) ->
            // The last takes what is left, so a short first entry never makes it wrap
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = if (i == entries.lastIndex) Modifier.weight(1f) else Modifier
            ) {
                PixelDot(color, 12.dp)
                Spacer(Modifier.width(7.dp))
                Text(label, style = SheetText.note)
            }
        }
    }
}

private const val TODAY_LINE = 0xFF62D0F0.toInt()

private fun monthName(month: Int): String =
    Month.of(month.coerceIn(1, 12)).getDisplayName(TextStyle.SHORT, Locale.US)
