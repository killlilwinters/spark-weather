package com.sparkweather.app.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.app.formatShortWeekday
import com.sparkweather.app.rememberAppStrings
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.MOON_TICKS_PER_DAY
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import kotlin.math.floor
import kotlin.math.roundToInt

internal val MoonDialHeight = 60.dp

private val TicksTop = 10.dp
private val TicksHeight = 21.dp
private val LabelsTop = 36.dp
private val TickSpacing = 5.6.dp
private val EdgeFade = 44.dp

/**
 * Horizontal time dial: a tick every two hours, brighter at midnight, with the day names between.
 * The strip moves in whole virtual pixels and everything that moves is read while drawing.
 */
@Composable
internal fun MoonDial(
    timeline: MoonTimeline,
    px: Float,
    describeSelection: () -> String,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val locale = rememberAppStrings().locale
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val labelStyle = PixelTheme.typography.caption
    val todayText = stringResource(R.string.today).uppercase(locale)
    val dialCd = stringResource(R.string.moon_dial_cd)
    val labels = remember(measurer, labelStyle, locale, todayText) {
        DialLabels(
            weekdays = DayOfWeek.entries.map {
                measurer.measure(
                    formatShortWeekday(it, locale).uppercase(locale),
                    labelStyle
                )
            },
            today = measurer.measure(todayText, labelStyle)
        )
    }
    val spacingCells = with(density) { (TickSpacing.toPx() / px).roundToInt().coerceAtLeast(3) }
    val spacingPx = spacingCells * px
    val fade = remember(density, px) {
        with(density) {
            ditheredFade(
                widthCells = (EdgeFade.toPx() / px).roundToInt(),
                heightCells = (MoonDialHeight.toPx() / px).roundToInt() + 1,
                color = MoonColors.Sheet
            )
        }
    }
    val dragState = rememberDraggableState { delta -> timeline.dragBy(-delta / spacingPx) }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(MoonDialHeight)
            // Own render node: only the strip is re-recorded while it moves
            .graphicsLayer { }
            // Edge-to-edge strip: a drag from the rim must scrub, not go back
            .systemGestureExclusion()
            .semantics {
                contentDescription = dialCd
                stateDescription = describeSelection()
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = timeline.selectedPosition,
                    range = timeline.positionRange
                )
                setProgress { target ->
                    scope.launch { timeline.stepTo(target) }
                    true
                }
            }
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                startDragImmediately = timeline.isCoasting,
                onDragStarted = { timeline.grab() },
                onDragStopped = { velocity -> timeline.settle(-velocity / spacingPx) }
            )
    ) {
        val centre = floor(size.width / 2f / px).toInt()
        val offset = (timeline.position * spacingCells).roundToInt()
        drawTicks(timeline, px, spacingCells, centre, offset)
        drawDayLabels(timeline, labels, px, spacingCells, centre, offset)
        // At the present the marker itself says so, and a dot over it would only read as a speck
        if (!timeline.isAtNow) drawNowDot(px, centre + (timeline.nowPosition * spacingCells).roundToInt() - offset)
        drawEdgeFade(fade, px)
        drawMarker(px, centre, if (timeline.isAtNow) MoonColors.Accent else PixelWeatherPalette.TextPrimary)
    }
}

private class DialLabels(val weekdays: List<TextLayoutResult>, val today: TextLayoutResult)

private fun DrawScope.drawTicks(
    timeline: MoonTimeline,
    px: Float,
    spacing: Int,
    centre: Int,
    offset: Int
) {
    val top = snap(TicksTop.toPx(), px)
    val height = snap(TicksHeight.toPx(), px)
    val width = (1.3.dp.toPx() / px).roundToInt().coerceAtLeast(1)
    val cells = (size.width / px).toInt()
    val range = timeline.positionRange
    val first = Math.floorDiv(offset - centre, spacing).coerceAtLeast(range.start.roundToInt())
    val last = Math.floorDiv(offset - centre + cells, spacing).coerceAtMost(range.endInclusive.roundToInt())
    for (tick in first..last) {
        val x = centre + tick * spacing - offset - width / 2
        val isMidnight = Math.floorMod(tick, MOON_TICKS_PER_DAY) == 0
        drawRect(
            color = if (isMidnight) PixelWeatherPalette.TextPrimary else MoonColors.HourTick,
            topLeft = Offset(x * px, top),
            size = Size(width * px, height)
        )
    }
}

private fun DrawScope.drawDayLabels(
    timeline: MoonTimeline,
    labels: DialLabels,
    px: Float,
    spacing: Int,
    centre: Int,
    offset: Int
) {
    val dayWidth = spacing * MOON_TICKS_PER_DAY
    val cells = (size.width / px).toInt()
    val top = snap(LabelsTop.toPx(), px)
    val today = timeline.epochDayAt(timeline.nowPosition)
    // One day of slack: a label reaches past the edges of its own day
    val first = Math.floorDiv(offset - centre, dayWidth) - 1
    val last = Math.floorDiv(offset - centre + cells, dayWidth) + 1
    for (day in first..last) {
        val epochDay = timeline.originDay + day
        if (!timeline.isSelectable(epochDay)) continue
        val isToday = epochDay == today
        // Epoch day 0 was a Thursday
        val label = if (isToday) labels.today else labels.weekdays[Math.floorMod(epochDay + 3, 7)]
        val middle = (centre + day * dayWidth + dayWidth / 2 - offset) * px
        drawText(
            textLayoutResult = label,
            color = if (isToday) PixelWeatherPalette.TextPrimary else MoonColors.Muted,
            topLeft = Offset(snap(middle - label.size.width / 2f, px), top)
        )
    }
}

/** Small plus above the ticks at the present moment. */
private fun DrawScope.drawNowDot(px: Float, x: Int) {
    val unit = (1.3.dp.toPx() / px).roundToInt().coerceAtLeast(1) * px
    val left = x * px - 1.5f * unit
    drawRect(MoonColors.Accent, Offset(snap(left + unit, px), px), Size(unit, 3 * unit))
    drawRect(MoonColors.Accent, Offset(snap(left, px), px + unit), Size(3 * unit, unit))
}

/** Stepped triangle hanging over the ticks, with a dark rim that lifts it off them. */
private fun DrawScope.drawMarker(px: Float, centre: Int, color: Color) {
    val half = (5.dp.toPx() / px).roundToInt()
    val top = snap(TicksTop.toPx(), px)
    val rim = 2
    drawTriangle(px, centre, half + rim + 1, top, MoonColors.Sheet)
    drawTriangle(px, centre, half, top, color)
}

private fun DrawScope.drawTriangle(px: Float, centre: Int, half: Int, top: Float, color: Color) {
    // Two rows per step keeps the sides near 60 degrees on square pixels
    val rows = half * 2
    for (row in 0 until rows) {
        val reach = half - row / 2
        drawRect(color, Offset((centre - reach) * px, top + row * px), Size(2 * reach * px, px))
    }
}

private fun DrawScope.drawEdgeFade(fade: ImageBitmap, px: Float) {
    val target = IntSize((fade.width * px).roundToInt(), (fade.height * px).roundToInt())
    drawImage(fade, dstOffset = IntOffset.Zero, dstSize = target, filterQuality = FilterQuality.None)
    translate(left = size.width) {
        scale(scaleX = -1f, scaleY = 1f, pivot = Offset.Zero) {
            drawImage(fade, dstOffset = IntOffset.Zero, dstSize = target, filterQuality = FilterQuality.None)
        }
    }
}

internal fun snap(value: Float, px: Float): Float = (value / px).roundToInt() * px
