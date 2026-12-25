package com.sunsetweather.app.detail

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Renders a [ChartSpec] at virtual-pixel resolution: one bitmap pixel per grid cell. It runs once
 * per chart and size; afterwards a frame costs a single bitmap draw.
 */
internal class ChartRaster(private val spec: ChartSpec, val width: Int, val height: Int) {
    private val pixels = IntArray(width * height)
    private val nowColumn = spec.now?.let { (it / spec.slots * width).toInt() } ?: 0

    fun render(): Bitmap {
        drawPastHatch()
        drawGrid()
        spec.band?.let(::drawBand)
        spec.bars?.let(::drawBars)
        spec.lines.forEach { line -> line.fill?.let { drawFill(line.values, it) } }
        spec.lines.forEach(::drawLine)
        drawMarkers()
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    fun columnOf(slot: Float): Int = (slot / spec.slots * width).roundToInt().coerceIn(0, width - 1)

    /** Row of [value]; a flat range is centred rather than divided by zero. */
    fun rowOf(value: Float): Int {
        val range = spec.max - spec.min
        val fraction = if (range <= 0f) 0.5f else (spec.max - value) / range
        return (TOP_PAD + fraction * (height - 1 - TOP_PAD)).roundToInt().coerceIn(0, height - 1)
    }

    /** Linear interpolation between slot boundaries; NaN where the slot itself has no value. */
    private fun sample(values: FloatArray, column: Int): Float {
        val position = (column + 0.5f) / width * spec.slots
        val index = floor(position).toInt()
        val from = values.getOrNull(index) ?: return Float.NaN
        if (from.isNaN()) return Float.NaN
        val to = values.getOrNull(index + 1) ?: Float.NaN
        return if (to.isNaN()) from else from + (to - from) * (position - index)
    }

    private fun blend(x: Int, y: Int, argb: Int, alphaScale: Float = 1f) {
        if (x < 0 || y < 0 || x >= width || y >= height) return
        val srcA = ((argb ushr 24) * alphaScale).roundToInt().coerceIn(0, 255)
        if (srcA == 0) return
        val index = y * width + x
        val dst = pixels[index]
        val dstA = dst ushr 24
        if (srcA == 255 || dstA == 0) {
            pixels[index] = (argb and 0xFFFFFF) or (srcA shl 24)
            return
        }
        val rest = dstA * (255 - srcA) / 255
        val outA = srcA + rest
        fun channel(shift: Int) =
            (((argb ushr shift) and 0xFF) * srcA + ((dst ushr shift) and 0xFF) * rest) / outA
        pixels[index] = (outA shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun dim(x: Int): Float = if (x < nowColumn) PAST_ALPHA else 1f

    private fun drawPastHatch() {
        for (x in 0 until nowColumn.coerceAtMost(width)) {
            for (y in TOP_PAD until height) {
                if ((x + y) % 8 < 2) blend(x, y, HATCH)
            }
        }
    }

    private fun drawGrid() {
        for (tick in spec.yTicks + spec.levels) {
            val y = rowOf(tick.at)
            for (x in 0 until width) blend(x, y, GRID)
        }
        for (tick in spec.xTicks) {
            val x = columnOf(tick.at)
            for (y in 0 until height) if (y % 4 < 2) blend(x, y, GRID)
        }
        spec.baseline?.let {
            val y = rowOf(it)
            for (x in 0 until width) {
                blend(x, y, BASELINE)
                blend(x, y + 1, BASELINE)
            }
        }
    }

    /** Ordered dithering between quantised steps of the gradient, so bands read as pixel art. */
    private fun gradientAt(fill: ChartFill, t: Float, x: Int, y: Int): Int {
        val threshold = (Bayer[(y and 7) * 8 + (x and 7)] + 0.5f) / 64f
        val stops = fill.stops
        if (stops.size == 1) return stops[0]
        val scaled = t.coerceIn(0f, 1f) * (stops.size - 1)
        val index = scaled.toInt().coerceAtMost(stops.size - 2)
        val between = (floor((scaled - index) * DITHER_STEPS + threshold) / DITHER_STEPS).coerceIn(0f, 1f)
        val a = stops[index]
        val b = stops[index + 1]
        fun channel(shift: Int): Int {
            val from = (a ushr shift) and 0xFF
            val to = (b ushr shift) and 0xFF
            return (from + (to - from) * between).roundToInt()
        }
        return (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    private fun drawFill(values: FloatArray, fill: ChartFill) {
        // The gradient spans the line's own extent, so a flat line still gets all of its colours
        var highest = height
        for (x in 0 until width) {
            val value = sample(values, x)
            if (!value.isNaN()) highest = min(highest, rowOf(value))
        }
        if (highest >= height) return
        val span = (height - 1 - highest).coerceAtLeast(1).toFloat()
        for (x in 0 until width) {
            val value = sample(values, x)
            if (value.isNaN()) continue
            val alpha = dim(x)
            for (y in rowOf(value) until height) {
                blend(x, y, gradientAt(fill, (y - highest) / span, x, y), alpha)
            }
        }
    }

    private fun drawBand(band: ChartBand) {
        for (x in 0 until width) {
            val low = sample(band.lower, x)
            val high = sample(band.upper, x)
            if (low.isNaN() || high.isNaN()) continue
            val from = rowOf(max(low, high))
            val to = rowOf(min(low, high))
            val span = (to - from).coerceAtLeast(1).toFloat()
            for (y in from..to) blend(x, y, gradientAt(band.fill, (y - from) / span, x, y))
        }
    }

    private fun drawBars(bars: ChartBars) {
        val floorRow = rowOf(spec.min)
        for (i in 0 until min(spec.slots, bars.values.size)) {
            val value = bars.values[i]
            if (value.isNaN() || value <= spec.min) continue
            val left = i * width / spec.slots
            val right = (i + 1) * width / spec.slots
            val gap = max(1, (right - left) / 4)
            val top = min(rowOf(value), floorRow - 1)
            val color = bars.color(i)
            val alpha = if (spec.now != null && i + 1 <= spec.now) PAST_ALPHA else 1f
            for (x in left + gap until right) {
                for (y in top..floorRow) {
                    // Corners of the cap are left out, which rounds the bar in pixels
                    if (y == top && (x == left + gap || x == right - 1)) continue
                    blend(x, y, color, alpha)
                }
            }
        }
    }

    private fun drawLine(line: ChartLine) {
        var previous = -1
        for (x in 0 until width) {
            val value = sample(line.values, x)
            if (value.isNaN()) {
                previous = -1
                continue
            }
            val y = rowOf(value)
            val past = x < nowColumn
            val visible = if (line.dashed) x % 6 < 3 else !past || x % 5 < 3
            if (visible) {
                val color = line.color(value)
                val alpha = dim(x)
                // Join to the previous column so steep parts stay unbroken
                val from = if (previous < 0) y else min(y, previous + 1)
                val to = if (previous < 0) y else max(y, previous - 1)
                for (row in from..to + line.thickness - 1) blend(x, row - line.thickness / 2, color, alpha)
            }
            previous = y
        }
    }

    private fun drawMarkers() {
        for (marker in spec.markers) {
            disc(columnOf(marker.slot), rowOf(marker.value), 4, MARKER_RING)
            disc(columnOf(marker.slot), rowOf(marker.value), 2, WHITE)
        }
        val now = spec.now ?: return
        val line = spec.lines.lastOrNull { it.tracked } ?: return
        val value = sample(line.values, nowColumn.coerceIn(0, width - 1))
        if (value.isNaN()) return
        disc(columnOf(now), rowOf(value), 4, MARKER_RING)
        disc(columnOf(now), rowOf(value), 2, WHITE)
    }

    private fun disc(cx: Int, cy: Int, radius: Int, argb: Int) {
        for (dy in -radius..radius) {
            for (dx in -radius..radius) {
                if (dx * dx + dy * dy <= radius * radius + 1) blend(cx + dx, cy + dy, argb)
            }
        }
    }

    companion object {
        /** Cells kept clear above the highest value, for markers. */
        const val TOP_PAD = 5
        private const val PAST_ALPHA = 0.42f
        private const val DITHER_STEPS = 6f
        private const val GRID = 0x1CFFFFFF
        private const val BASELINE = 0x55C9D4E3
        private const val HATCH = 0x0DFFFFFF
        private const val MARKER_RING = 0xFF12161C.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()

        private val Bayer = intArrayOf(
            0, 32, 8, 40, 2, 34, 10, 42,
            48, 16, 56, 24, 50, 18, 58, 26,
            12, 44, 4, 36, 14, 46, 6, 38,
            60, 28, 52, 20, 62, 30, 54, 22,
            3, 35, 11, 43, 1, 33, 9, 41,
            51, 19, 59, 27, 49, 17, 57, 25,
            15, 47, 7, 39, 13, 45, 5, 37,
            63, 31, 55, 23, 61, 29, 53, 21
        )
    }
}

/** Arrows and trend signs for the strip above a chart, on the same pixel grid. */
internal object ChartGlyphs {
    /** Glyph side in cells; strokes are two cells thick so they read at a 2 px cell. */
    private const val SIZE = 18

    /** An arrow pointing the way the wind blows, given where it comes from. */
    fun arrow(fromDeg: Float): Bitmap {
        val pixels = IntArray(SIZE * SIZE)
        val rad = Math.toRadians(fromDeg + 180.0 - 90.0)
        val dx = cos(rad).toFloat()
        val dy = sin(rad).toFloat()
        val c = SIZE / 2f - 1f
        val tipX = c + dx * 8f
        val tipY = c + dy * 8f
        line(pixels, c - dx * 8f, c - dy * 8f, tipX, tipY)
        for (side in intArrayOf(-1, 1)) {
            val head = rad + side * Math.toRadians(145.0)
            line(pixels, tipX, tipY, tipX + cos(head).toFloat() * 7f, tipY + sin(head).toFloat() * 7f)
        }
        return Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888)
    }

    fun trend(trend: Trend): Bitmap {
        val pixels = IntArray(SIZE * SIZE)
        when (trend) {
            Trend.STEADY -> {
                line(pixels, 2f, 5f, 14f, 5f)
                line(pixels, 2f, 10f, 14f, 10f)
            }
            Trend.RISING -> {
                line(pixels, 8f, 1f, 8f, 15f)
                line(pixels, 8f, 1f, 3f, 6f)
                line(pixels, 8f, 1f, 13f, 6f)
            }
            Trend.FALLING -> {
                line(pixels, 8f, 1f, 8f, 15f)
                line(pixels, 8f, 15f, 3f, 10f)
                line(pixels, 8f, 15f, 13f, 10f)
            }
        }
        return Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888)
    }

    private fun line(pixels: IntArray, x0: Float, y0: Float, x1: Float, y1: Float) {
        val steps = max(abs(x1 - x0), abs(y1 - y0)).roundToInt().coerceAtLeast(1)
        for (i in 0..steps) {
            val x = (x0 + (x1 - x0) * i / steps).roundToInt()
            val y = (y0 + (y1 - y0) * i / steps).roundToInt()
            // A 2x2 block per step
            for (dy in 0..1) for (dx in 0..1) {
                val px = x + dx
                val py = y + dy
                if (px in 0 until SIZE && py in 0 until SIZE) pixels[py * SIZE + px] = 0xFFEAF2FC.toInt()
            }
        }
    }
}
