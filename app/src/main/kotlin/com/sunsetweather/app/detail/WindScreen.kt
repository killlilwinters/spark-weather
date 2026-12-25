package com.sunsetweather.app.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.model.DetailDay
import kotlin.math.roundToInt

/** Sustained speed and gusts over one day, with the direction along the top. */
internal fun SheetContext.windPage(day: DetailDay): HourlyPage {
    val speed = series(day) { hour -> hour.windMs?.let(units::speedValue) }
    val gust = series(day) { hour -> hour.gustMs?.let(units::speedValue) }
    val range = finiteRange(speed, gust)
    val axis = niceAxis(0f, (range?.second ?: 5f) * 1.15f, count = 6)
    val current = current(day)
    val speeds = day.hours.span { it.windMs }

    val headline = if (current?.windMs != null) {
        Headline(
            value = units.speed(current.windMs),
            secondary = compassShort(current.windDirDeg),
            caption = "Gusts: ${units.speed(current.gustMs)}"
        )
    } else {
        Headline(
            value = if (speeds == null) {
                NO_VALUE
            } else {
                "${units.speedNumber(speeds.min.value)}–${units.speed(speeds.max.value)}"
            },
            secondary = compassShort(day.hours.prevailingWindDeg()),
            caption = "Gusts up to ${units.speed(day.hours.span { it.gustMs }?.max?.value)}"
        )
    }

    return HourlyPage(
        headline = headline,
        scrubbed = { i ->
            val hour = day.hours.getOrNull(i)
            Headline(
                value = units.speed(hour?.windMs),
                secondary = compassShort(hour?.windDirDeg),
                caption = "${timeAt(day, i)} · Gusts ${units.speed(hour?.gustMs)}"
            )
        },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = axis.max,
            lines = listOf(
                ChartLine(gust, solid(0xFF2F7A4E), thickness = 3),
                ChartLine(
                    speed, solid(0xFF2FE0B0), thickness = 3,
                    fill = ChartFill(intArrayOf(0xA02FE0B0.toInt(), 0x3824A6B8))
                )
            ),
            yTicks = axis.ticks { it.roundToInt().toString() },
            xTicks = xTicks(day),
            top = ChartTop.Arrows(day.hours.map { it.windDirDeg }),
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = "No wind data for this day".takeIf { range == null }
    )
}

@Composable
internal fun WindSections(ctx: SheetContext, day: DetailDay, windMap: @Composable () -> Unit) {
    Footnote("Bright line: sustained wind. Dim line: gusts. Arrows point the way the wind blows.")
    TextSection("Daily Summary", ctx.summaries.wind(day, ctx.current(day)))
    // The card shows the wind right now, which says nothing about another day
    if (day.dayOffset == 0) {
        SectionTitle("Wind Map")
        Box(Modifier.padding(horizontal = 12.dp)) { windMap() }
    }
    if (day.dayOffset == 0) {
        val today = day.hours.span { it.gustMs }?.max?.value
        val yesterday = ctx.yesterday?.hours?.span { it.gustMs }?.max?.value
        ComparisonSection(
            sentence = ctx.summaries.comparison("The peak gust", today, yesterday, 1f),
            today = today,
            yesterday = yesterday,
            format = ctx.units::speed
        )
    }
    TextSection(
        "About Wind and Gusts",
        "Wind speed is the average over a few minutes, measured ten metres above open ground. A gust " +
            "is a short burst well above that average, usually gone within seconds."
    )
    BeaufortTable(ctx.units, ctx.current(day)?.windMs)
    TextSection(
        "About the Beaufort Scale",
        "The Beaufort scale sorts wind into thirteen forces by what it does, from smoke rising " +
            "straight up to widespread destruction. The highlighted row is the wind right now."
    )
    OptionsSection(ctx.openMenu, ctx.pickers.wind())
}

@Composable
private fun BeaufortTable(units: UnitFormat, currentMs: Float?) {
    val current = currentMs?.let { beaufortOf(it).force }
    val header = PixelTheme.typography.caption.copy(color = DetailColors.Muted)
    val style = PixelTheme.typography.metricValue

    SectionTitle("Beaufort Scale")
    DetailCard(padding = 0.dp) {
        BeaufortRow(null, {
            Text("bft", style = header, modifier = Modifier.width(38.dp))
            Text("Description", style = header, modifier = Modifier.weight(1f))
            Text(units.wind.label, style = header, textAlign = TextAlign.End)
        })
        BeaufortScale.forEach { row ->
            val next = BeaufortScale.getOrNull(row.force + 1)
            fun limit(ms: Float) = UnitFormat.decimals(units.speedValue(ms), 1)
            val range = when {
                next == null -> "${limit(row.fromMs)}+"
                row.force == 0 -> "< ${limit(next.fromMs)}"
                else -> "${limit(row.fromMs)} - ${limit(next.fromMs - 0.1f)}"
            }
            val highlighted = row.force == current
            PixelDivider()
            BeaufortRow(if (highlighted) DetailColors.CardRaised else null, {
                PixelDot(Color(beaufortColor(row.force)))
                Spacer(Modifier.width(6.dp))
                Text("${row.force}", style = style, modifier = Modifier.width(22.dp))
                Text(
                    row.name,
                    style = style.copy(
                        color = if (highlighted) PixelWeatherPalette.TextPrimary else DetailColors.Muted
                    ),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Text(range, style = style, textAlign = TextAlign.End, maxLines = 1)
            })
        }
    }
}

@Composable
private fun BeaufortRow(
    background: Color?,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (background != null) Modifier.background(background) else Modifier)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

private fun beaufortColor(force: Int): Long {
    val colors = longArrayOf(
        0xFF35C4CF, 0xFF2FD0B4, 0xFF2ACB8E, 0xFF33C466, 0xFF45C13E, 0xFF86C132, 0xFFC4BC2A,
        0xFFDDAE22, 0xFFE09A1C, 0xFFE27C16, 0xFFE55512, 0xFFE02A2F, 0xFFD3125A
    )
    return colors[force.coerceIn(0, colors.size - 1)]
}
