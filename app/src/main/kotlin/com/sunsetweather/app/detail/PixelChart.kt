package com.sunsetweather.app.detail

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelWeatherIcon
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/** Which slot the finger is on, or -1. Read in draw and in the readout only. */
@Stable
internal class ScrubState {
    var index by mutableIntStateOf(-1)
        private set

    /** Finger position as a fraction of the plot width, for placing the readout. */
    var fraction by mutableFloatStateOf(0f)
        private set

    val isActive: Boolean get() = index >= 0

    fun move(newIndex: Int, newFraction: Float, view: View) {
        if (newIndex != index) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        index = newIndex
        fraction = newFraction
    }

    fun end() {
        index = -1
    }
}

internal val ChartAxisWidth = 40.dp
private val TopStripHeight = 32.dp
private val AxisLabelHeight = 28.dp

/** How tall a chart is altogether, for a container that must reserve its room. */
internal fun chartHeight(plotHeight: Dp, hasTopStrip: Boolean): Dp =
    plotHeight + AxisLabelHeight + if (hasTopStrip) TopStripHeight else 0.dp

/** The chart shared by every detail screen. */
@Composable
internal fun PixelChart(
    spec: ChartSpec,
    scrub: ScrubState,
    modifier: Modifier = Modifier,
    plotHeight: Dp = 240.dp,
    /** What the chart shows, for screen readers. */
    description: String? = null
) {
    val cell = LocalPixelCell.current
    val measurer = rememberTextMeasurer(cacheSize = 48)
    val typo = PixelTheme.typography
    val labelStyle = remember(typo) { typo.caption.copy(color = DetailColors.Muted, fontSize = 12.5.sp) }
    val strongStyle = remember(typo) { typo.caption.copy(color = Color.White, fontSize = 12.5.sp) }
    val figureStyle = remember(typo) {
        typo.metricValueLarge.copy(color = Color.White, fontSize = 28.sp, lineHeight = 32.sp)
    }
    val view = LocalView.current
    val currentSpec by rememberUpdatedState(spec)
    val icons = spec.top as? ChartTop.Icons
    val hasTopStrip = spec.top != null && icons == null

    Column(modifier = modifier.fillMaxWidth()) {
        if (icons != null) IconStrip(icons)
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight(plotHeight, hasTopStrip))
                .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
                .pointerInput(scrub) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val plotWidth = size.width - if (currentSpec.hasAxis) ChartAxisWidth.toPx() else 0f
                        if (down.position.x > plotWidth) return@awaitEachGesture
                        // A quick swipe belongs to the pager or the scroll; a resting finger scrubs
                        if (!awaitHold(down.id, down.position, viewConfiguration.touchSlop)) {
                            return@awaitEachGesture
                        }
                        fun moveTo(x: Float) {
                            val fraction = (x / plotWidth).coerceIn(0f, 1f)
                            val slots = currentSpec.slots
                            scrub.move(floor(fraction * slots).toInt().coerceIn(0, slots - 1), fraction, view)
                        }
                        moveTo(down.position.x)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) break
                                moveTo(change.position.x)
                            }
                        } finally {
                            scrub.end()
                        }
                    }
                }
                .drawWithCache {
                    val topPx = if (hasTopStrip) TopStripHeight.toPx() else 0f
                    val plotW = size.width - if (spec.hasAxis) ChartAxisWidth.toPx() else 0f
                    val plotH = size.height - topPx - AxisLabelHeight.toPx()
                    val columns = (plotW / cell).toInt().coerceAtLeast(1)
                    val perDp = 1.dp.toPx() / cell
                    val rows = (plotH / cell).toInt().coerceAtLeast((ChartRaster.RING_RADIUS_DP * perDp).toInt() + 4)
                    val raster = ChartRaster(spec, columns, rows, perDp)
                    val image = raster.render().asImageBitmap()
                    val plotSize = IntSize((columns * cell).roundToInt(), (rows * cell).roundToInt())
                    val bleedPx = raster.bleed * cell
                    val imageOffset = IntOffset((-bleedPx).roundToInt(), topPx.roundToInt())
                    val imageSize = IntSize(
                        (raster.bitmapWidth * cell).roundToInt(),
                        (raster.bitmapHeight * cell).roundToInt()
                    )

                    fun measure(text: String, strong: Boolean = false) =
                        measurer.measure(withSmallPeriod(text), if (strong) strongStyle else labelStyle, maxLines = 1)

                    fun rowPx(value: Float) = topPx + raster.rowOf(value) * cell
                    fun slotPx(slot: Float) = slot / spec.slots * plotSize.width

                    val yLabels = spec.yTicks.filter { it.label.isNotEmpty() }.map { measure(it.label) to rowPx(it.at) }
                    val levelLabels = spec.levels.map { measure(it.label) to rowPx(it.at) }
                    val xLabels = spec.xTicks.map { measure(it.label) to slotPx(it.at) }
                    val markerLabels = spec.markers.mapNotNull { marker ->
                        val text = marker.label ?: return@mapNotNull null
                        Triple(measure(text), slotPx(marker.slot), rowPx(marker.value))
                    }
                    val topLabels = (spec.top as? ChartTop.Labels)?.labels?.mapIndexedNotNull { i, text ->
                        text?.let { measure(it) to slotPx(i + 0.5f) }
                    }.orEmpty()
                    val glyphs = when (val top = spec.top) {
                        is ChartTop.Arrows -> everyOther(top.fromDeg) { ChartGlyphs.arrow(it) }
                        is ChartTop.Trends -> everyOther(top.trends) { ChartGlyphs.trend(it) }
                        else -> emptyList()
                    }.map { (slot, bitmap) -> bitmap.asImageBitmap() to slotPx(slot + 0.5f) }
                    val figures = spec.figures.map { figure ->
                        Triple(
                            figure,
                            figure.title?.let { measure(it, strong = true) },
                            measurer.measure(
                                withSmallUnit(figure.value),
                                figureStyle.copy(color = if (figure.muted) DetailColors.Muted else Color.White),
                                maxLines = 1
                            )
                        )
                    }

                    onDrawBehind {
                        drawImage(
                            image = image,
                            dstOffset = imageOffset,
                            dstSize = imageSize,
                            filterQuality = FilterQuality.None
                        )
                        if (spec.axisRule) {
                            drawRect(DetailColors.Divider, Offset(plotSize.width.toFloat(), 0f), Size(cell, size.height))
                        }
                        yLabels.forEach { (text, y) ->
                            drawLabel(text, plotSize.width + 8.dp.toPx(), y - text.size.height / 2f)
                        }
                        figures.forEach { (figure, title, value) ->
                            fun left(text: TextLayoutResult) =
                                if (figure.atEnd) plotSize.width - 14.dp.toPx() - text.size.width else 14.dp.toPx()
                            val top = topPx + 10.dp.toPx()
                            title?.let { drawLabel(it, left(it), top) }
                            drawLabel(value, left(value), top + (title?.size?.height ?: 0))
                        }
                        levelLabels.forEach { (text, y) ->
                            drawLabel(text, 4.dp.toPx(), y + 2.dp.toPx())
                        }
                        xLabels.forEach { (text, x) ->
                            drawLabel(text, x + 4.dp.toPx(), topPx + plotSize.height + 6.dp.toPx())
                        }
                        markerLabels.forEach { (text, x, y) ->
                            val left = (x - text.size.width / 2f).coerceIn(0f, plotW - text.size.width)
                            drawLabel(text, left, y - text.size.height - (ChartRaster.RING_RADIUS_DP + 2).dp.toPx())
                        }
                        topLabels.forEach { (text, x) ->
                            drawLabel(text, x - text.size.width / 2f, (topPx - text.size.height) / 2f)
                        }
                        glyphs.forEach { (bitmap, x) ->
                            val side = (bitmap.width * cell).roundToInt()
                            drawImage(
                                image = bitmap,
                                dstOffset = IntOffset((x - side / 2f).roundToInt(), ((topPx - side) / 2f).roundToInt()),
                                dstSize = IntSize(side, side),
                                filterQuality = FilterQuality.None
                            )
                        }

                        val index = scrub.index
                        if (index >= 0 && index < spec.slots) {
                            drawCrosshair(spec, raster, index, cell, topPx, plotSize.width.toFloat())
                        }
                    }
                }
        )
    }
}

