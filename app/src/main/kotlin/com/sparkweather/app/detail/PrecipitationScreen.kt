package com.sparkweather.app.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.app.chanceSubtitleRes
import com.sparkweather.app.percent
import com.sparkweather.core.model.DetailDay
import com.sparkweather.core.model.HourPoint
import com.sparkweather.core.model.PrecipUnit
import kotlin.math.roundToInt

private const val LIGHT_LIMIT_MM = 2.5f
private const val MODERATE_LIMIT_MM = 7.6f
private const val HEAVY_TOP_MM = 20f

/** Room for "100%". The two charts of the precipitation sheet share it, so their hours line up. */
internal val PercentAxisWidth = 46.dp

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
            caption = strings.get(if (snowy) R.string.precip_total_day_snow else R.string.precip_total_day)
        ),
        scrubbed = { at ->
            val index = at.toInt()
            val hour = day.hours.getOrNull(index)
            val snow = hour?.snowCm ?: 0f
            Headline(
                value = units.precipAmount(hour?.precipMm),
                caption = if (snow > 0f) strings.get(R.string.precip_scrub_snow, units.snowDepth(snow)) else "",
                time = timeAt(day, index.toFloat())
            )
        },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = 3f,
            bars = ChartBars(values) { i ->
                if (day.hours[i].isMostlySnow()) 0xFFFFFFFF.toInt() else 0xFF41D7FA.toInt()
            },
            levels = listOf(
                ChartTick(3f, strings.get(R.string.precip_level_heavy)),
                ChartTick(2f, strings.get(R.string.precip_level_moderate)),
                ChartTick(1f, strings.get(R.string.precip_level_light))
            ),
            yTicks = listOf(ChartTick(0f, "")),
            xTicks = xTicks(day),
            axisWidth = PercentAxisWidth,
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = strings.get(R.string.precip_empty).takeIf { values.all { it.isNaN() } }
    )
}

@Composable
private fun rememberChanceChart(ctx: SheetContext, day: DetailDay) =
    remember(ctx.data, day.date, ctx.nowSec, ctx.is24Hour) {
        ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            // The rule over it stands a little above a certain hundred
            max = 120f,
            lines = listOf(
                ChartLine(
                    ctx.series(day) { it.precipChancePct?.toFloat() }, solid(0xFF41D7FA), width = 2f, smooth = false,
                    fill = ChartFill(intArrayOf(0xFF23434C.toInt()))
                )
            ),
            hatched = true,
            axisWidth = PercentAxisWidth,
            yTicks = (0..5).map { ChartTick(it * 20f, ctx.strings.percent(it * 20)) },
            xTicks = ctx.xTicks(day),
            now = day.nowPosition(ctx.nowSec)
        )
    }

@Composable
internal fun ChanceOfPrecipitationSection(ctx: SheetContext, day: DetailDay, slide: DaySlide) {
    val scrub = remember(day.date) { ScrubState() }
    val values = remember(ctx.data, day.date) { ctx.series(day) { it.precipChancePct?.toFloat() } }
    val chance = day.precipChancePct ?: day.hours.span { it.precipChancePct?.toFloat() }?.max?.value?.roundToInt()
    ChartTitle(
        stringResource(R.string.precip_chance_title),
        subtitle = stringResource(chanceSubtitleRes(day), chance?.let(ctx.strings::percent) ?: NO_VALUE),
        reading = if (!scrub.isActive) {
            null
        } else {
            {
                val value = curveAt(values, scrub.position, smooth = false)
                ScrubReadout(
                    Headline(
                        value = if (value.isNaN()) NO_VALUE else ctx.strings.percent(value.roundToInt()),
                        caption = "",
                        time = ctx.timeAt(day, scrub.position)
                    ),
                    scrub,
                    PercentAxisWidth
                )
            }
        }
    )
    slide.Charts { shown ->
        Box(Modifier.fillMaxWidth().padding(horizontal = SheetMargin)) {
            PixelChart(spec = rememberChanceChart(ctx, shown), scrub = scrub, plotHeight = 215.dp)
        }
    }
    Footnote(stringResource(R.string.precip_chance_footnote))
}

@Composable
internal fun PrecipitationTotalsSection(ctx: SheetContext, day: DetailDay) {
    SectionTitle(
        stringResource(if (day.dayOffset == 0) R.string.precip_totals_title_today else R.string.precip_totals_title_day)
    )
    DetailCard {
        if (day.dayOffset == 0) {
            TotalsBlock(ctx, stringResource(R.string.precip_last_24h), ctx.data.last24h(ctx.nowSec), minCount = 20)
            Spacer(Modifier.height(12.dp))
            PixelDivider()
            Spacer(Modifier.height(12.dp))
            TotalsBlock(ctx, stringResource(R.string.precip_next_24h), ctx.data.next24h(ctx.nowSec), minCount = 20)
        } else {
            TotalsBlock(ctx, null, day.hours, minCount = day.hours.size - 4)
        }
    }
}

@Composable
private fun TotalsBlock(ctx: SheetContext, title: String?, hours: List<HourPoint>, minCount: Int) {
    if (title != null) {
        Text(text = title, style = SheetText.note)
    }
    val rain = hours.totalOf(minCount) { it.rainMm }
    val snow = hours.totalOf(minCount) { it.snowCm }
    ValueRow(stringResource(R.string.precip_row_rain), ctx.units.precipAmount(rain), dot = DetailColors.Rain, valueColor = DetailColors.Rain)
    if (snow != null && snow > 0f) ValueRow(stringResource(R.string.precip_row_snow), ctx.units.snowDepth(snow), dot = DetailColors.Snow)
}

@Composable
internal fun PrecipitationSections(ctx: SheetContext, day: DetailDay, slide: DaySlide) {
    ChanceOfPrecipitationSection(ctx, day, slide)
    PrecipitationTotalsSection(ctx, day)
    val last = ctx.data.last24h(ctx.nowSec).totalOf(20) { it.precipMm }
    val next = ctx.data.next24h(ctx.nowSec).totalOf(20) { it.precipMm }
    val nextSnow = ctx.data.next24h(ctx.nowSec).totalOf(20) { it.snowCm }
    TextSection(
        stringResource(R.string.detail_section_daily_summary),
        ctx.summaries.precipitation(day, last, next, day.dayOffset == 0, nextSnow)
    )
    val lightLimit = if (ctx.units.precip == PrecipUnit.INCH) {
        "${ctx.units.decimals(0.1f, 1)} ${ctx.units.precipLabel}"
    } else {
        "${ctx.units.decimals(2.5f, 1)} ${ctx.units.precipLabel}"
    }
    val moderateLimit = if (ctx.units.precip == PrecipUnit.INCH) {
        "${ctx.units.decimals(0.3f, 1)} ${ctx.units.precipLabel}"
    } else {
        "${ctx.units.decimals(7.6f, 1)} ${ctx.units.precipLabel}"
    }
    TextSection(
        stringResource(R.string.about_precip_title),
        stringResource(R.string.about_precip_body, lightLimit, moderateLimit)
    )
    OptionsSection(ctx.menus, ctx.pickers.precipitation())
}
