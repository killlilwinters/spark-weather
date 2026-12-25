package com.sparkweather.app.detail

import android.text.format.DateFormat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.sparkweather.app.AppStrings
import com.sparkweather.app.R
import com.sparkweather.app.formatDayAndMonth
import com.sparkweather.app.formatEventDate
import com.sparkweather.app.rememberAppStrings
import com.sparkweather.app.titleFirst
import com.sparkweather.app.titleRes
import com.sparkweather.core.data.PreferencesRepository
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.MoonPhaseEvent
import com.sparkweather.core.model.MoonPhaseKind
import com.sparkweather.core.model.WeatherSnapshot
import com.sparkweather.core.shaders.FinePixels
import com.sparkweather.core.shaders.PixelLiquidGlassCircleButton
import com.sparkweather.core.shaders.PixelMoon3D
import com.sparkweather.core.shaders.PixelQuantizedBox
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private const val MISSING = "--"

private val HeaderHeight = 354.dp
private val CompactHeaderHeight = 280.dp
private val MoonSize = 226.dp
private val MoonCentreY = 156.dp
private val CompactMoonCentreY = 104.dp
private const val COMPACT_MOON_SCALE = 0.6f
private val TitleTop = 302.dp
private val CompactTitleTop = 189.dp
private val DateGap = 28.dp
private val StatsGap = 34.dp

/** Centres the 44 dp button between the Moon's name and the date. */
private val ReturnButtonTop = TitleTop + 5.dp

/** The quantizer repeats its outermost pixels, so glyphs must not touch the edge of its box. */
private val QuantizeMargin = 4.dp

/**
 * The Moon at any moment of the surrounding year. The dial and the calendar both move one
 * [MoonTimeline]; the Moon and the dial follow it while drawing, text follows it tick by tick.
 *
 * The header floats over an ordinary vertical scroll and has no pointer input of its own, so every
 * vertical drag reaches the scroll and, at the top, whatever nested scroll surrounds the sheet.
 */
@Composable
internal fun MoonDetailSheet(snapshot: WeatherSnapshot, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val strings = rememberAppStrings()
    val prefsRepository = remember(context) { PreferencesRepository(context.applicationContext) }
    val prefs by prefsRepository.preferences.collectAsState(initial = AppPreferences())
    // Whole physical pixels: rectangles drawn on a fractional grid would get blurred edges
    val px = prefs.pixelSizePx.roundToInt().coerceAtLeast(2).toFloat()

    val is24Hour = remember { DateFormat.is24HourFormat(context) }
    val haptics = rememberMoonDialHaptics()
    val timeline = rememberMoonTimeline(snapshot.location, haptics)
    val units = rememberUpdatedState(prefs.unitFormat(strings))
    val readout = remember(timeline, is24Hour, strings) { MoonReadout(timeline, is24Hour, strings) { units.value } }
    val isSouthernHemisphere = snapshot.location.latitude < 0.0
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val collapse = remember(scroll, density) { HeaderCollapse(scroll, density) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MoonColors.Sheet)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
        ) {
            Column(modifier = Modifier.onSizeChanged { collapse.contentHeightPx = it.height }) {
                Spacer(modifier = Modifier.height(HeaderHeight))
                MoonDial(timeline = timeline, px = px, describeSelection = { readout.date.value })
                MoonValues(readout = readout, px = px)
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MoonColors.Section)
                    .navigationBarsPadding()
                    .padding(bottom = 28.dp)
            ) {
                MoonSectionTitle(stringResource(R.string.moon_calendar_title))
                MoonCard(px) {
                    Column {
                        MoonCalendar(
                            timeline = timeline,
                            px = px,
                            isSouthernHemisphere = isSouthernHemisphere
                        )
                        MoonDivider(MoonColors.CardDivider, px)
                        ValueRow(stringResource(R.string.moon_phase_new), readout.nextNew)
                        MoonDivider(MoonColors.CardDivider, px, Modifier.padding(horizontal = 16.dp))
                        ValueRow(stringResource(R.string.moon_phase_full), readout.nextFull)
                    }
                }
                AboutCard(
                    title = stringResource(R.string.about_illumination_title),
                    text = stringResource(R.string.about_illumination_body),
                    px = px
                )
                AboutCard(
                    title = stringResource(R.string.about_moon_distance_title),
                    text = stringResource(
                        R.string.about_moon_distance_body,
                        distanceText(356_400f, units.value),
                        distanceText(406_700f, units.value)
                    ),
                    px = px
                )
            }
        }

        MoonHeader(
            timeline = timeline,
            readout = readout,
            collapse = collapse,
            px = px,
            glassTint = prefs.tintAmount
        )
        CloseButton(
            px = px,
            glassTint = prefs.tintAmount,
            onDismiss = onDismiss,
            modifier = Modifier.padding(start = SheetMargin, top = HeaderCentre - 22.dp)
        )
    }
}

