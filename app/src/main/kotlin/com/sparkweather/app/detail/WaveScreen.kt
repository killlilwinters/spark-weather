package com.sparkweather.app.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.core.model.DetailDay
import com.sparkweather.core.model.HourPoint
import com.sparkweather.core.model.WaveForecast
import com.sparkweather.core.model.WeatherDetailData
import java.time.LocalDate
import java.time.ZoneId

/** Group UTC samples by the coast's date, not the device's. Keep gaps and repeated DST hours. */
internal fun WaveForecast.detailDays(id: String, zone: ZoneId, today: LocalDate): WeatherDetailData {
    val days = (0..4).mapNotNull { offset ->
        val date = today.plusDays(offset.toLong())
        val start = date.atStartOfDay(zone).toEpochSecond()
        val end = date.plusDays(1).atStartOfDay(zone).toEpochSecond()
        // A sample lasts an hour. In a fractional zone both days share the one spanning midnight.
        val hours = buildList {
            var at = start
            while (at < end) {
                add(HourPoint(at, waveHeightM = heightAt(at)))
                at += SECONDS_PER_HOUR - Math.floorMod(at - startEpochSec, SECONDS_PER_HOUR)
            }
        }
        if (hours.none { it.waveHeightM != null }) return@mapNotNull null
        DetailDay(date.toString(), offset, hours)
    }
    return WeatherDetailData(id, zone.id, checkedAtMs, days)
}

/**
 * Plot elapsed time, not sample index: a clipped first/last bar can be shorter than an hour. [shown]
 * turns meters into the unit of the axis beside it.
 */
internal class WaveTimeline(day: DetailDay, zone: ZoneId, shown: (Float) -> Float = { it }) {
    private val date = LocalDate.parse(day.date)
    private val start = date.atStartOfDay(zone).toEpochSecond()
    private val end = date.plusDays(1).atStartOfDay(zone).toEpochSecond()
    private val count = day.hours.size
    private fun position(at: Long) = (at - start).toFloat() * count / (end - start)

    val bars = ChartBars(
        FloatArray(count) { day.hours[it].waveHeightM?.let(shown) ?: Float.NaN },
        FloatArray(count + 1) { position(day.hours.getOrNull(it)?.epochSec ?: end) }
    ) { 0xFF5DCFFF.toInt() }

    fun now(at: Long): Float? = if (at in start until end) position(at) else null

    fun ticks(zone: ZoneId, label: (Int) -> String) = (0..18 step 6).map { hour ->
        val time = date.atTime(hour, 0).atZone(zone)
        ChartTick(position(time.toEpochSecond()), label(time.hour))
    }
}

/** Round steps in the unit it is given in, and never so fine that a calm sea looks rough. */
internal fun waveAxis(units: UnitFormat, highM: Float): Axis =
    niceAxis(0f, units.waveValue(highM.coerceAtLeast(CALM_SEA_M)), minStep = 0.1f)

private const val CALM_SEA_M = 0.2f

internal fun SheetContext.wavePage(day: DetailDay): HourlyPage {
    val values = day.hours.mapNotNull { it.waveHeightM }
    val low = values.min()
    val high = values.max()
    val axis = waveAxis(units, high)
    val title = strings.get(R.string.detail_metric_waves)
    val timeline = WaveTimeline(day, zone, units::waveValue)
    return HourlyPage(
        headline = Headline(units.waveRange(low, high), title),
        scrubbed = { position ->
            val hour = day.hours[timeline.bars.indexAt(position)]
            Headline(units.waveHeight(hour.waveHeightM), title, time = summaries.time(hour.epochSec))
        },
        chart = ChartSpec(
            slots = day.hours.size,
            min = axis.min,
            max = axis.max,
            bars = timeline.bars,
            now = timeline.now(nowSec),
            xTicks = timeline.ticks(zone, ::hourTick),
            yTicks = axis.ticks(units::shownWave),
            axisWidth = 56.dp
        )
    )
}

internal data class WavePeriod(val startSec: Long, val endSec: Long, val low: Float?, val high: Float?)

/** Anchor periods to the local clock, not batches of four samples: DST changes the sample count. */
internal fun DetailDay.wavePeriods(zone: ZoneId): List<WavePeriod> {
    val midnight = LocalDate.parse(date).atStartOfDay()
    return List(6) { index ->
        val boundary = midnight.plusHours(index * 4L)
        val start = boundary.atZone(zone).toEpochSecond()
        val end = boundary.plusHours(4).atZone(zone).toEpochSecond()
        val heights = hours.mapIndexedNotNull { i, hour ->
            val until = hours.getOrNull(i + 1)?.epochSec ?: (hour.epochSec + SECONDS_PER_HOUR)
            if (hour.epochSec < end && until > start) hour.waveHeightM else null
        }
        WavePeriod(start, end, heights.minOrNull(), heights.maxOrNull())
    }
}

@Composable
internal fun WavePeriods(ctx: SheetContext, day: DetailDay) {
    val rules = rememberUnitTextRules()
    val rows = remember(day, ctx.zone, ctx.units, ctx.is24Hour, rules) {
        day.wavePeriods(ctx.zone).map { period ->
            val label = ctx.strings.get(
                R.string.visibility_range_value,
                ctx.summaries.hourName(period.startSec), ctx.summaries.hourName(period.endSec)
            )
            val value = if (period.low == null || period.high == null) NO_VALUE else ctx.units.waveRange(period.low, period.high)
            rules.withSmallPeriods(label) to value
        }
    }
    SectionTitle(stringResource(R.string.detail_section_forecast))
    DetailCard {
        rows.forEachIndexed { index, (time, height) ->
            if (index > 0) PixelDivider()
            ValueRow(time, height)
        }
    }
}
