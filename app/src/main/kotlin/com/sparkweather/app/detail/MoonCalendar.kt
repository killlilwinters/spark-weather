package com.sparkweather.app.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.app.monthAndYear
import com.sparkweather.app.formatNarrowWeekday
import com.sparkweather.app.quietClickable
import com.sparkweather.app.AppStrings
import com.sparkweather.app.rememberAppStrings
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.YearMonth
import java.time.temporal.WeekFields
import java.util.Locale
import kotlin.math.absoluteValue
import kotlin.math.floor
import kotlin.math.roundToInt

private val WeekRowHeight = 46.dp
private val DayNumberTop = 3.dp
private val DayMoonTop = 20.dp
private val DayMoonSize = 21.dp
private const val MAX_WEEK_ROWS = 6

/** Month layout plus its strip of Moons, rendered once per month and kept for the sheet's lifetime. */
@Stable
private class MoonMonths(
    private val timeline: MoonTimeline,
    private val moonCells: Int,
    private val isSouthernHemisphere: Boolean,
    val firstDayOfWeek: DayOfWeek
) {
    private val strips = HashMap<Int, ImageBitmap>()

    fun month(index: Int): YearMonth = timeline.firstMonth.plusMonths(index.toLong())

    /** Empty cells before the 1st. */
    fun leadingBlanks(index: Int): Int =
        Math.floorMod(month(index).atDay(1).dayOfWeek.value - firstDayOfWeek.value, 7)

    fun weekRows(index: Int): Int = (leadingBlanks(index) + month(index).lengthOfMonth() + 6) / 7

    fun cachedStrip(index: Int): ImageBitmap? = strips[index]

    /** Every day is drawn as it looks at local noon. */
    suspend fun strip(index: Int): ImageBitmap = strips[index] ?: withContext(Dispatchers.Default) {
        val month = month(index)
        val moons = (1..month.lengthOfMonth()).map { day ->
            val noon = month.atDay(day).atTime(12, 0).atZone(timeline.zone).toEpochSecond()
            timeline.astronomy.geometry(noon)
        }
        moonSpriteStrip(moons, moonCells, isSouthernHemisphere)
    }.also { strips[index] = it }
}

@Composable
internal fun MoonCalendar(
    timeline: MoonTimeline,
    px: Float,
    isSouthernHemisphere: Boolean,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val strings = rememberAppStrings()
    val locale = strings.locale
    val months = remember(timeline, px, isSouthernHemisphere, density, locale) {
        MoonMonths(
            timeline = timeline,
            moonCells = with(density) { (DayMoonSize.toPx() / px).roundToInt() } / 2 * 2,
            isSouthernHemisphere = isSouthernHemisphere,
            firstDayOfWeek = WeekFields.of(locale).firstDayOfWeek
        )
    }
    val pagerState = rememberPagerState(
        initialPage = remember(timeline) { timeline.monthIndexAt(timeline.selectedDay) }
    ) { timeline.monthCount }

    // The calendar follows the dial, but only once it rests: a fling must not compose every month
    LaunchedEffect(timeline, pagerState) {
        snapshotFlow { timeline.monthIndexAt(timeline.selectedDay) }.collectLatest { month ->
            if (month == pagerState.settledPage) return@collectLatest
            delay(140)
            if ((month - pagerState.currentPage).absoluteValue == 1) {
                pagerState.animateScrollToPage(month)
            } else {
                pagerState.scrollToPage(month)
            }
        }
    }

    Column(modifier = modifier.padding(vertical = 10.dp)) {
        MonthBar(
            title = strings.monthAndYear(months.month(pagerState.currentPage)),
            px = px,
            onPrevious = if (pagerState.currentPage > 0) {
                { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) } }
            } else {
                null
            },
            onNext = if (pagerState.currentPage < timeline.monthCount - 1) {
                { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) } }
            } else {
                null
            }
        )
        WeekdayRow(months.firstDayOfWeek, locale)
        MoonDivider(MoonColors.CardDivider, px, Modifier.padding(top = 6.dp, bottom = 4.dp))
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxWidth()
                .clipToBounds()
                .layout { measurable, constraints ->
                    // Months span four to six weeks: the height blends along with the swipe
                    val height = pagerState.weekRows(months) * WeekRowHeight.toPx()
                    val placeable = measurable.measure(constraints)
                    layout(placeable.width, height.roundToInt()) { placeable.place(0, 0) }
                }
        ) { page ->
            MonthPage(
                months = months,
                index = page,
                timeline = timeline,
                px = px,
                strings = strings,
                onSelectDay = { epochDay -> scope.launch { timeline.showDay(epochDay) } }
            )
        }
    }
}

private fun PagerState.weekRows(months: MoonMonths): Float {
    val at = (currentPage + currentPageOffsetFraction).coerceIn(0f, pageCount - 1f)
    val page = floor(at).toInt()
    val next = (page + 1).coerceAtMost(pageCount - 1)
    val from = months.weekRows(page)
    return from + (months.weekRows(next) - from) * (at - page)
}

@Composable
private fun MonthBar(title: String, px: Float, onPrevious: (() -> Unit)?, onNext: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Chevron(pointsLeft = true, px = px, label = stringResource(R.string.moon_prev_month_cd), onClick = onPrevious)
        Text(
            text = title,
            style = PixelTheme.typography.metricValue,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f)
        )
        Chevron(pointsLeft = false, px = px, label = stringResource(R.string.moon_next_month_cd), onClick = onNext)
    }
}