/**
 * How far the header has shrunk, 0..1. The Moon keeps its full size while the dial and the values
 * slide away beneath it, and shrinks only when the calendar section pushes against the header.
 */
@Stable
private class HeaderCollapse(private val scroll: ScrollState, density: Density) {
    private val headerPx = with(density) { HeaderHeight.toPx() }
    private val rangePx = with(density) { (HeaderHeight - CompactHeaderHeight).toPx() }

    /** Height of the black part, header space included. */
    var contentHeightPx by mutableIntStateOf(Int.MAX_VALUE / 2)

    val progress: Float
        get() = ((scroll.value - (contentHeightPx - headerPx)) / rangePx).coerceIn(0f, 1f)

    val headerHeightPx: Float get() = headerPx - progress * rangePx

    /** Fades out what belongs to the resting position as soon as scrolling starts. */
    fun restingAlpha(fadePx: Float): Float = (1f - scroll.value / fadePx).coerceIn(0f, 1f)
}

/** Everything the sheet prints, recomputed when the dial reaches another tick. */
@Stable
private class MoonReadout(
    private val timeline: MoonTimeline,
    is24Hour: Boolean,
    private val strings: AppStrings,
    private val units: () -> UnitFormat
) {
    private val locale = strings.locale
    private val timeFormatter = DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h:mm a", Locale.US)
    // The dial moves in steps of two hours, so minutes would say more than it knows
    private val hourFormatter = DateTimeFormatter.ofPattern(if (is24Hour) "HH:mm" else "h a", Locale.US)
    private val todayDateFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", locale)

    private val zone: ZoneId = timeline.zone
    private val day = derivedStateOf { timeline.day(timeline.selectedDay) }
    private val tick = derivedStateOf { timeline.tickOfDay(timeline.selectedPosition) }
    private val epochSec = derivedStateOf { day.value?.epochSecAt(tick.value) }

    val isToday = derivedStateOf { timeline.selectedDay == timeline.epochDayAt(timeline.nowPosition) }
    val phase = text {
        epochSec.value?.let { timeline.phases?.phaseAt(it) }?.let { strings.get(it.titleRes()) } ?: ""
    }
    val date = text {
        epochSec.value?.let { sec ->
            val zoned = Instant.ofEpochSecond(sec).atZone(zone)
            val datePart = if (isToday.value) {
                zoned.format(todayDateFormatter).titleFirst(locale)
            } else {
                formatDayAndMonth(zoned.toLocalDate(), locale)
            }
            strings.get(R.string.moon_date_at_time, datePart, zoned.format(hourFormatter))
        } ?: ""
    }
    val illumination = text {
        day.value?.let { "${(it.illuminationAt(tick.value) * 100f).roundToInt()}%" } ?: MISSING
    }
    val distance = text {
        day.value?.let { distanceText(it.distanceKmAt(tick.value).toFloat(), units()) } ?: MISSING
    }
    val rise = text { event(day.value?.riseEpochSec, none = strings.get(R.string.moon_no_rise)) }
    val set = text { event(day.value?.setEpochSec, none = strings.get(R.string.moon_no_set)) }
    val compactRise = text { day.value?.riseEpochSec?.let { format(it, timeFormatter) } ?: MISSING }
    val compactSet = text { day.value?.setEpochSec?.let { format(it, timeFormatter) } ?: MISSING }

    /** Rows follow the order of the day; an event that does not happen goes last. */
    val setsBeforeRising = derivedStateOf {
        val set = day.value?.setEpochSec ?: Long.MAX_VALUE
        val rise = day.value?.riseEpochSec ?: Long.MAX_VALUE
        set < rise
    }
    val daysToFull = text {
        when (val days = epochSec.value?.let { timeline.phases?.daysToFullMoon(it) }) {
            null -> MISSING
            0 -> strings.get(R.string.today)
            else -> strings.plural(R.plurals.days_count, days, days)
        }
    }
    val nextNew = text { eventDate(MoonPhaseKind.NEW) }
    val nextFull = text { eventDate(MoonPhaseKind.FULL) }

    private fun event(epochSec: Long?, none: String): String {
        val day = day.value ?: return MISSING
        return when {
            epochSec != null -> format(epochSec, timeFormatter)
            day.isUpAllDay -> strings.get(R.string.moon_up_all_day)
            day.isDownAllDay -> strings.get(R.string.moon_below_horizon)
            else -> none
        }
    }

    private fun eventDate(kind: MoonPhaseKind): String {
        val event: MoonPhaseEvent? = epochSec.value?.let { timeline.phases?.next(kind, it) }
        return event?.let { formatEventDate(Instant.ofEpochSecond(it.epochSec).atZone(zone), locale) } ?: MISSING
    }

    private fun format(epochSec: Long, formatter: DateTimeFormatter): String =
        Instant.ofEpochSecond(epochSec).atZone(zone).format(formatter)

    private fun text(compute: () -> String): State<String> = derivedStateOf(compute)
}