private fun DrawScope.drawLabel(text: TextLayoutResult, x: Float, y: Float) {
    drawText(text, topLeft = Offset(x.roundToInt().toFloat(), y.roundToInt().toFloat()))
}

/** A vertical rule at the slot, with a dot wherever a line or bar has a value there. */
private fun DrawScope.drawCrosshair(
    spec: ChartSpec,
    raster: ChartRaster,
    index: Int,
    cell: Float,
    top: Float,
    plotWidth: Float
) {
    val centre = if (spec.bars != null) index + 0.5f else index.toFloat()
    val x = floor(centre / spec.slots * plotWidth / cell) * cell
    drawRect(Color(0xCCFFFFFF), Offset(x, 0f), Size(cell, top + raster.height * cell))
    spec.lines.forEach { line ->
        val value = line.values.getOrNull(index)
        if (!line.tracked || value == null || value.isNaN()) return@forEach
        val y = top + raster.rowOf(value) * cell
        val radius = (ChartRaster.RING_RADIUS_DP.dp.toPx() / cell).roundToInt()
        pixelDot(x, y, radius, cell, Color(0xFF12161C))
        pixelDot(x, y, (radius - 1).coerceAtLeast(1), cell, Color.White)
    }
}

private fun DrawScope.pixelDot(x: Float, y: Float, radius: Int, cell: Float, color: Color) {
    for (row in -radius..radius) {
        var half = 0
        while ((half + 1) * (half + 1) + row * row <= radius * radius + 1) half++
        if (abs(row) > radius) continue
        drawRect(color, Offset(x - half * cell, y + row * cell), Size((half * 2 + 1) * cell, cell))
    }
}

private inline fun <T, R> everyOther(values: List<T?>, make: (T) -> R): List<Pair<Int, R>> = buildList {
    for (i in 1 until values.size step 2) values[i]?.let { add(i to make(it)) }
}

/** Condition icons over every second hour, lined up with the plot. */
@Composable
private fun IconStrip(top: ChartTop.Icons) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(end = ChartAxisWidth)
            .height(TopStripHeight)
    ) {
        for (i in 0 until top.icons.size step 2) {
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                // The hour in the middle of the pair stands for it
                (top.icons.getOrNull(i + 1) ?: top.icons[i])?.let {
                    PixelWeatherIcon(kind = it, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/**
 * True once the finger has stayed put long enough to mean "scrub". Returns false as soon as it
 * lifts, travels past [slop] or another detector takes the gesture.
 */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitHold(
    id: PointerId,
    start: Offset,
    slop: Float
): Boolean = withTimeoutOrNull(HOLD_MILLIS) {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == id }
        if (change == null || !change.pressed || change.isConsumed) break
        if ((change.position - start).getDistance() > slop) break
    }
    false
} ?: true

private const val HOLD_MILLIS = 130L
