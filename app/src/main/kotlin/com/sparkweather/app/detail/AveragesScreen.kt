package com.sparkweather.app.detail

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sparkweather.app.R
import com.sparkweather.app.formatShortMonth
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.ClimateNormals
import com.sparkweather.core.model.PrecipUnit
import java.time.Month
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
    menus: MenuHost,
    pickers: UnitPickers
) {
    var tab by remember { mutableIntStateOf(0) }
    Spacer(Modifier.height(10.dp))
    SegmentedToggle(
        listOf(stringResource(R.string.averages_tab_temp), stringResource(R.string.averages_tab_precip)),
        tab,
        { tab = it }
    )
    if (tab == 0) {
        TemperatureAverages(normals, ctx, units, summaries, todayHighC)
        OptionsSection(menus, pickers.temperature())
    } else {
        PrecipitationAverages(normals, units, summaries)
        OptionsSection(menus, pickers.precipitation())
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
    val strings = units.strings
    val delta = todayHighC?.let { units.tempDifference(it, normals.avgHighC) }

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
            band = ChartBand(low, high, ChartFill(
                    // The colours of the temperatures themselves, dimmed onto the sheet
                    IntArray(9) {
                        val shown = top + (axis.min - top) * it / 8f
                        withAlpha(temperatureColor(if (units.useFahrenheit) (shown - 32f) * 5f / 9f else shown), 0x73)
                    },
                    absolute = true
                )),
            lines = listOf(ChartLine(line, solid(TODAY_LINE.toLong()))),
            // The top edge is the frame's own line
            yTicks = Axis(axis.min, top, axis.step).ticks { "${it.roundToInt()}°" }.dropLast(1),
            xTicks = if (ctx != null && today != null) ctx.xTicks(today) else emptyList(),
            markers = listOfNotNull(peak?.let { ChartMarker(it.toFloat(), line[it], color = TODAY_LINE) }),
            framed = true,
            figures = listOf(ChartFigure(strings.get(R.string.averages_todays_high_figure), units.temp(todayHighC)))
        )
    }

    BigFigure(
        scrub = scrub,
        reading = {
            val local = today?.hours?.getOrNull(scrub.position.toInt())
                ?.let { hour -> ctx?.let { hour.localHour(it.zone) } } ?: scrub.position.toInt()
            val hourly = normals.hourlyP10C.size == 24 && normals.hourlyP90C.size == 24
            val low = if (hourly) normals.hourlyP10C[local % 24] else normals.normalLowC
            val high = if (hourly) normals.hourlyP90C[local % 24] else normals.normalHighC
            val value = curveAt(spec.lines.first().values, scrub.position)
            Headline(
                value = if (value.isNaN()) NO_VALUE else "${value.roundToInt()}°",
                caption = strings.get(R.string.averages_normal_range_scrub, units.temp(low), units.temp(high)),
                time = if (ctx != null && today != null) ctx.timeAt(today, scrub.position) else ""
            )
        },
        value = when {
            delta == null -> NO_VALUE
            delta == 0 -> stringResource(R.string.averages_on_average)
            delta > 0 -> stringResource(R.string.averages_above_average, abs(delta))
            else -> stringResource(R.string.averages_below_average, abs(delta))
        },
        caption = stringResource(R.string.averages_avg_high_caption, units.temp(normals.avgHighC))
    )
    FramedChart {
        PixelChart(
            spec,
            scrub,
            plotHeight = 272.dp,
            description = stringResource(R.string.averages_temp_chart_cd, units.temp(todayHighC))
        )
    }
    Legend(
        Color(TODAY_LINE) to stringResource(R.string.today),
        Color(0xFF2F6690) to stringResource(
            R.string.averages_legend_normal_range,
            units.temp(normals.normalLowC),
            units.temp(normals.normalHighC)
        )
    )

    TextSection(stringResource(R.string.detail_section_summary), summaries.averageTemperature(normals, todayHighC))

    SectionTitle(stringResource(R.string.averages_monthly_title))
    DetailCard(padding = 0.dp) {
        val from = normals.months.minOfOrNull { it.avgLowC } ?: 0f
        val to = normals.months.maxOfOrNull { it.avgHighC } ?: 1f
        MonthSentence(summaries.monthlyTemperature(normals))
        normals.months.forEachIndexed { i, month ->
            if (i > 0) RowRule()
            Box(Modifier.padding(horizontal = 16.dp)) {
                RangeRow(
                    label = monthName(month.month, units.locale),
                    range = month.avgLowC to month.avgHighC,
                    from = from,
                    to = to,
                    units = units,
                    labelWidth = MonthWidth,
                    height = SheetRowHeight
                )
            }
        }
    }

    TextSection(
        stringResource(R.string.about_normal_range_title),
        stringResource(
            if (normals.hourlyP10C.size == 24 && normals.hourlyP90C.size == 24) {
                R.string.about_normal_range_hourly
            } else {
                R.string.about_normal_range_daily
            },
            normals.firstYear,
            normals.lastYear
        )
    )
    TextSection(
        stringResource(R.string.about_avg_temp_title),
        stringResource(R.string.about_avg_temp_body, normals.firstYear, normals.lastYear)
    )
}

