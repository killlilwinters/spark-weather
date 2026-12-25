package com.sparkweather.app.detail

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sparkweather.app.AppStrings
import com.sparkweather.app.R
import com.sparkweather.app.formatShortMonth
import com.sparkweather.app.rememberAppStrings
import com.sparkweather.core.model.MonthSunTimes
import com.sparkweather.core.model.SunDayState
import com.sparkweather.core.model.SunDetails
import java.time.Month
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Whether the next thing the sun does is set. */
internal fun SunDetails.isUpAt(epochSec: Long): Boolean {
    val rise = sunriseEpochSec ?: return false
    val set = sunsetEpochSec ?: return false
    return epochSec in rise until set
}

/** The sun's path today, the light times and how sunrise and sunset move over the year. */
@Composable
internal fun SunScreen(sun: SunDetails, summaries: DetailSummaries, is24Hour: Boolean, nowSec: Long) {
    val strings = rememberAppStrings()
    val unitRules = rememberUnitTextRules()
    fun time(epoch: Long?) = epoch?.let(summaries::time) ?: NO_VALUE

    // The curve runs from local midnight to the next, in equal steps
    val dayStart = sun.curve.first().epochSec
    val daySpan = (sun.curve.last().epochSec - dayStart).toFloat()
    val now = ((nowSec - dayStart) / daySpan).takeIf { it >= 0f && it < 1f }
    val rise = sun.sunriseEpochSec
    val set = sun.sunsetEpochSec
    val showSunset = sun.isUpAt(nowSec)

    val scrub = remember { ScrubState() }
    val heights = remember(sun) { FloatArray(sun.curve.size) { sun.curve[it].elevationDeg } }
    val headline: String
    val caption: String
    if (scrub.isActive) {
        headline = summaries.time(dayStart + (scrub.position / (heights.size - 1) * daySpan).toLong())
        val height = curveAt(heights, scrub.position)
        caption = stringResource(
            if (height >= 0f) R.string.sun_scrub_above else R.string.sun_scrub_below,
            abs(height.roundToInt())
        )
    } else {
        headline = when (sun.state) {
            SunDayState.POLAR_DAY -> stringResource(R.string.sun_stays_up)
            SunDayState.POLAR_NIGHT -> stringResource(R.string.sun_no_sunrise)
            SunDayState.NORMAL -> time(if (showSunset) set else rise)
        }
        caption = stringResource(R.string.sun_total_daylight_caption, duration(sun.daylightSec, strings))
    }
    val event = stringResource(if (showSunset) R.string.detail_metric_sunset else R.string.detail_metric_sunrise)
    val headlineCd = if (!scrub.isActive && sun.state == SunDayState.NORMAL) {
        stringResource(R.string.sun_headline_cd, event, headline, caption)
    } else {
        null
    }

    Column(
        Modifier
            .padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 14.dp)
            .semantics(mergeDescendants = true) {
                if (headlineCd != null) contentDescription = headlineCd
            }
    ) {
        Text(unitRules.withSmallUnit(headline), style = HeadlineStyle.copy(fontSize = 36.sp, lineHeight = 42.sp))
        Text(unitRules.withSmallPeriods(caption), style = SheetText.subtitle, maxLines = 1)
    }

    val spec = remember(sun, is24Hour, nowSec / 60) {
        val slots = sun.curve.size - 1
        val values = heights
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
            axisWidth = 0.dp,
            framed = true,
            markers = listOfNotNull(
                now?.let { marker(dayStart + (it * daySpan).toLong(), MarkerKind.SUN) }
            ) + Twilights.flatMap { (depth, color) ->
                crossings(values, depth).map { ChartMarker(it, depth, kind = MarkerKind.DOT, color = color) }
            }
        )
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = SheetMargin).pixelFrame(ChartRaster.FRAME_RADIUS_DP.dp)) {
        PixelChart(
            spec,
            scrub,
            plotHeight = 272.dp,
            description = stringResource(R.string.sun_chart_cd)
        )
        val rows = listOf(
            stringResource(R.string.sun_row_first_light) to time(sun.firstLightEpochSec),
            stringResource(R.string.sun_row_sunrise_today) to time(sun.sunriseEpochSec),
            stringResource(R.string.sun_row_sunset_today) to time(sun.sunsetEpochSec),
            stringResource(R.string.sun_row_last_light) to time(sun.lastLightEpochSec),
            stringResource(R.string.sun_row_total_daylight) to duration(sun.daylightSec, strings)
        )
        rows.forEach { (label, value) ->
            PixelDivider()
            Row(
                modifier = Modifier.fillMaxWidth().height(SheetRowHeight).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, style = SheetText.row, modifier = Modifier.weight(1f))
                Text(unitRules.withSmallPeriods(value), style = SheetText.row.copy(color = DetailColors.Muted))
            }
        }
    }

    Column(Modifier.padding(start = HeadingInset, end = SheetMargin, top = 28.dp, bottom = 12.dp)) {
        Text(stringResource(R.string.sun_averages_title), style = SheetText.heading)
        Text(
            unitRules.withSmallPeriods(
                stringResource(
                    R.string.sun_longest_daylight,
                    duration(sun.longestDaylightSec, strings),
                    shortDate(sun.longestDaylightDate, strings.locale)
                )
            ),
            style = SheetText.subtitle
        )
    }
    // From the earliest sunrise of the year to the latest sunset
    val earliest = sun.months.mapNotNull { it.avgSunriseMinute }.minOrNull() ?: 0
    val latest = sun.months.mapNotNull { it.avgSunsetMinute }.maxOrNull()?.takeIf { it > earliest } ?: 1440
    DetailCard(padding = 0.dp) {
        sun.months.forEachIndexed { i, month ->
            if (i > 0) RowRule()
            MonthRow(month, earliest, latest, is24Hour, strings.locale)
        }
    }
}

/** How far the sun is below the horizon at the end of each twilight, with the dot that marks it. */
private val Twilights = listOf(-6f to 0xFFAFAFB3.toInt(), -12f to 0xFF8E8E92.toInt(), -18f to 0xFF6E6E72.toInt())

/** Where [values] pass through [level], in slots. */
internal fun crossings(values: FloatArray, level: Float): List<Float> = buildList {
    for (i in 0 until values.lastIndex) {
        val from = values[i] - level
        val to = values[i + 1] - level
        if (from != to && from * to <= 0f && to != 0f) add(i + from / (from - to))
    }
}

/** The elevation of the sun's centre when its top edge meets the horizon. */
private const val HORIZON_DEG = -0.833f

@Composable
private fun MonthRow(month: MonthSunTimes, earliest: Int, latest: Int, is24Hour: Boolean, locale: Locale) {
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
            formatShortMonth(Month.of(month.month), locale),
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
                stringResource(if (staysUp) R.string.sun_stays_up else R.string.sun_no_sunrise),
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
                    val whole = (latest - earliest).toFloat()
                    span((from - earliest) / whole, ((if (to > from) to else latest) - earliest) / whole, DetailColors.Accent)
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

private fun duration(seconds: Long, strings: AppStrings): String {
    val minutes = (seconds + 30) / 60
    return strings.get(R.string.sun_duration, minutes / 60, minutes % 60)
}