@Composable
private fun MoonHeader(
    timeline: MoonTimeline,
    readout: MoonReadout,
    collapse: HeaderCollapse,
    px: Float,
    glassTint: Float
) {
    val typo = PixelTheme.typography
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(HeaderHeight)
            .drawBehind { drawRect(MoonColors.Sheet, size = Size(size.width, collapse.headerHeightPx)) }
    ) {
        PixelMoon3D(
            pixelSizePx = px,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .slideOnGrid(px) { lerp(MoonCentreY, CompactMoonCentreY, collapse.progress) - MoonSize / 2 }
                .size(MoonSize)
        ) { pose ->
            timeline.readPose(pose).also { ready ->
                if (ready) pose.scale *= 1f - (1f - COMPACT_MOON_SCALE) * collapse.progress
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .slideOnGrid(px) { lerp(TitleTop, CompactTitleTop, collapse.progress) }
        ) {
            PixelQuantizedBox(Modifier.align(Alignment.TopCenter), FinePixels.SmallText) {
                Box(Modifier.padding(horizontal = QuantizeMargin)) {
                    LiveText(readout.phase, typo.heroCondition)
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = DateGap)
                    .graphicsLayer { alpha = (1f - collapse.progress * 2.5f).coerceIn(0f, 1f) }
            ) {
                LiveText(
                    text = readout.date,
                    style = typo.body,
                    color = if (readout.isToday.value) PixelWeatherPalette.TextPrimary else MoonColors.Muted
                )
            }
            CompactValues(
                readout = readout,
                px = px,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = StatsGap)
                    .graphicsLayer { alpha = ((collapse.progress - 0.45f) / 0.4f).coerceIn(0f, 1f) }
            )
        }

        ReturnToNowButton(timeline, collapse, fromFuture = true, px = px, glassTint = glassTint)
        ReturnToNowButton(timeline, collapse, fromFuture = false, px = px, glassTint = glassTint)
    }
}

/** Vertical position in whole virtual pixels, applied while drawing. */
private fun Modifier.slideOnGrid(px: Float, y: () -> Dp): Modifier =
    graphicsLayer { translationY = snap(y().toPx(), px) }