@Composable
private fun PrecipitationAverages(normals: ClimateNormals, units: UnitFormat, summaries: DetailSummaries) {
    val strings = units.strings
    val actual = normals.last30DaysMm.lastOrNull()
    val average = normals.average30DaysMm.lastOrNull()
    val hasRecent = normals.last30DaysMm.isNotEmpty()
    val scrub = remember { ScrubState() }
    val usualDays = remember(normals) { normals.average30DaysMm + normals.averageAheadMm }
    val today = maxOf(normals.last30DaysMm.size, normals.average30DaysMm.size) - 1
    val days = maxOf(today + 1, usualDays.size)
    val spec = remember(normals, units) {
        val slots = (days - 1).coerceAtLeast(1)
        fun series(values: List<Float>) =
            FloatArray(slots + 1) { i -> values.getOrNull(i)?.let(units::precipValue) ?: Float.NaN }
        val so = series(normals.last30DaysMm)
        val usual = series(usualDays)
        val top = finiteRange(so, usual)?.second ?: 0f
        val minStep = units.precipValue(5f)
        val axis = niceAxis(0f, maxOf(top * 1.05f, minStep * 3), count = 3, minStep = minStep, quarters = units.precip == PrecipUnit.MM)
        ChartSpec(
            slots = slots,
            min = 0f,
            // Headroom for the two figures written along the top
            max = axis.max + axis.step * 0.85f,
            lines = listOf(
                ChartLine(usual, solid(0xFF656569), width = 4f, dashed = true, smooth = false),
                ChartLine(so, solid(0xFF41D7FA), width = 4f, smooth = false)
            ),
            yTicks = axis.ticks {
                val label = if (axis.step < 1f) units.decimals(it, 1) else it.roundToInt().toString()
                if (it == 0f) "0 ${units.precipLabel}" else label
            },
            xTicks = listOf(
                ChartTick(0f, strings.get(R.string.averages_30d_ago)),
                ChartTick(today / 3f, ""),
                ChartTick(today * 2 / 3f, ""),
                ChartTick(today.toFloat(), strings.get(R.string.today), strong = true)
            ),
            markers = listOfNotNull(
                usual.getOrNull(today)?.takeIf { !it.isNaN() }
                    ?.let { ChartMarker(today.toFloat(), it, kind = MarkerKind.PIN, color = 0xFF77777B.toInt()) },
                so.indexOfLast { !it.isNaN() }.takeIf { it >= 0 }
                    ?.let { ChartMarker(it.toFloat(), so[it], kind = MarkerKind.PIN) }
            ),
            dayRule = today.toFloat(),
            framed = true,
            axisWidth = 46.dp,
            figures = listOfNotNull(
                ChartFigure(null, units.precipAmount(average), muted = true),
                actual?.let { ChartFigure(null, units.precipAmount(it), atEnd = true) }
            )
        )
    }
    BigFigure(
        scrub = scrub,
        reading = {
            val index = scrub.position.roundToInt()
            Headline(
                value = units.precipAmount(normals.last30DaysMm.getOrNull(index)),
                caption = strings.get(R.string.averages_precip_scrub_avg, units.precipAmount(usualDays.getOrNull(index))),
                time = when (val ago = today - index) {
                    0 -> strings.get(R.string.today)
                    1 -> strings.get(R.string.yesterday)
                    -1 -> strings.get(R.string.tomorrow)
                    else -> if (ago > 0) {
                        strings.plural(R.plurals.days_ago, ago, ago)
                    } else {
                        strings.plural(R.plurals.in_days, -ago, -ago)
                    }
                }
            )
        },
        value = if (actual == null || average == null) {
            NO_VALUE
        } else {
            val diff = units.precipDifference(actual, average)
            when {
                abs(diff) < 1f -> stringResource(R.string.averages_precip_close)
                diff > 0f -> stringResource(R.string.averages_precip_above, units.precipAmount(abs(diff)))
                else -> stringResource(R.string.averages_precip_below, units.precipAmount(abs(diff)))
            }
        },
        caption = stringResource(R.string.averages_30d_avg_caption, units.precipAmount(average))
    )
    FramedChart {
        PixelChart(
            spec,
            scrub,
            plotHeight = 272.dp,
            description = stringResource(R.string.averages_precip_chart_cd, units.precipAmount(actual), units.precipAmount(average))
        )
    }


    if (hasRecent) {
        Legend(
            Color(0xFF41D7FA) to stringResource(R.string.averages_legend_last_30),
            Color(0xFF4A4A4E) to stringResource(R.string.averages_legend_average),
            firstShare = 0.55f
        )
    } else {
        Legend(Color(0xFF4A4A4E) to stringResource(R.string.averages_legend_average))
        Footnote(stringResource(R.string.averages_recent_missing))
    }

    TextSection(stringResource(R.string.detail_section_summary), summaries.averagePrecipitation(normals))

    SectionTitle(stringResource(R.string.averages_monthly_title))
    DetailCard(padding = 0.dp) {
        val most = normals.months.maxOfOrNull { it.avgPrecipMm }?.coerceAtLeast(1f) ?: 1f
        MonthSentence(summaries.monthlyPrecipitation(normals))
        normals.months.forEachIndexed { i, month ->
            if (i > 0) RowRule()
            AmountRow(monthName(month.month, units.locale), month.avgPrecipMm / most, units.precipAmount(month.avgPrecipMm))
        }
    }
    TextSection(
        stringResource(R.string.about_avg_precip_title),
        stringResource(R.string.about_avg_precip_body, normals.firstYear, normals.lastYear)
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
private fun MonthSentence(text: String?) {
    if (text == null) return
    Text(
        text,
        style = SheetText.body.copy(color = PixelWeatherPalette.TextPrimary),
        modifier = Modifier.padding(16.dp)
    )
    RowRule()
}

/** What the chart says, which gives way to the [reading] under the finger while there is one. */
@Composable
private fun BigFigure(scrub: ScrubState, reading: () -> Headline, value: String, caption: String) {
    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(78.dp)) {
        if (scrub.isActive) {
            ScrubReadout(reading(), scrub, 40.dp)
            return@Box
        }
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
            Text(value, style = PixelTheme.typography.metricValueLarge.copy(fontSize = 23.sp, lineHeight = 28.sp))
            Text(caption, style = SheetText.subtitle, maxLines = 1)
        }
    }
}

@Composable
private fun FramedChart(chart: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal = SheetMargin).pixelFrame(ChartRaster.FRAME_RADIUS_DP.dp)) {
        chart()
    }
}

@Composable
private fun Legend(vararg entries: Pair<Color, String>, firstShare: Float = 0.36f) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = SheetMargin + 8.dp, end = SheetMargin, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        entries.forEachIndexed { i, (color, label) ->
            // The last takes what is left, so a short first entry never makes it wrap
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(if (i == entries.lastIndex) 1f - firstShare else firstShare)
            ) {
                PixelDot(color, 12.dp)
                Spacer(Modifier.width(7.dp))
                Text(label, style = SheetText.note)
            }
        }
    }
}

private const val TODAY_LINE = 0xFF5CCDED.toInt()

private fun monthName(month: Int, locale: Locale): String =
    formatShortMonth(Month.of(month.coerceIn(1, 12)), locale)
