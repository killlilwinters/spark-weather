package com.sparkweather.app

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import com.sparkweather.core.model.DayHours
import com.sparkweather.core.shaders.LocalGlassBackdrop
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The small charts of the hourly and 10-day cards, drawn once into a picture with one pixel per grid
 * cell. A frame then costs one quad, however many bars there are. [perDp] is the number of cells in a dp.
 */
internal class CellRaster(val width: Int, val height: Int, val perDp: Float) {
    val pixels = IntArray(width * height)

    fun cells(dp: Float): Int = (dp * perDp).roundToInt()

    /** Lays [argb] over what is there. */
    fun put(x: Int, y: Int, argb: Int) {
        if (x !in 0 until width || y !in 0 until height) return
        val alpha = argb ushr 24
        if (alpha == 0) return
        val index = y * width + x
        val below = pixels[index]
        val belowAlpha = (below ushr 24) * (255 - alpha) / 255
        if (alpha == 255 || belowAlpha == 0) {
            pixels[index] = argb
            return
        }
        val total = alpha + belowAlpha
        fun mix(shift: Int) =
            (((argb ushr shift) and 0xFF) * alpha + ((below ushr shift) and 0xFF) * belowAlpha) / total
        pixels[index] = (total shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /** A rectangle in cells whose corners step round by [radius]. */
    fun bar(left: Int, top: Int, w: Int, h: Int, radius: Int, argb: Int) {
        for (row in 0 until h) {
            val inset = inset(row, w, h, radius)
            for (x in left + inset until left + w - inset) put(x, top + row, argb)
        }
    }

    /** Its outline, one cell wide, or as wide as [thickness]. */
    fun ring(left: Int, top: Int, w: Int, h: Int, radius: Int, thickness: Int, argb: Int) {
        for (row in 0 until h) {
            val outer = inset(row, w, h, radius)
            val inRow = row - thickness
            val hasHole = inRow in 0 until h - 2 * thickness
            val hole = if (hasHole) thickness + inset(inRow, w - 2 * thickness, h - 2 * thickness, radius - thickness) else w
            for (x in outer until w - outer) if (x < hole || x >= w - hole) put(left + x, top + row, argb)
        }
    }

    private fun inset(row: Int, w: Int, h: Int, radius: Int): Int {
        val r = min(radius, min(w, h) / 2).coerceAtLeast(0)
        val fromEdge = min(row, h - 1 - row)
        if (fromEdge >= r) return 0
        val dy = r - fromEdge - 0.5f
        return (r - sqrt((r * r - dy * dy).coerceAtLeast(0f))).roundToInt()
    }

    fun clear(left: Int, top: Int, w: Int, h: Int, radius: Int) {
        for (row in 0 until h) {
            val y = top + row
            if (y !in 0 until height) continue
            val inset = inset(row, w, h, radius)
            for (x in max(0, left + inset) until min(width, left + w - inset)) pixels[y * width + x] = 0
        }
    }

    /** [from] to [to] in five steps with ordered dithering between them. */
    fun dithered(from: Int, to: Int, t: Float, x: Int, y: Int): Int {
        val level = t.coerceIn(0f, 1f) * DITHER_STEPS
        val threshold = (Bayer4[(y and 3) * 4 + (x and 3)] + 0.5f) / 16f
        val step = (level.toInt() + if (level - level.toInt() > threshold) 1 else 0) / DITHER_STEPS
        return mixArgb(from, to, step)
    }

    private companion object {
        const val DITHER_STEPS = 5f
        val Bayer4 = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)
    }
}

internal fun mixArgb(from: Int, to: Int, t: Float): Int {
    fun mix(shift: Int): Int {
        val a = (from ushr shift) and 0xFF
        return (a + (((to ushr shift) and 0xFF) - a) * t).roundToInt()
    }
    return (mix(24) shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
}

/** Shows what [paint] draws; it runs again only for another size or other [keys]. */
@Composable
internal fun CellPicture(modifier: Modifier, vararg keys: Any?, paint: CellRaster.() -> Unit) {
    val cell = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val build: CacheDrawScope.() -> DrawResult = remember(cell, *keys) {
        {
            val w = ceil(size.width / cell).toInt().coerceAtLeast(1)
            val h = ceil(size.height / cell).toInt().coerceAtLeast(1)
            val raster = CellRaster(w, h, density / cell).apply(paint)
            val image = Bitmap.createBitmap(raster.pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
            val shown = IntSize((w * cell).roundToInt(), (h * cell).roundToInt())
            onDrawBehind { drawImage(image, dstSize = shown, filterQuality = FilterQuality.None) }
        }
    }
    Spacer(modifier = modifier.drawWithCache(build))
}

/** The iPhone's measures, in dp: columns of the hourly strip and the charts of the 10-day rows. */
internal object ForecastChartStyle {
    const val COLUMN = 58f
    const val LEAD = 5f

    const val SLOT_WIDTH = 34f
    const val SLOT_HEIGHT = 57.5f
    const val BASELINE = 65f

    const val BAR_WIDTH = 6f
    const val BAR_PITCH = 9.06f
    const val DAY_CHART_HEIGHT = 24f
    /** Room for the dot at either end of the wind line. */
    const val DAY_WIND_MARGIN = 3f

    const val RAIN = 0xFF2FB4E6.toInt()
    const val SNOW = 0xFFF6FAFF.toInt()
    const val NIGHT = 0x40060C14
    const val DAYLIGHT = 0x38DDE7F2
    const val GUIDE = 0x66DDE7F2

    const val GUST_TOP = 0x9C1F7A4A.toInt()
    const val GUST_LOW = 0x9C1C8C86.toInt()
    const val WIND_FOOT = 0x9C1F7CA0.toInt()

    fun slotLeft(column: Int) = LEAD + COLUMN * column + (COLUMN - SLOT_WIDTH) / 2f
    fun columnCentre(column: Float) = LEAD + COLUMN * (column + 0.5f)
}

internal object ForecastChartMath {
    /**
     * How high a rate of rain or snow stands, in thirds: light, moderate and heavy. The limits are the
     * usual ones for an hour's rain, 2.5 and 7.6 mm.
     */
    fun intensity(mmPerHour: Float): Float = when {
        mmPerHour <= 0f -> 0f
        mmPerHour < 2.5f -> mmPerHour / 2.5f / 3f
        mmPerHour < 7.6f -> (1f + (mmPerHour - 2.5f) / 5.1f) / 3f
        else -> (2f + ((mmPerHour - 7.6f) / 17.4f).coerceAtMost(1f)) / 3f
    }

    /** [values] at a [position] between them; flat beyond both ends. */
    fun at(values: List<Float>, position: Float): Float {
        if (values.isEmpty()) return 0f
        val p = position.coerceIn(0f, (values.size - 1).toFloat())
        val i = p.toInt()
        val next = values[min(i + 1, values.size - 1)]
        return values[i] + (next - values[i]) * (p - i)
    }

    /** Top of the wind scale: never so small that a calm day looks stormy. */
    fun windScale(gusts: List<Float>): Float = max(MIN_WIND_SCALE, gusts.maxOrNull() ?: 0f)

    private const val MIN_WIND_SCALE = 8f

    /** Blue for a breeze, turning green with strength, as the iPhone's line does. */
    fun windColour(ms: Float): Int = when {
        ms <= 4f -> 0xFF1FB1C9.toInt()
        ms <= 8f -> mixArgb(0xFF1FB1C9.toInt(), 0xFF06C2A2.toInt(), (ms - 4f) / 4f)
        else -> mixArgb(0xFF06C2A2.toInt(), 0xFF6FD66A.toInt(), ((ms - 8f) / 10f).coerceAtMost(1f))
    }
}

/** Slots with dotted thirds, filled from the bottom, over a dotted line along the whole strip. */
internal fun CellRaster.precipSlots(mm: List<Float>, isSnow: List<Boolean>) {
    val s = ForecastChartStyle
    val w = cells(s.SLOT_WIDTH)
    val h = cells(s.SLOT_HEIGHT)
    val radius = cells(6f)
    mm.forEachIndexed { i, amount ->
        val left = cells(s.slotLeft(i))
        bar(left, 0, w, h, radius, s.NIGHT)
        if (amount > 0f) {
            val filled = (ForecastChartMath.intensity(amount) * h).roundToInt().coerceIn(cells(3f), h)
            bar(left, h - filled, w, filled, radius, if (isSnow.getOrElse(i) { false }) s.SNOW else s.RAIN)
        }
        for (third in 1..2) for (x in 0 until w) if (x % 3 < 2) put(left + x, h * third / 3, s.GUIDE)
    }
    val y = cells(s.BASELINE)
    for (x in 0 until width) if (x % 3 < 2) put(x, y, s.GUIDE)
}

/**
 * Wind along the foot of the strip: gusts above the line, colour below it down to the card's edge.
 * [now] is the position between the hours; what is left of it has passed and is dashed.
 */
internal fun CellRaster.windStrip(wind: List<Float>, gusts: List<Float>, now: Float) {
    if (wind.isEmpty()) return
    val s = ForecastChartStyle
    val scale = ForecastChartMath.windScale(gusts)
    val thick = cells(4f).coerceAtLeast(2)
    fun position(x: Int) = ((x + 0.5f) / perDp - s.columnCentre(0f)) / s.COLUMN
    fun row(ms: Float) = height - 1 - ((ms / scale) * (height - 1 - thick / 2)).roundToInt()
    val nowX = cells(s.columnCentre(now))
    val period = cells(12f).coerceAtLeast(3)
    val gap = cells(2f).coerceAtLeast(1)

    var last = row(ForecastChartMath.at(wind, position(0)))
    for (x in 0 until width) {
        val speed = ForecastChartMath.at(wind, position(x))
        val line = row(speed)
        val top = min(line, row(max(speed, ForecastChartMath.at(gusts, position(x)))))
        for (y in top until line) {
            put(x, y, dithered(s.GUST_TOP, s.GUST_LOW, (y - top) / (height - top).toFloat(), x, y))
        }
        for (y in line until height) {
            put(x, y, dithered(s.GUST_LOW, s.WIND_FOOT, (y - line) / (height - line).coerceAtLeast(1).toFloat(), x, y))
        }
        if (x >= nowX || (nowX - x) % period >= gap) windLine(x, last, line, thick, speed)
        last = line
    }
    dot(nowX, row(ForecastChartMath.at(wind, now)), cells(8f), 0xFF0A0F16.toInt())
    dot(nowX, row(ForecastChartMath.at(wind, now)), cells(4f), s.SNOW)
}

/** One column of a line, as high as it has to be to meet the column before it. */
private fun CellRaster.windLine(x: Int, from: Int, to: Int, thick: Int, ms: Float) {
    val top = min(from, to).let { if (abs(from - to) <= 1) to else it } - thick / 2
    val bottom = max(from, to).let { if (abs(from - to) <= 1) to else it } - thick / 2 + thick
    val shift = if (top < 0) -top else if (bottom > height) height - bottom else 0
    for (y in top + shift until bottom + shift) put(x, y, ForecastChartMath.windColour(ms))
}

private fun CellRaster.dot(x: Int, y: Int, across: Int, argb: Int) {
    val size = across.coerceAtLeast(2)
    bar(x - size / 2, (y - size / 2).coerceIn(0, max(0, height - size)), size, size, size / 2, argb)
}

/** Twelve bars of two hours each, the ones in daylight lighter. [nowBin] is outlined; -1 for none. */
internal fun CellRaster.dayBars(hours: DayHours, nowBin: Int) {
    val s = ForecastChartStyle
    val w = cells(s.BAR_WIDTH)
    val radius = cells(1.5f)
    for (bin in 0 until 12) {
        val left = cells(s.BAR_PITCH * bin)
        bar(left, 0, w, height, radius, if (hours.isDay.getOrElse(bin) { false }) s.DAYLIGHT else s.NIGHT)
        val mm = hours.precipMm.getOrElse(bin) { 0f }
        if (mm > 0f) {
            val filled = (ForecastChartMath.intensity(mm / 2f) * height).roundToInt().coerceIn(cells(2.7f), height)
            val colour = if (hours.isSnow.getOrElse(bin) { false }) s.SNOW else s.RAIN
            bar(left, height - filled, w, filled, radius, colour)
        }
        if (bin == nowBin) ring(left, 0, w, height, radius, cells(1f).coerceAtLeast(1), s.SNOW)
    }
}

/** A day's wind with its gusts above it. [now] is the share of the day that has passed; null for other days. */
internal fun CellRaster.dayWind(hours: DayHours, scale: Float, now: Float?) {
    val s = ForecastChartStyle
    val margin = cells(s.DAY_WIND_MARGIN)
    val w = width - 2 * margin
    val thick = cells(3f).coerceAtLeast(2)
    bar(margin, 0, w, height, cells(2f), s.NIGHT)
    for (bin in 0 until 12) {
        if (!hours.isDay.getOrElse(bin) { false }) continue
        for (x in margin + w * bin / 12 until margin + w * (bin + 1) / 12) for (y in 0 until height) put(x, y, s.DAYLIGHT)
    }
    if (hours.windMs.isEmpty()) return
    fun row(ms: Float) = height - 1 - thick / 2 - ((ms / scale) * (height - 1 - thick)).roundToInt()
    fun speedAt(share: Float) = ForecastChartMath.at(hours.windMs, share * hours.windMs.size)
    var last = row(speedAt(0f))
    for (x in 0 until w) {
        val share = x / (w - 1).coerceAtLeast(1).toFloat()
        val speed = speedAt(share)
        val line = row(speed)
        val top = min(line, row(max(speed, ForecastChartMath.at(hours.gustMs, share * hours.gustMs.size))))
        for (y in top until line) {
            put(margin + x, y, dithered(s.GUST_TOP, s.GUST_LOW, (y - top) / (line - top).toFloat(), x, y))
        }
        windLine(margin + x, last, line, thick, speed)
        last = line
    }
    now?.let { dot(margin + (it * w).roundToInt().coerceIn(0, w - 1), row(speedAt(it)), cells(6f), s.SNOW) }
}

/**
 * The range of a day on the scale of all ten, with a dot in a gap where the temperature is now.
 * [colour] gives the ARGB at a share of the range, from the low to the high.
 */
internal fun CellRaster.temperatureBar(from: Float, to: Float, now: Float?, track: Int, colour: (Float) -> Int) {
    val r = height / 2
    bar(0, 0, width, height, r, track)
    val least = min(width, height * 2)
    val left = (from * width).roundToInt().coerceIn(0, width - least)
    val right = (to * width).roundToInt().coerceIn(left + least, width)
    val across = right - left
    val shape = CellRaster(across, height, perDp).apply { bar(0, 0, across, height, r, -1) }
    for (x in 0 until across) {
        // Two cells to a step, so the scale is made of pixels too
        val argb = colour((x / 2 * 2) / (across - 1f).coerceAtLeast(1f))
        for (row in 0 until height) if (shape.pixels[row * across + x] != 0) put(left + x, row, argb)
    }
    if (now != null) dotInGap(now)
}

/** A white dot in a gap at [share] of a bar as high as the picture. */
internal fun CellRaster.dotInGap(share: Float) {
    val gap = cells(2f).coerceAtLeast(1)
    val x = (share * width).roundToInt().coerceIn(height / 2, width - height + height / 2)
    clear(x - height / 2 - gap, 0, height + 2 * gap, height, 0)
    bar(x - height / 2, 0, height, height, height / 2, ForecastChartStyle.SNOW)
}
