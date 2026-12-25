package com.sparkweather.app.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.app.beaufortRes
import com.sparkweather.app.compassShortRes
import com.sparkweather.core.model.DetailDay
import kotlin.math.roundToInt

/** Sustained speed and gusts over one day, with the direction along the top. */
internal fun SheetContext.windPage(day: DetailDay): HourlyPage {
    val speed = series(day) { hour -> hour.windMs?.let(units::speedValue) }
    val gust = series(day) { hour -> hour.gustMs?.let(units::speedValue) }
    val range = finiteRange(speed, gust)
    // One scale for the week, with room over the strongest gust
    val strongest = rangeOverDays { hour -> (hour.gustMs ?: hour.windMs)?.let(units::speedValue) }?.second
    val axis = niceAxis(0f, (strongest ?: 5f) * 1.2f, count = 7)
    val current = current(day)
    val speeds = day.hours.span { it.windMs }

    val headline = if (current?.windMs != null) {
        Headline(
            value = units.speed(current.windMs),
            secondary = current.windDirDeg?.let { strings.get(compassShortRes(it)) },
            caption = strings.get(R.string.wind_gusts_caption, units.speed(current.gustMs))
        )
    } else {
        Headline(
            value = if (speeds == null) {
                NO_VALUE
            } else {
                "${units.speedNumber(speeds.min.value)}–${units.speed(speeds.max.value)}"
            },
            caption = strings.get(R.string.wind_gusts_up_to, units.speed(day.hours.span { it.gustMs }?.max?.value))
        )
    }

    return HourlyPage(
        headline = headline,
        scrubbed = { at ->
            Headline(
                value = units.shownSpeed(curveAt(speed, at)),
                secondary = day.hours.getOrNull(at.toInt())?.windDirDeg?.let { strings.get(compassShortRes(it)) },
                caption = strings.get(R.string.wind_gusts_caption, units.shownSpeed(curveAt(gust, at))),
                time = timeAt(day, at)
            )
        },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = axis.max,
            lines = listOf(
                ChartLine(gust, solid(0xFF1C4A2C)),
                ChartLine(
                    speed, solid(0xFF14CC9C),
                    fill = ChartFill(intArrayOf(0xFF18695A.toInt(), 0xFF1A6962.toInt(), 0xFF23646A.toInt()))
                )
            ),
            yTicks = axis.ticks { it.roundToInt().toString() },
            xTicks = xTicks(day),
            top = ChartTop.Arrows(day.hours.map { it.windDirDeg }),
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = strings.get(R.string.wind_empty).takeIf { range == null }
    )
}

@Composable
internal fun WindSections(ctx: SheetContext, day: DetailDay, windMap: @Composable () -> Unit) {
    TextSection(stringResource(R.string.detail_section_daily_summary), ctx.summaries.wind(day, ctx.current(day)))
    // The card shows the wind right now, which says nothing about another day
    if (day.dayOffset == 0) {
        SectionTitle(stringResource(R.string.detail_section_map))
        Box(Modifier.padding(horizontal = SheetMargin)) { windMap() }
    }
    if (day.dayOffset == 0) {
        val today = day.hours.span { it.gustMs }?.max?.value
        val yesterday = ctx.yesterday?.hours?.span { it.gustMs }?.max?.value
        ComparisonSection(
            sentence = ctx.summaries.comparison(ComparisonMetric.WIND, today, yesterday, 1f),
            today = today,
            yesterday = yesterday,
            format = ctx.units::speed
        )
    }
    TextSection(
        stringResource(R.string.about_wind_title),
        stringResource(R.string.about_wind_body)
    )
    BeaufortTable(ctx.units)
    TextSection(
        stringResource(R.string.about_beaufort_title),
        stringResource(R.string.about_beaufort_body)
    )
    OptionsSection(ctx.menus, ctx.pickers.wind())
}

@Composable
private fun BeaufortTable(units: UnitFormat) {
    val style = SheetText.row
    val muted = style.copy(color = DetailColors.Muted)

    SectionTitle(stringResource(R.string.beaufort_title))
    DetailCard(padding = 0.dp) {
        BeaufortRow {
            Text(stringResource(R.string.beaufort_col_force), style = style, modifier = Modifier.width(ForceWidth))
            Text(stringResource(R.string.beaufort_col_description), style = style, modifier = Modifier.weight(1f))
            Text(units.windLabel, style = style, modifier = Modifier.width(RangeWidth))
        }
        BeaufortScale.forEach { row ->
            val next = BeaufortScale.getOrNull(row.force + 1)
            fun limit(ms: Float) = units.decimals(units.speedValue(ms), 1)
            val range = when {
                next == null -> "> ${limit(row.fromMs)}"
                row.force == 0 -> "< ${limit(next.fromMs)}"
                else -> "${limit(row.fromMs)} - ${limit(next.fromMs - 0.1f)}"
            }
            PixelDivider()
            BeaufortRow {
                Row(Modifier.width(ForceWidth), verticalAlignment = Alignment.CenterVertically) {
                    PixelDot(Color(beaufortColor(row.force)), 11.dp)
                    Spacer(Modifier.width(5.dp))
                    Text("${row.force}", style = style)
                }
                Text(stringResource(beaufortRes(row.force)), style = muted, modifier = Modifier.weight(1f).padding(end = 8.dp))
                Text(range, style = muted, maxLines = 1, modifier = Modifier.width(RangeWidth))
            }
        }
    }
}

private val ForceWidth = 44.dp
private val RangeWidth = 98.dp

@Composable
private fun BeaufortRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

private fun beaufortColor(force: Int): Long {
    val colors = longArrayOf(
        0xFF2CBECB, 0xFF18CEB7, 0xFF0ECA80, 0xFF0FC54E, 0xFF2CC326, 0xFF87BA06, 0xFFC9B106,
        0xFFD29F06, 0xFFD38A07, 0xFFD47605, 0xFFD73D0B, 0xFFD4142B, 0xFFD5004B
    )
    return colors[force.coerceIn(0, colors.size - 1)]
}
