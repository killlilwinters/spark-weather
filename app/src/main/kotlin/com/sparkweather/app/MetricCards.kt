package com.sparkweather.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sparkweather.app.detail.NO_VALUE
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.app.detail.withSmallPeriod
import com.sparkweather.core.data.WmoCodeMapper
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.AstronomyInfo
import com.sparkweather.core.model.CurrentWeatherMetrics
import com.sparkweather.core.model.SunEvent
import com.sparkweather.core.shaders.LocalGlassBackdrop
import com.sparkweather.core.shaders.PinnedCardColumn
import com.sparkweather.core.shaders.PixelLiquidGlassCard
import com.sparkweather.core.shaders.PixelMoon3D
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Measures of the iPhone's square cards, in dp from their edges. */
internal object MetricCardStyle {
    val Side = 16.dp
    val Top = 8.dp
    val Bottom = 12.dp

    /** Around the title of a card that has folded under the page's header, where 36 dp are left of it. */
    val FoldedPadding = 18.dp
    val Inset = Modifier.padding(horizontal = Side)

    /** A [space] between lines of a square card, less on a phone too narrow for all of its lines. */
    @Composable
    fun gap(space: Dp): Dp {
        val phone = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
        return space * ((phone.value - 352f) / 32f).coerceIn(0.25f, 1f)
    }
}

/** Text of the square cards at the iPhone's sizes; use it with [snug]. */
internal object MetricText {
    private val exactLines = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

    val number: TextStyle
        @Composable get() = PixelTheme.typography.metricValueLarge.copy(fontSize = 33.sp, lineHeight = 36.sp, lineHeightStyle = exactLines)

    val second: TextStyle
        @Composable get() = PixelTheme.typography.metricValueLarge.copy(fontSize = 20.sp, lineHeight = 24.sp, lineHeightStyle = exactLines)

    val note: TextStyle
        @Composable get() = PixelTheme.typography.body.copy(
            fontSize = 15.sp,
            lineHeight = 18.sp,
            lineHeightStyle = exactLines,
            // Japanese and Korean break between phrases and not inside a word
            lineBreak = LineBreak.Simple.copy(wordBreak = LineBreak.WordBreak.Phrase),
            color = PixelWeatherPalette.TextPrimary
        )
}

/** This style, set smaller where [text] would not fit into [room]: a narrow phone, a long unit, large text. */
@Composable
internal fun TextStyle.fittedTo(text: String, room: Dp): TextStyle {
    val measurer = rememberTextMeasurer()
    val roomPx = with(LocalDensity.current) { room.toPx() }
    return remember(text, this, roomPx) {
        val width = measurer.measure(text, this, maxLines = 1, softWrap = false).size.width
        val scale = (roomPx / (width + 1)).coerceAtMost(1f)
        if (width <= roomPx) this else copy(fontSize = fontSize * scale, letterSpacing = if (letterSpacing.isSp) letterSpacing * scale else letterSpacing)
    }
}

/** The same for text of several lines: in small steps, until all of it stands on [maxLines]. */
@Composable
internal fun TextStyle.fittedTo(text: String, room: Dp, maxLines: Int): TextStyle {
    val measurer = rememberTextMeasurer()
    val width = with(LocalDensity.current) { Constraints(maxWidth = room.roundToPx()) }
    return remember(text, this, width, maxLines) {
        NoteScales.map { copy(fontSize = fontSize * it) }
            .firstOrNull { measurer.measure(text, it, constraints = width).lineCount <= maxLines }
            ?: copy(fontSize = fontSize * NoteScales.last())
    }
}

/** Below four fifths a note would be hard to read, and is cut off instead. */
private val NoteScales = listOf(1f, 0.95f, 0.9f, 0.85f, 0.8f)

