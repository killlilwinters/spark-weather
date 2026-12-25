package com.sunsetweather.app.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.model.MonthSunTimes
import com.sunsetweather.core.model.SunDayState
import com.sunsetweather.core.model.SunDetails
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** The sun's path today, the light times and how sunrise and sunset move over the year. */
@Composable
internal fun SunScreen(sun: SunDetails, summaries: DetailSummaries, is24Hour: Boolean, nowSec: Long) {
    fun time(epoch: Long?) = epoch?.let(summaries::time) ?: NO_VALUE

    // The curve runs from local midnight to the next, in equal steps
    val dayStart = sun.curve.first().epochSec
    val daySpan = (sun.curve.last().epochSec - dayStart).toFloat()
    val now = ((nowSec - dayStart) / daySpan).takeIf { it >= 0f && it < 1f }
    val rise = sun.sunriseEpochSec
    val set = sun.sunsetEpochSec
    val showSunset = rise != null && set != null && nowSec in rise until set

    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(
            when (sun.state) {
                SunDayState.POLAR_DAY -> "Sun stays up"
                SunDayState.POLAR_NIGHT -> "No sunrise"
                SunDayState.NORMAL -> time(if (showSunset) set else rise)
            },
            style = HeadlineStyle
        )
        val event = when {
            sun.state != SunDayState.NORMAL -> "Today"
            showSunset -> "Sunset"
            else -> "Sunrise"
        }
        Text(
            "$event · Total daylight: ${duration(sun.daylightSec)}",
            style = PixelTheme.typography.caption.copy(color = DetailColors.Muted)
        )
    }

    val scrub = remember { ScrubState() }
    val spec = remember(sun, is24Hour, nowSec / 60) {
        val slots = sun.curve.size - 1
        val values = FloatArray(sun.curve.size) { sun.curve[it].elevationDeg }
        val low = values.minOrNull() ?: -30f
        val high = values.maxOrNull() ?: 30f
        ChartSpec(
            slots = slots,
            min = minOf(low, -10f) - 4f,
            max = maxOf(high, 10f) + 8f,
            lines = listOf(
                ChartLine(values, { if (it > -0.833f) 0xFFF4F8FF.toInt() else 0xFF5B6B80.toInt() }, thickness = 3)
            ),
            xTicks = (0..3).map {
                val label = if (is24Hour) {
                    String.format(Locale.US, "%02d", it * 6)
                } else {
                    DetailSummaries.twelveHour(it * 6).replace(" ", "")
                }
                ChartTick(slots * it / 4f, label)
            },
            baseline = 0f,
            // Near the polar circles a sunset can fall after midnight, off this chart
            markers = listOfNotNull(sun.sunriseEpochSec, sun.sunsetEpochSec)
                .map { (it - dayStart) / daySpan }
                .filter { it in 0f..1f }
                .map { ChartMarker(it * slots, 0f) },
            now = now?.let { it * slots }
        )
    }
    val index = scrub.index
    Text(
        text = if (index >= 0) {
            val point = sun.curve[index.coerceAtMost(sun.curve.lastIndex)]
            val height = point.elevationDeg.roundToInt()
            "${summaries.time(point.epochSec)}: sun ${abs(height)}° " +
                if (point.elevationDeg >= 0f) "above the horizon" else "below the horizon"
        } else {
            "Hold the chart to follow the sun"
        },
        style = PixelTheme.typography.caption.copy(color = DetailColors.Muted),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    )
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        PixelChart(spec, scrub, plotHeight = 170.dp)
    }

    DetailCard(modifier = Modifier.padding(top = 8.dp), padding = 0.dp) {
        val rows = listOf(
            "First Light" to time(sun.firstLightEpochSec),
            "Sunrise" to time(sun.sunriseEpochSec),
            "Solar Noon" to time(sun.solarNoonEpochSec),
            "Sunset" to time(sun.sunsetEpochSec),
            "Last Light" to time(sun.lastLightEpochSec),
            "Total Daylight" to duration(sun.daylightSec)
        )
        rows.forEachIndexed { i, (label, value) ->
            if (i > 0) PixelDivider()
            Box(Modifier.padding(horizontal = 16.dp, vertical = 9.dp)) {
                ValueRow(label, value, valueColor = DetailColors.Muted)
            }
        }
    }

    SectionTitle(
        "Sunrise and Sunset Averages",
        "Longest day: ${duration(sun.longestDaylightSec)} on " +
            LocalDate.parse(sun.longestDaylightDate).format(DateTimeFormatter.ofPattern("d MMM", Locale.US))
    )
    DetailCard {
        sun.months.forEach { MonthRow(it, is24Hour) }
    }
    TextSection(
        "About Sunrise and Sunset",
        "Sunrise and sunset are when the top of the sun crosses a level horizon. First and last light " +
            "mark when the sky is bright enough to see outdoors without lamps, with the sun 6° below " +
            "the horizon. Hills and buildings around you can shift what you see."
    )
}

@Composable
private fun MonthRow(month: MonthSunTimes, is24Hour: Boolean) {
    val cell = LocalPixelCell.current
    val style = PixelTheme.typography.metricValue
    fun clock(minute: Int?): String {
        if (minute == null) return NO_VALUE
        val hour = minute / 60
        val rest = minute % 60
        if (is24Hour) return String.format(Locale.US, "%02d:%02d", hour, rest)
        val twelve = if (hour % 12 == 0) 12 else hour % 12
        return String.format(Locale.US, "%d:%02d %s", twelve, rest, if (hour < 12) "AM" else "PM")
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            Month.of(month.month).getDisplayName(TextStyle.SHORT, Locale.US),
            style = style,
            modifier = Modifier.width(40.dp)
        )
        val from = month.avgSunriseMinute
        val to = month.avgSunsetMinute
        val timeWidth = if (is24Hour) 48.dp else 70.dp
        // A month with no sunrise or sunset at all is polar day or polar night throughout
        val staysUp = month.polarDayCount > 0 && month.polarDayCount >= month.polarNightCount
        if (from == null && to == null) {
            Text(
                if (staysUp) "Sun stays up" else "No sunrise",
                style = style.copy(color = DetailColors.Muted),
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
        } else {
            Text(
                clock(from),
                style = style.copy(color = DetailColors.Muted),
                maxLines = 1,
                modifier = Modifier.width(timeWidth)
            )
            Canvas(Modifier.weight(1f).height(8.dp).padding(horizontal = 6.dp)) {
                val height = floor(size.height / cell / 1.5f).coerceAtLeast(2f) * cell
                val y = floor((size.height - height) / 2f / cell) * cell
                if (from != null && to != null) {
                    val x0 = floor(from / 1440f * size.width / cell) * cell
                    // A sunset after midnight runs to the right edge
                    val end = if (to > from) to else 1440
                    val x1 = floor(end / 1440f * size.width / cell) * cell
                    drawRect(DetailColors.Accent, Offset(x0, y), Size(x1 - x0, height))
                }
            }
            Text(
                clock(to),
                style = style.copy(color = DetailColors.Muted),
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.width(timeWidth)
            )
        }
    }
}

private fun duration(seconds: Long): String {
    val minutes = (seconds + 30) / 60
    return "${minutes / 60} h ${minutes % 60} min"
}