@Composable
private fun CompactValues(readout: MoonReadout, px: Float, modifier: Modifier = Modifier) {
    Row(modifier = modifier) {
        CompactValue(stringResource(R.string.moon_compact_illumination), readout.illumination)
        CompactDivider(px)
        if (readout.setsBeforeRising.value) {
            CompactValue(stringResource(R.string.moon_compact_moonset), readout.compactSet)
            CompactDivider(px)
            CompactValue(stringResource(R.string.moon_compact_moonrise), readout.compactRise)
        } else {
            CompactValue(stringResource(R.string.moon_compact_moonrise), readout.compactRise)
            CompactDivider(px)
            CompactValue(stringResource(R.string.moon_compact_moonset), readout.compactSet)
        }
    }
}

@Composable
private fun CompactValue(label: String, value: State<String>) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.padding(horizontal = 12.dp)
    ) {
        Text(text = label, style = PixelTheme.typography.caption, color = MoonColors.Muted)
        LiveText(value, PixelTheme.typography.metricValue)
    }
}

@Composable
private fun CompactDivider(px: Float) {
    val width = with(LocalDensity.current) { px.toDp() }
    Spacer(modifier = Modifier.padding(top = 2.dp).size(width, 36.dp).background(MoonColors.Outline))
}

/**
 * On the left while the dial is in the future and on the right while it is in the past, with the
 * arrow pointing the way back. Each side fades on its own, so dragging across the present never
 * makes a visible button jump over the Moon's name.
 */
@Composable
private fun BoxScope.ReturnToNowButton(
    timeline: MoonTimeline,
    collapse: HeaderCollapse,
    fromFuture: Boolean,
    px: Float,
    glassTint: Float
) {
    val scope = rememberCoroutineScope()
    val fadePx = with(LocalDensity.current) { 36.dp.toPx() }
    val isOffered by remember(timeline, collapse, fromFuture) {
        derivedStateOf {
            val ahead = timeline.position - timeline.nowPosition
            !timeline.isAtNow && (if (fromFuture) ahead > 0f else ahead < 0f) &&
                collapse.restingAlpha(fadePx) > 0f
        }
    }
    val shownAlpha = animateFloatAsState(if (isOffered) 1f else 0f, label = "moonReturnAlpha")
    if (!isOffered && shownAlpha.value == 0f) return
    MoonGlassButton(
        px = px,
        glassTint = glassTint,
        label = stringResource(R.string.moon_return_to_now_cd),
        onClick = remember(timeline, scope) { { scope.launch { timeline.returnToNow() } } },
        modifier = Modifier
            .align(if (fromFuture) Alignment.TopStart else Alignment.TopEnd)
            .padding(start = 14.dp, end = 14.dp, top = ReturnButtonTop)
            .graphicsLayer { alpha = shownAlpha.value * collapse.restingAlpha(fadePx) }
    ) {
        Spacer(
            modifier = Modifier
                .size(28.dp)
                .drawWithCache {
                    val shape = returnArrowShape((size.width / px).toInt(), px, pointsLeft = fromFuture)
                    onDrawBehind { shape.draw(this, MoonColors.Accent) }
                }
        )
    }
}

@Composable
private fun CloseButton(px: Float, glassTint: Float, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    MoonGlassButton(px, glassTint, stringResource(R.string.action_close), onDismiss, modifier) {
        PixelTinyIcon(type = "close", modifier = Modifier.size(20.dp))
    }
}

/**
 * Nothing ever scrolls behind the buttons on this sheet because the header is opaque black, so
 * their glass gets a fixed backdrop instead of a live recording of the sheet.
 */