/** Takes away what Compose adds above and below text whose lines are closer than the font's own. */
@Composable
internal fun Modifier.snug(style: TextStyle): Modifier {
    val line = with(LocalDensity.current) { style.lineHeight.toPx() }
    return layout { measurable, constraints ->
        // Without a limit, or the untrimmed height would cost the last line
        val text = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val height = ((text.height / line).toInt().coerceAtLeast(1) * line).roundToInt()
        layout(text.width, height) { text.place(0, (height - text.height) / 2) }
    }
}

/** A square glass card with a [title]; [body] reaches the card's sides and pads itself. */
@Composable
internal fun MetricCard(
    icon: String,
    title: String,
    modifier: Modifier,
    body: @Composable ColumnScope.() -> Unit
) {
    PixelLiquidGlassCard(cornerRadius = 28.dp, modifier = modifier.aspectRatio(1f)) {
        PinnedCardColumn(
            header = {
                Box(Modifier.padding(horizontal = MetricCardStyle.Side)) { BentoHeader(iconType = icon, title = title) }
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(top = MetricCardStyle.Top, bottom = MetricCardStyle.Bottom),
            fillBody = true,
            headerPadding = MetricCardStyle.FoldedPadding,
            body = body
        )
    }
}

@Composable
private fun CardNumber(text: AnnotatedString) {
    Spacer(Modifier.height(MetricCardStyle.gap(10.dp)))
    Text(text = text, style = MetricText.number, maxLines = 1, softWrap = false, modifier = MetricCardStyle.Inset.snug(MetricText.number))
}

@Composable
internal fun CardNumber(text: String) = CardNumber(AnnotatedString(text))

@Composable
private fun CardNote(text: String, maxLines: Int = 2) =
    BoxWithConstraints(MetricCardStyle.Inset) {
        Text(
            text = text,
            style = MetricText.note.fittedTo(text, maxWidth, maxLines),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.snug(MetricText.note)
        )
    }

/** "Sunset: 9:01 PM" on one line, whose time must never be cut off. */
@Composable
private fun EventNote(text: String, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Start) =
    BoxWithConstraints(MetricCardStyle.Inset.then(modifier)) {
        Text(
            text = withSmallPeriod(text),
            style = MetricText.note.fittedTo(text, maxWidth),
            maxLines = 1,
            softWrap = false,
            textAlign = textAlign,
            modifier = modifier.snug(MetricText.note)
        )
    }

@Composable
internal fun FeelsLikeBentoCard(metrics: CurrentWeatherMetrics, units: UnitFormat, modifier: Modifier = Modifier) {
    val strings = rememberAppStrings()
    val feels = metrics.feelsLikeC?.toFloat()
    val actual = metrics.tempC?.toFloat()
    MetricCard(icon = "thermo", title = stringResource(R.string.card_feels_like_title), modifier = modifier) {
        CardNumber(units.temp(feels))
        Text(
            text = stringResource(R.string.card_feels_like_actual, units.temp(actual)),
            style = MetricText.second.copy(color = PixelWeatherPalette.TextMuted),
            maxLines = 1,
            modifier = MetricCardStyle.Inset.snug(MetricText.second)
        )
        Spacer(Modifier.height(MetricCardStyle.gap(6.dp)))
        if (feels != null && actual != null) {
            FeltDifference(units.tempDifference(feels, actual), feels - actual, MetricCardStyle.Inset)
        }
        Spacer(Modifier.weight(1f))
        CardNote(MetricNotes.feelsLike(metrics, strings))
    }
}

/** How far the felt temperature lies from the real one, which is the white tick. */
@Composable
private fun FeltDifference(shown: Int, differenceC: Float, modifier: Modifier) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth().height(FeltBar.Height).clearAndSetSemantics { }) {
        val pill = FeltBar.pillWidth(shown)
        val centre = FeltBar.pillCentre(maxWidth.value, pill, differenceC)
        CellPicture(Modifier.fillMaxSize(), shown, differenceC, maxWidth) {
            feltBar(centre, pill, isColder = shown < 0)
        }
        if (centre != null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.offset(x = (centre - pill / 2f).dp).width(pill.dp).fillMaxHeight()
            ) {
                Text(
                    text = "${if (shown < 0) "↓" else "↑"}${abs(shown)}°",
                    style = PixelTheme.typography.metricValue.copy(fontSize = 13.sp, lineHeight = 16.sp),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/** Measures of the difference bar, in dp. */
internal object FeltBar {
    val Height = 17.dp
    const val TICK = 2f

    fun pillWidth(shown: Int): Float = if (abs(shown) < 10) 30f else 36f

    /** Middle of the pill on a bar [width] long, or null when there is no difference to show. */
    fun pillCentre(width: Float, pill: Float, differenceC: Float): Float? {
        if (abs(differenceC) < 0.5f) return null
        val away = (22f + 7.3f * abs(differenceC)).coerceAtMost(width - pill / 2f)
        return if (differenceC < 0f) width - away else away
    }
}

private fun CellRaster.feltBar(pillCentre: Float?, pill: Float, isColder: Boolean) {
    val track = cells(4f).coerceAtLeast(2)
    val top = (height - track) / 2
    bar(0, top, width, track, track / 2, ForecastChartStyle.NIGHT)
    val tickWide = cells(FeltBar.TICK).coerceAtLeast(1)
    val tickHigh = cells(9f)
    val tickX = if (pillCentre == null) (width - tickWide) / 2 else if (isColder) width - tickWide else 0
    if (pillCentre != null) {
        val argb = if (isColder) FeltColder else FeltWarmer
        val middle = cells(pillCentre)
        val gap = tickWide + cells(1f).coerceAtLeast(1)
        if (isColder) bar(middle, top, width - gap - middle, track, 0, argb) else bar(gap, top, middle - gap, track, 0, argb)
        val w = cells(pill)
        bar((middle - w / 2).coerceIn(0, max(0, width - w)), 0, w, height, height / 2, argb)
    }
    // The track stands back from the tick, so it is seen on its own
    clear(tickX - 1, 0, tickWide + 2, height, 0)
    bar(tickX, (height - tickHigh) / 2, tickWide, tickHigh, 0, ForecastChartStyle.SNOW)
}

private const val FeltColder = 0xFF51C0F6.toInt()
private const val FeltWarmer = 0xFFD9702E.toInt()

@Composable
internal fun UvIndexBentoCard(metrics: CurrentWeatherMetrics, modifier: Modifier = Modifier) {
    val strings = rememberAppStrings()
    val uv = metrics.uvIndex?.roundToInt()
    MetricCard(icon = "uv", title = stringResource(R.string.card_uv_title), modifier = modifier) {
        CardNumber(uv?.toString() ?: NO_VALUE)
        val category = uv?.let { stringResource(uvCategoryRes(it)) }.orEmpty()
        Text(text = category, style = MetricText.second, maxLines = 1, modifier = MetricCardStyle.Inset.snug(MetricText.second))
        Spacer(Modifier.height(MetricCardStyle.gap(20.dp)))
        SpectrumBar(fraction = metrics.uvIndex?.let { it / 11f }, colors = UvGradientColors, modifier = MetricCardStyle.Inset)
        Spacer(Modifier.weight(1f))
        CardNote(MetricNotes.uv(metrics.uvIndex, metrics.uvMaxToday, strings))
    }
}

/** A colour scale with a white dot in a gap at [fraction] of it, and none where that is not known. */
@Composable
internal fun SpectrumBar(fraction: Float?, colors: List<Color>, modifier: Modifier = Modifier) {
    CellPicture(modifier.fillMaxWidth().height(6.dp), fraction, colors) {
        val shape = CellRaster(width, height, perDp).apply { bar(0, 0, width, height, height / 2, -1) }
        for (x in 0 until width) {
            // Two cells to a step, so the scale is made of pixels too
            val at = (x / 2 * 2) / (width - 1f).coerceAtLeast(1f) * (colors.size - 1)
            val i = at.toInt().coerceIn(0, colors.size - 2)
            val argb = mixArgb(colors[i].toArgb(), colors[i + 1].toArgb(), at - i)
            for (y in 0 until height) if (shape.pixels[y * width + x] != 0) put(x, y, argb)
        }
        if (fraction != null) dotInGap(fraction.coerceIn(0f, 1f))
    }
}

@Composable
internal fun PrecipitationBentoCard(
    todayMm: Float?,
    tomorrowMm: Float?,
    units: UnitFormat,
    modifier: Modifier = Modifier
) {
    val strings = rememberAppStrings()
    MetricCard(icon = "drop", title = stringResource(R.string.card_precip_title), modifier = modifier) {
        CardNumber(units.precipAmount(todayMm))
        Text(text = stringResource(R.string.today), style = MetricText.second, maxLines = 1, modifier = MetricCardStyle.Inset.snug(MetricText.second))
        Spacer(Modifier.weight(1f))
        CardNote(MetricNotes.precipitation(tomorrowMm, units, strings))
    }
}

@Composable
internal fun HumidityBentoCard(metrics: CurrentWeatherMetrics, units: UnitFormat, modifier: Modifier = Modifier) {
    val strings = rememberAppStrings()
    MetricCard(icon = "humidity", title = stringResource(R.string.card_humidity_title), modifier = modifier) {
        CardNumber(metrics.humidityPct?.let(strings::percent) ?: NO_VALUE)
        Spacer(Modifier.weight(1f))
        CardNote(MetricNotes.dewPoint(metrics.dewPointC, units, strings))
    }
}

@Composable
internal fun VisibilityBentoCard(metrics: CurrentWeatherMetrics, units: UnitFormat, modifier: Modifier = Modifier) {
    val strings = rememberAppStrings()
    MetricCard(icon = "visibility", title = stringResource(R.string.card_visibility_title), modifier = modifier) {
        CardNumber(units.distanceText(metrics.visibilityKm))
        Spacer(Modifier.weight(1f))
        CardNote(MetricNotes.visibility(metrics.visibilityKm, strings), maxLines = 4)
    }
}

@Composable
internal fun MoonPhaseBentoCard(
    astronomy: AstronomyInfo,
    timezoneId: String,
    isSouthernHemisphere: Boolean,
    modifier: Modifier = Modifier
) {
    val strings = rememberAppStrings()
    val px = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val is24Hour = rememberIs24Hour()
    MetricCard(
        icon = "moon",
        title = strings.displayMoonPhase(astronomy.moonPhaseName).uppercase(strings.locale),
        modifier = modifier
    ) {
        PixelMoon3D(
            phase = astronomy.moonPhase,
            pixelSizePx = px,
            rollRad = astronomy.moonTiltRad,
            isSouthernHemisphere = isSouthernHemisphere,
            showAtmosphereGlow = true,
            modifier = MetricCardStyle.Inset.fillMaxWidth().weight(1f)
        )
        EventNote(
            moonEventText(astronomy, zoneOf(timezoneId), is24Hour, strings),
            Modifier.fillMaxWidth(),
            TextAlign.Center
        )
    }
}

/** The Moon's next rise or set: "Moonset: 9:01 AM". */
internal fun moonEventText(astronomy: AstronomyInfo, zone: ZoneId, is24Hour: Boolean, strings: AppStrings): String {
    val at = astronomy.nextMoonEventEpochSec ?: return ""
    val res = if (astronomy.nextMoonEventIsSet) R.string.card_moon_set_note else R.string.card_moon_rise_note
    return strings.get(res, clockLabel(at, zone, is24Hour))
}

@Composable
internal fun SunPathBentoCard(
    astronomy: AstronomyInfo,
    events: List<SunEvent>,
    timezoneId: String,
    modifier: Modifier = Modifier
) {
    val strings = rememberAppStrings()
    val is24Hour = rememberIs24Hour()
    val epochMinute by rememberEpochMinute()
    val card = remember(astronomy, events, timezoneId, epochMinute, is24Hour, strings) {
        SunCard.of(astronomy, events, zoneOf(timezoneId), epochMinute * 60, is24Hour, strings)
    }
    MetricCard(
        icon = if (card.isUp) "sunset" else "sunrise",
        title = stringResource(if (card.isUp) R.string.card_sunset_title else R.string.card_sunrise_title),
        modifier = modifier
    ) {
        CardNumber(withSmallPeriod(card.time))
        // From edge to edge of the card
        CellPicture(Modifier.fillMaxWidth().weight(1f), card) { sunPath(card) }
        EventNote(card.note)
    }
}

/**
 * What the sun card shows. [horizon] is the height of the horizon on the sun's curve, -1 at its lowest
 * and 1 at its highest; [noon] and [now] are shares of the day.
 */
internal data class SunCard(
    val isUp: Boolean,
    val time: String,
    val note: String,
    val horizon: Float,
    val noon: Float,
    val now: Float
) {
    fun height(share: Float): Float = cos(2f * PI.toFloat() * (share - noon))

    companion object {
        fun of(
            astronomy: AstronomyInfo,
            events: List<SunEvent>,
            zone: ZoneId,
            nowSec: Long,
            is24Hour: Boolean,
            strings: AppStrings
        ): SunCard {
            val now = Instant.ofEpochSecond(nowSec).atZone(zone).toLocalTime().toSecondOfDay() / 86_400f
            val rise = minutesOf(astronomy.sunriseTime)
            val set = minutesOf(astronomy.sunsetTime)
            if (rise == null || set == null) {
                val isUp = astronomy.solarElevationDeg > 0f
                return SunCard(
                    isUp = isUp,
                    time = "--:--",
                    note = strings.get(if (isUp) R.string.card_sun_up_all_day else R.string.card_sun_down_all_day),
                    horizon = if (isUp) -0.9f else 0.9f,
                    noon = 0.5f,
                    now = now
                )
            }
            val riseShare = rise / 1440f
            // A sunset after midnight belongs to the day that began with the sunrise
            val setShare = (if (set < rise) set + 1440 else set) / 1440f
            val next = events.sortedBy { it.epochSec }.firstOrNull { it.epochSec > nowSec }
            val isUp = next?.let { !it.isSunrise } ?: (now in riseShare..setShare)
            val other = when {
                next == null -> null
                next.isSunrise -> events.filter { !it.isSunrise && it.epochSec > next.epochSec }.minByOrNull { it.epochSec }
                else -> events.filter { it.isSunrise && it.epochSec < next.epochSec }.maxByOrNull { it.epochSec }
            }
            fun label(event: SunEvent?, stored: String) =
                event?.let { clockLabel(it.epochSec, zone, is24Hour) } ?: clockLabel(stored, is24Hour)
            val noon = (riseShare + setShare) / 2f
            return SunCard(
                isUp = isUp,
                time = label(next, if (isUp) astronomy.sunsetTime else astronomy.sunriseTime),
                note = if (isUp) {
                    strings.get(R.string.card_sun_sunrise_note, label(other, astronomy.sunriseTime))
                } else {
                    strings.get(R.string.card_sun_sunset_note, label(other, astronomy.sunsetTime))
                },
                horizon = cos(2f * PI.toFloat() * (riseShare - noon)),
                noon = noon,
                now = now
            )
        }
    }
}

/** The sun's way over the day, bright above the horizon and dark below, with the sun where it is now. */
internal fun CellRaster.sunPath(card: SunCard) {
    val thick = cells(4f).coerceAtLeast(2)
    val dot = cells(10f).coerceAtLeast(4)
    val top = cells(4f)
    val amplitude = ((height - top - dot) / 2f).coerceAtLeast(1f)
    fun row(level: Float) = (top + thick / 2 + amplitude * (1f - level)).roundToInt()
    val horizon = row(card.horizon)
    var last = row(card.height(0f))
    for (x in 0 until width) {
        val line = row(card.height((x + 0.5f) / width))
        val from = min(last, line) - thick / 2
        val to = max(last, line) - thick / 2 + thick
        for (y in from until to) put(x, y, if (y < horizon) SunCurveUp else SunCurveDown)
        last = line
    }
    bar(0, horizon, width, cells(1f).coerceAtLeast(1), 0, SunHorizon)

    val x = ((card.now * width).roundToInt() - dot / 2).coerceIn(1, max(1, width - dot - 1))
    val y = (row(card.height((x + dot / 2f) / width)) - dot / 2).coerceIn(0, max(0, height - dot))
    clear(x, y, dot, dot, dot / 2)
    bar(x, y, dot, dot, dot / 2, if (card.isUp) SunFill else SunFillDown)
    ring(x, y, dot, dot, dot / 2, 1, ForecastChartStyle.SNOW)
}

private const val SunCurveUp = 0x99C6D3E0.toInt()
private const val SunCurveDown = 0x59060C14
private const val SunHorizon = 0xB3B5C7D9.toInt()
private const val SunFill = 0xFFFFD54F.toInt()
private const val SunFillDown = 0xFF1A2230.toInt()

/** The sentences at the foot of the cards. */
internal object MetricNotes {
    fun feelsLike(metrics: CurrentWeatherMetrics, strings: AppStrings): String {
        val felt = metrics.feelsLikeC ?: return strings.get(R.string.note_not_saved)
        val difference = felt - (metrics.tempC ?: return strings.get(R.string.note_not_saved))
        return strings.get(
            when {
                difference <= -2 && (metrics.windSpeedMs ?: 0f) >= 2f -> R.string.note_feels_wind_colder
                difference <= -2 -> R.string.note_feels_colder
                difference >= 2 && (metrics.humidityPct ?: 0) >= 60 -> R.string.note_feels_humidity_warmer
                difference >= 2 -> R.string.note_feels_warmer
                else -> R.string.note_feels_similar
            }
        )
    }

    fun dewPoint(celsius: Int?, units: UnitFormat, strings: AppStrings): String =
        celsius?.let { strings.get(R.string.note_dew_point, units.temp(it.toFloat())) }
            ?: strings.get(R.string.note_not_saved)

    fun uv(now: Float?, peak: Float?, strings: AppStrings): String {
        if (now == null) return strings.get(R.string.note_not_saved)
        val highest = max(now, peak ?: return "").roundToInt()
        return if (highest <= 2) {
            strings.get(R.string.note_uv_low_all_day)
        } else {
            strings.get(R.string.note_uv_peak_today, highest)
        }
    }

    fun precipitation(tomorrowMm: Float?, units: UnitFormat, strings: AppStrings): String = when {
        tomorrowMm == null -> ""
        tomorrowMm <= 0f -> strings.get(R.string.note_precip_none_tomorrow)
        // The unit stays on the line of its number
        else -> strings.get(R.string.note_precip_expected_tomorrow, units.precipAmount(tomorrowMm).replace(' ', '\u00a0'))
    }

    fun visibility(km: Float?, strings: AppStrings): String = when {
        km == null -> strings.get(R.string.note_not_saved)
        km >= 20f -> strings.get(R.string.note_visibility_perfect)
        km >= 10f -> strings.get(R.string.note_visibility_clear)
        km >= 4f -> strings.get(R.string.note_visibility_light_haze)
        km >= 1f -> strings.get(R.string.note_visibility_haze_rain)
        else -> strings.get(R.string.note_visibility_fog)
    }
}

internal val UvGradientColors = listOf(
    Color(0xFF4CE07A),
    Color(0xFFFFE055),
    Color(0xFFFF9640),
    Color(0xFFE84A5F),
    Color(0xFFB56BFF)
)