/** Keeps its space when there is nothing further that way. */
@Composable
private fun Chevron(pointsLeft: Boolean, px: Float, label: String, onClick: (() -> Unit)?) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 52.dp, height = 36.dp)
            .then(
                if (onClick == null) Modifier
                else Modifier.semantics { contentDescription = label }.quietClickable(onClick)
            )
    ) {
        if (onClick == null) return@Box
        Canvas(Modifier.size(width = 8.dp, height = 14.dp)) {
            val rows = (size.height / px).toInt() / 2 * 2
            val stroke = (1.8.dp.toPx() / px).roundToInt().coerceAtLeast(1)
            for (row in 0 until rows) {
                val fromMiddle = if (row < rows / 2) rows / 2 - 1 - row else row - rows / 2
                val column = if (pointsLeft) fromMiddle else rows / 2 - fromMiddle
                drawRect(MoonColors.Muted, Offset(column * px, row * px), Size(stroke * px, px))
            }
        }
    }
}

@Composable
private fun WeekdayRow(firstDayOfWeek: DayOfWeek, locale: Locale) {
    val style = PixelTheme.typography.caption
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        for (i in 0L until 7L) {
            val day = firstDayOfWeek.plus(i)
            Text(
                text = formatNarrowWeekday(day, locale),
                style = style,
                color = if (day.isWeekend) MoonColors.Muted else PixelWeatherPalette.TextPrimary,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

private val DayOfWeek.isWeekend: Boolean get() = this == DayOfWeek.SATURDAY || this == DayOfWeek.SUNDAY

/** One month on a single canvas, so that composing the next page stays cheap while swiping. */
@Composable
private fun MonthPage(
    months: MoonMonths,
    index: Int,
    timeline: MoonTimeline,
    px: Float,
    strings: AppStrings,
    onSelectDay: (Long) -> Unit
) {
    val month = months.month(index)
    val blanks = months.leadingBlanks(index)
    val firstEpochDay = month.atDay(1).toEpochDay()
    val strip by produceState(months.cachedStrip(index), months, index) { value = months.strip(index) }
    val currentOnSelectDay by rememberUpdatedState(onSelectDay)
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val numberStyle = PixelTheme.typography.caption
    val title = strings.monthAndYear(month)
    val pageDescription = stringResource(R.string.moon_phases_in_month_cd, title)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(WeekRowHeight * MAX_WEEK_ROWS)
            .padding(horizontal = 6.dp)
            .semantics { contentDescription = pageDescription }
            .pointerInput(months, index) {
                detectTapGestures { tap ->
                    val column = (tap.x / (size.width / 7f)).toInt().coerceIn(0, 6)
                    val row = (tap.y / WeekRowHeight.toPx()).toInt()
                    val day = row * 7 + column - blanks
                    if (day in 0 until month.lengthOfMonth()) currentOnSelectDay(firstEpochDay + day)
                }
            }
            .graphicsLayer { }
            .drawWithCache {
                val columnWidth = size.width / 7f
                val rowHeight = WeekRowHeight.toPx()
                val numbers = List(month.lengthOfMonth()) { measurer.measure("${it + 1}", numberStyle) }
                val highlight = steppedRoundRect(
                    size = Size(snap(38.dp.toPx(), px), snap(rowHeight - 2.dp.toPx(), px)),
                    radiusPx = 7.dp.toPx(),
                    px = px
                )
                val highlightWidth = snap(38.dp.toPx(), px)
                onDrawBehind {
                    val moons = strip
                    val selected = (timeline.selectedDay - firstEpochDay).toInt()
                    val today = (timeline.epochDayAt(timeline.nowPosition) - firstEpochDay).toInt()
                    for (day in numbers.indices) {
                        val cell = blanks + day
                        val centreX = (cell % 7 + 0.5f) * columnWidth
                        val top = snap(cell / 7 * rowHeight, px)
                        if (day == selected) {
                            translate(snap(centreX - highlightWidth / 2f, px), top) {
                                highlight.draw(this, MoonColors.Selected)
                            }
                        }
                        val number = numbers[day]
                        val isWeekend = month.atDay(day + 1).dayOfWeek.isWeekend
                        drawText(
                            textLayoutResult = number,
                            color = when {
                                day == today -> MoonColors.Accent
                                isWeekend -> MoonColors.Muted
                                else -> PixelWeatherPalette.TextPrimary
                            },
                            topLeft = Offset(
                                snap(centreX - number.size.width / 2f, px),
                                top + snap(DayNumberTop.toPx(), px)
                            )
                        )
                        if (moons != null) {
                            val cells = moons.height
                            val side = (cells * px).roundToInt()
                            drawImage(
                                image = moons,
                                srcOffset = IntOffset(day * cells, 0),
                                srcSize = IntSize(cells, cells),
                                dstOffset = IntOffset(
                                    snap(centreX - side / 2f, px).roundToInt(),
                                    (top + snap(DayMoonTop.toPx(), px)).roundToInt()
                                ),
                                dstSize = IntSize(side, side),
                                filterQuality = FilterQuality.None
                            )
                        }
                    }
                }
            }
    )
}