@Composable
private fun MoonGlassButton(
    px: Float,
    glassTint: Float,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val backdrop = rememberGraphicsLayer()
    val side = with(LocalDensity.current) { 120.dp.roundToPx() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    PixelLiquidGlassCircleButton(
        onClick = onClick,
        size = 44.dp,
        customBackdropLayer = backdrop,
        customBackdropRootOrigin = origin,
        pixelSizePxOverride = px,
        tintAmountOverride = glassTint,
        modifier = modifier
            .semantics { contentDescription = label }
            .onGloballyPositioned { origin = it.positionInRoot() - Offset(side / 3f, side / 3f) }
            .drawWithCache {
                val fill = lerp(ClearBackdrop, FrostedBackdrop, glassTint)
                backdrop.record(size = IntSize(side, side)) { drawRect(fill) }
                onDrawBehind { }
            },
        content = content
    )
}

/** On plain black only this shows how opaque the glass is set to be. */
private val ClearBackdrop = Color(0xFF07090B)
private val FrostedBackdrop = Color(0xFF23272F)

@Composable
private fun MoonValues(readout: MoonReadout, px: Float) {
    MoonCard(
        px = px,
        fill = MoonColors.Sheet,
        outline = MoonColors.Outline,
        modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)
    ) {
        Column {
            ValueRow(stringResource(R.string.moon_row_illumination), readout.illumination)
            RowDivider(px)
            if (readout.setsBeforeRising.value) {
                ValueRow(stringResource(R.string.moon_row_moonset), readout.set)
                RowDivider(px)
                ValueRow(stringResource(R.string.moon_row_moonrise), readout.rise)
            } else {
                ValueRow(stringResource(R.string.moon_row_moonrise), readout.rise)
                RowDivider(px)
                ValueRow(stringResource(R.string.moon_row_moonset), readout.set)
            }
            RowDivider(px)
            ValueRow(stringResource(R.string.moon_row_next_full), readout.daysToFull)
            RowDivider(px)
            ValueRow(stringResource(R.string.moon_row_distance), readout.distance)
        }
    }
}

@Composable
private fun RowDivider(px: Float) = MoonDivider(MoonColors.Divider, px, Modifier.padding(horizontal = 2.dp))

@Composable
private fun ValueRow(label: String, value: State<String>) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 16.dp)
    ) {
        Text(text = label, style = SheetText.row, modifier = Modifier.weight(1f))
        LiveText(value, SheetText.row, MoonColors.Muted)
    }
}

/** Reads its state here, so a new value recomposes this one label and nothing around it. */
@Composable
private fun LiveText(text: State<String>, style: TextStyle, color: Color = PixelWeatherPalette.TextPrimary) {
    val unitRules = rememberUnitTextRules()
    Text(text = unitRules.withSmallMeasure(text.value), style = style, color = color, maxLines = 1, textAlign = TextAlign.Center)
}

@Composable
private fun MoonSectionTitle(text: String) {
    PixelQuantizedBox(
        Modifier.padding(start = HeadingInset - QuantizeMargin, top = 28.dp, bottom = 12.dp),
        FinePixels.SmallText
    ) {
        Text(
            text = text,
            style = SheetText.heading,
            modifier = Modifier.padding(horizontal = QuantizeMargin)
        )
    }
}

@Composable
private fun AboutCard(title: String, text: String, px: Float) {
    MoonSectionTitle(title)
    MoonCard(px) {
        Text(
            text = text,
            style = SheetText.body,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
        )
    }
}

/** Flat card with stepped corners. */
@Composable
private fun MoonCard(
    px: Float,
    modifier: Modifier = Modifier,
    fill: Color = MoonColors.Card,
    outline: Color? = null,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            // Own render node: a scrubbing dial must not re-record the cards around it
            .graphicsLayer { }
            .drawWithCache {
                val radius = 24.dp.toPx()
                val outer = steppedRoundRect(size, radius, px)
                val inner = if (outline != null) steppedRoundRect(size, radius, px, inset = px) else outer
                onDrawBehind {
                    if (outline != null) outer.draw(this, outline)
                    inner.draw(this, fill)
                }
            }
    ) {
        content()
    }
}

/** One virtual pixel tall. */
@Composable
internal fun MoonDivider(color: Color, px: Float, modifier: Modifier = Modifier) {
    val height = with(LocalDensity.current) { px.toDp() }
    Spacer(modifier = modifier.fillMaxWidth().height(height).background(color))
}

private fun distanceText(km: Float, units: UnitFormat): String =
    "${grouped(units.distanceValue(km).roundToInt())} ${units.distanceLabel}"
