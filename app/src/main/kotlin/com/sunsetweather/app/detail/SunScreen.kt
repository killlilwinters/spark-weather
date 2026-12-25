package com.sunsetweather.app.detail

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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunsetweather.core.model.MonthSunTimes
import com.sunsetweather.core.model.SunDayState
import com.sunsetweather.core.model.SunDetails
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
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

    val scrub = remember { ScrubState() }
    val index = scrub.index
    val headline: String
    val caption: String
    if (index >= 0) {
        val point = sun.curve[index.coerceAtMost(sun.curve.lastIndex)]
        headline = summaries.time(point.epochSec)
        val side = if (point.elevationDeg >= 0f) "above" else "below"
        caption = "Sun ${abs(point.elevationDeg.roundToInt())}° $side the horizon"
    } else {
        headline = when (sun.state) {
            SunDayState.POLAR_DAY -> "Sun stays up"
            SunDayState.POLAR_NIGHT -> "No sunrise"
            SunDayState.NORMAL -> time(if (showSunset) set else rise)
        }
        val daylight = "Total daylight: ${duration(sun.daylightSec)}"
        // The sheet is titled for the sunrise, so only a sunset needs naming
        caption = if (showSunset && sun.state == SunDayState.NORMAL) "Sunset · $daylight" else daylight
    }
    val event = if (showSunset) "Sunset" else "Sunrise"

    Column(
        Modifier
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp)
            .semantics(mergeDescendants = true) {
                if (index < 0 && sun.state == SunDayState.NORMAL) contentDescription = "$event at $headline. $caption"
            }
    ) {
        Text(withSmallUnit(headline), style = HeadlineStyle.copy(fontSize = 36.sp, lineHeight = 42.sp))
        Text(caption, style = SheetText.subtitle, maxLines = 1)
    }

    val spec = remember(sun, is24Hour, nowSec / 60) {
        val slots = sun.curve.size - 1
        val values = FloatArray(sun.curve.size) { sun.curve[it].elevationDeg }
        val peak = (values.maxOrNull() ?: 0f).coerceAtLeast(1f)
        fun elevation(slot: Float): Float {
            val from = slot.toInt().coerceIn(0, values.lastIndex)
            val to = (from + 1).coerceAtMost(values.lastIndex)
            return values[from] + (values[to] - values[from]) * (slot - from)
        }
        fun marker(epochSec: Long, kind: MarkerKind): ChartMarker? {
            val slot = (epochSec - dayStart) / daySpan * slots
            // Near the polar circles a time can fall after midnight, off this chart
            return if (slot < 0f || slot > slots) null else ChartMarker(slot, elevation(slot), kind = kind)
        }
        ChartSpec(
            slots = slots,
            // One scale all year, so the winter arc is low and the summer one high
            min = -90f,
            max = 95f,
            lines = listOf(
                ChartLine(
                    values,
                    { height ->
                        if (height > HORIZON_DEG) {
                            mixArgb(0xFF8E939B.toInt(), 0xFFF4F8FF.toInt(), height / peak)
                        } else {
                            mixArgb(0xFF5A5E66.toInt(), 0xFF3A3D45.toInt(), -height / 50f)
                        }
                    },
                    width = 4f
                )
            ),
            yTicks = listOf(-90f, -60f, -30f, 30f, 60f).map { ChartTick(it, "") },
            xTicks = (0..3).map {
                val label = if (is24Hour) {
                    String.format(Locale.US, "%02d", it * 6)
                } else {
                    DetailSummaries.twelveHour(it * 6).replace(" ", "")
                }
                ChartTick(slots * it / 4f, label)
            },
            baseline = 0f,
            skyAbove = 0f,
            hasAxis = false,
            markers = listOfNotNull(
                sun.firstLightEpochSec?.let { marker(it, MarkerKind.DOT) },
                sun.lastLightEpochSec?.let { marker(it, MarkerKind.DOT) },
                now?.let { marker(dayStart + (it * daySpan).toLong(), MarkerKind.SUN) }
            )
        )
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = SheetMargin).pixelFrame(ChartRaster.FRAME_RADIUS_DP.dp)) {
        PixelChart(
            spec,
            scrub,
            plotHeight = 272.dp,
            description = "The sun's height over the day, with the horizon across it. Hold to follow the sun."
        )
        val rows = listOf(
            "First Light" to time(sun.firstLightEpochSec),
            "Sunrise Today" to time(sun.sunriseEpochSec),
            "Sunset Today" to time(sun.sunsetEpochSec),
            "Last Light" to time(sun.lastLightEpochSec),
            "Total Daylight" to duration(sun.daylightSec)
        )
        rows.forEach { (label, value) ->
            PixelDivider()
            Row(
                modifier = Modifier.fillMaxWidth().height(SheetRowHeight).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, style = SheetText.row, modifier = Modifier.weight(1f))
                Text(withSmallPeriod(value), style = SheetText.row.copy(color = DetailColors.Muted))
            }
        }
    }

    SectionTitle(
        "Sunrise and Sunset Averages",
        "Longest daylight: ${duration(sun.longestDaylightSec)} on " +
            LocalDate.parse(sun.longestDaylightDate).format(DateTimeFormatter.ofPattern("d MMM", Locale.US))
    )
    DetailCard(padding = 0.dp) {
        sun.months.forEachIndexed { i, month ->
            if (i > 0) RowRule()
            MonthRow(month, is24Hour)
        }
    }
    TextSection(
        "About Sunrise and Sunset",
        "Sunrise and sunset are when the top of the sun crosses a level horizon. First and last light " +
            "mark when the sky is bright enough to see outdoors without lamps, with the sun 6° below " +
            "the horizon. Hills and buildings around you can shift what you see."
    )
}

/** The elevation of the sun's centre when its top edge meets the horizon. */
private const val HORIZON_DEG = -0.833f

@Composable
private fun MonthRow(month: MonthSunTimes, is24Hour: Boolean) {
    val style = SheetText.row.copy(color = DetailColors.Muted)
    fun clock(minute: Int?): String {
        if (minute == null) return NO_VALUE
        val hour = minute / 60
        val rest = minute % 60
        if (is24Hour) return String.format(Locale.US, "%02d:%02d", hour, rest)
        val twelve = if (hour % 12 == 0) 12 else hour % 12
        return String.format(Locale.US, "%d:%02d %s", twelve, rest, if (hour < 12) "AM" else "PM")
    }
    Row(
        Modifier.fillMaxWidth().height(SheetRowHeight).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            Month.of(month.month).getDisplayName(TextStyle.SHORT, Locale.US),
            style = SheetText.row,
            modifier = Modifier.width(MonthWidth)
        )
        val from = month.avgSunriseMinute
        val to = month.avgSunsetMinute
        val timeWidth = if (is24Hour) 50.dp else 62.dp
        // A month with no sunrise or sunset at all is polar day or polar night throughout
        val staysUp = month.polarDayCount > 0 && month.polarDayCount >= month.polarNightCount
        if (from == null && to == null) {
            Text(
                if (staysUp) "Sun stays up" else "No sunrise",
                style = style,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
        } else {
            Text(
                withSmallPeriod(clock(from)),
                style = style,
                textAlign = TextAlign.End,
                maxLines = 1,
                modifier = Modifier.width(timeWidth)
            )
            RowBar(Modifier.weight(1f)) {
                if (from != null && to != null) {
                    // A sunset after midnight runs to the right edge
                    span(from / 1440f, (if (to > from) to else 1440) / 1440f, DetailColors.Accent)
                }
            }
            Text(
                withSmallPeriod(clock(to)),
                style = style,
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
