package com.sunsetweather.app.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.model.PrecipUnit
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.model.DetailDay
import com.sunsetweather.core.model.HourPoint
import kotlin.math.roundToInt

private const val LIGHT_LIMIT_MM = 2.5f
private const val MODERATE_LIMIT_MM = 7.6f
private const val HEAVY_TOP_MM = 20f

/** Maps mm per hour onto three equal bands, so drizzle is still visible beside a downpour. */
private fun intensityHeight(mm: Float): Float = when {
    mm <= 0f -> 0f
    mm <= LIGHT_LIMIT_MM -> mm / LIGHT_LIMIT_MM
    mm <= MODERATE_LIMIT_MM -> 1f + (mm - LIGHT_LIMIT_MM) / (MODERATE_LIMIT_MM - LIGHT_LIMIT_MM)
    else -> 2f + ((mm - MODERATE_LIMIT_MM) / (HEAVY_TOP_MM - MODERATE_LIMIT_MM)).coerceAtMost(1f)
}

private fun HourPoint.isMostlySnow(): Boolean {
    val water = snowWaterMm() ?: return false
    return water > 0f && water >= (precipMm ?: water) * 0.5f
}

/** Hourly intensity bars for one day. */
internal fun SheetContext.precipitationPage(day: DetailDay): HourlyPage {
    val values = FloatArray(day.hours.size) { day.hours[it].precipMm?.let(::intensityHeight) ?: Float.NaN }
    val total = day.precipMm ?: day.hours.totalOf { it.precipMm }
    val snowy = (day.hours.totalOf { it.snowCm } ?: 0f) > 0f

    return HourlyPage(
        headline = Headline(
            value = units.precipAmount(total),
            caption = if (snowy) "Total for the day, with some snow" else "Total for the day"
        ),
        scrubbed = { i ->
            val hour = day.hours.getOrNull(i)
            val snow = hour?.snowCm ?: 0f
            Headline(
                value = units.precipAmount(hour?.precipMm),
                caption = if (snow > 0f) {
                    "${timeAt(day, i)} · ${units.snowDepth(snow)} snow"
                } else {
                    "${timeAt(day, i)} · in this hour"
                }
            )
        },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = 3f,
            bars = ChartBars(values) { i ->
                if (day.hours[i].isMostlySnow()) 0xFFF2F7FF.toInt() else 0xFF45D6F7.toInt()
            },
            levels = listOf(ChartTick(3f, "Heavy"), ChartTick(2f, "Moderate"), ChartTick(1f, "Light")),
            yTicks = listOf(ChartTick(0f, "")),
            xTicks = xTicks(day),
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = "No precipitation data for this day".takeIf { values.all { it.isNaN() } }
    )
}

@Composable
internal fun ChanceOfPrecipitationSection(ctx: SheetContext, day: DetailDay) {
    val scrub = remember(day.date) { ScrubState() }
    val values = remember(ctx.data, day.date) { ctx.series(day) { it.precipChancePct?.toFloat() } }
    val spec = remember(ctx.data, day.date, ctx.nowSec, ctx.is24Hour) {
        ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = 100f,
            lines = listOf(
                ChartLine(values, solid(0xFF45D6F7), fill = ChartFill(intArrayOf(0x7045D6F7, 0x2045D6F7)))
            ),
            yTicks = (0..5).map { ChartTick(it * 20f, "${it * 20}%") },
            xTicks = ctx.xTicks(day),
            now = day.nowPosition(ctx.nowSec)
        )
    }

    val chance = day.precipChancePct ?: day.hours.span { it.precipChancePct?.toFloat() }?.max?.value?.roundToInt()
    val name = ctx.summaries.dayName(day)
    val index = scrub.index
    SectionTitle("Chance of Precipitation")
    Text(
        text = if (index >= 0) {
            "${ctx.timeAt(day, index)}: ${day.hours.getOrNull(index)?.precipChancePct?.let { "$it%" } ?: NO_VALUE}"
        } else {
            "$name's chance: ${chance?.let { "$it%" } ?: NO_VALUE}"
        },
        style = PixelTheme.typography.caption.copy(color = DetailColors.Muted),
        modifier = Modifier.padding(horizontal = 16.dp)
    )
    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        PixelChart(spec = spec, scrub = scrub, plotHeight = 150.dp)
    }
    Footnote("The chance for a whole day is usually higher than for any single hour in it.")
}

@Composable
internal fun PrecipitationTotalsSection(ctx: SheetContext, day: DetailDay) {
    SectionTitle(if (day.dayOffset == 0) "Precipitation Totals" else "Precipitation Total")
    DetailCard {
        if (day.dayOffset == 0) {
            TotalsBlock(ctx, "LAST 24 HOURS", ctx.data.last24h(ctx.nowSec), minCount = 20)
            Spacer(Modifier.height(12.dp))
            TotalsBlock(ctx, "NEXT 24 HOURS", ctx.data.next24h(ctx.nowSec), minCount = 20)
        } else {
            TotalsBlock(ctx, null, day.hours, minCount = day.hours.size - 4)
        }
    }
}

@Composable
private fun TotalsBlock(ctx: SheetContext, title: String?, hours: List<HourPoint>, minCount: Int) {
    if (title != null) {
        Text(text = title, style = PixelTheme.typography.caption.copy(color = DetailColors.Muted))
    }
    val rain = hours.totalOf(minCount) { it.rainMm }
    val snow = hours.totalOf(minCount) { it.snowCm }
    ValueRow("Rain", ctx.units.precipAmount(rain), dot = DetailColors.Rain, valueColor = DetailColors.Rain)
    if (snow != null && snow > 0f) ValueRow("Snow", ctx.units.snowDepth(snow), dot = DetailColors.Snow)
}

@Composable
internal fun PrecipitationSections(ctx: SheetContext, day: DetailDay) {
    ChanceOfPrecipitationSection(ctx, day)
    PrecipitationTotalsSection(ctx, day)
    val last = ctx.data.last24h(ctx.nowSec).totalOf(20) { it.precipMm }
    val next = ctx.data.next24h(ctx.nowSec).totalOf(20) { it.precipMm }
    TextSection("Daily Summary", ctx.summaries.precipitation(day, last, next, day.dayOffset == 0))
    if (day.dayOffset == 0) {
        val today = day.precipMm ?: day.hours.totalOf { it.precipMm }
        val yesterday = ctx.yesterday?.let { it.precipMm ?: it.hours.totalOf { hour -> hour.precipMm } }
        ComparisonSection(
            sentence = ctx.summaries.comparison("Total precipitation", today, yesterday, 0.5f),
            today = today,
            yesterday = yesterday,
            format = ctx.units::precipAmount
        )
    }
    TextSection(
        "About Precipitation Intensity",
        "Each bar is the water that falls in one hour. Up to " +
            (if (ctx.units.precip == PrecipUnit.INCH) "0.1 in" else "2.5 mm") + " counts as light, up to " +
            (if (ctx.units.precip == PrecipUnit.INCH) "0.3 in" else "7.6 mm") +
            " as moderate and anything above as heavy. Snow is shown in white and measured as melted water, " +
            "while snow totals give the depth that settles."
    )
    OptionsSection(ctx.openMenu, ctx.pickers.precipitation())
}
