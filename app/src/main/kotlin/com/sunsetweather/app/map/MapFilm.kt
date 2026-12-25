package com.sunsetweather.app.map

import android.graphics.Bitmap
import com.sunsetweather.core.model.WeatherMapLayer
import com.sunsetweather.core.shaders.MapGround
import kotlin.math.ceil
import kotlin.math.floor

/** Order of the 8 x 8 Bayer pattern, as WeatherMapShader computes it. */
internal fun mapBayer(x: Int, y: Int): Float {
    fun bayer2(a: Int, b: Int): Float = (a * 0.5f + b * b * 0.75f).let { it - floor(it) }
    return bayer2(x, y) + 0.25f * bayer2(x shr 1, y shr 1) + 0.0625f * bayer2(x shr 2, y shr 2)
}

private fun hash21(px: Float, py: Float): Float {
    fun fract(v: Float) = v - floor(v)
    val x = fract(px * 0.1231f)
    val y = fract(py * 0.4562f)
    val d = x * (x + 4.532f) + y * (y + 4.532f)
    return fract((x + d) * (y + d) * 91.7f)
}

/** Every colour a cell can have: by ground class, checker, scale row, scale step and snowflake. */
internal class MapColorTable(private val ramp: IntArray, private val rampRows: Int, strength: Float) {
    val steps = ramp.size / rampRows
    private val colors = IntArray(MapGround.entries.size * 2 * rampRows * steps * 2)

    init {
        for (ground in MapGround.entries) for (checker in 0..1) for (row in 0 until rampRows) for (step in 0 until steps) {
            for (fleck in 0..1) {
                colors[index(ground.ordinal * 2 + checker, row, step) + fleck] =
                    mix(ground, checker, ramp[row * steps + step], if (row == 1) fleck else 0, strength)
            }
        }
    }

    private fun index(ground: Int, row: Int, step: Int): Int = ((ground * rampRows + row) * steps + step) * 2

    fun color(ground: Int, row: Int, step: Int, fleck: Int): Int = colors[index(ground, row, step) + fleck]

    companion object {
        private val DITHER = floatArrayOf(0.55f, 0.72f, 0.9f)
        private val LIGHT = floatArrayOf(0.72f, 0.86f, 1f)

        /** Ground without weather. */
        fun bare(ground: MapGround, checker: Int, hatched: Boolean): Int =
            mix(ground, checker, 0, 0, 0f, if (hatched) floatArrayOf(0.075f, 0.085f, 0.10f) else null)

        private fun mix(ground: MapGround, checker: Int, weather: Int, fleck: Int, strength: Float, add: FloatArray? = null): Int {
            val alpha = (weather ushr 24) / 255f * strength
            var argb = 0xFF
            for (c in 0..2) {
                val shift = 16 - 8 * c
                val dither = ground.dither * checker
                val base = (ground.color shr shift and 0xFF) / 255f + DITHER[c] * dither + (add?.get(c) ?: 0f)
                val over = (weather ushr shift and 0xFF) / 255f * alpha * ground.shade +
                    LIGHT[c] * (ground.lift + dither + 0.35f * fleck * alpha) * alpha
                argb = (argb shl 8) or ((over + base * (1f - alpha)).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            }
            return argb
        }
    }
}

/**
 * The weather card's moving picture. It gives each map cell the colour WeatherMapShader would, but
 * works it out once per cell instead of once per pixel and away from the GPU: the card scrolls with
 * the page and is refracted by the dock, so on screen it must stay as cheap as a still image.
 *
 * Not thread safe: one [paint] at a time.
 */
internal class MapFilm(
    plate: MapPlate,
    private val field: MapField,
    /** Where the plate's corner is in the card, in whole px. */
    originX: Int,
    originY: Int,
    val cellPx: Int,
    widthPx: Int,
    heightPx: Int
) {
    val isComplete: Boolean = field.isComplete
    private val geometry = plate.geometry
    private val firstColumn = floor(-originX / cellPx.toFloat()).toInt()
    private val firstRow = floor(-originY / cellPx.toFloat()).toInt()
    val columns = ceil((widthPx - originX) / cellPx.toFloat()).toInt() - firstColumn
    val rows = ceil((heightPx - originY) / cellPx.toFloat()).toInt() - firstRow
    /** Place of the film's corner in the card. */
    val left = originX + firstColumn * cellPx
    val top = originY + firstRow * cellPx

    private val size = columns * rows
    private val pixels = IntArray(size)
    private val bare = IntArray(size)
    private val hatched = IntArray(size)
    private val ground = ByteArray(size)
    private val threshold = FloatArray(64) { mapBayer(it % 8, it / 8) }
    private val palette = paletteOf(field.layer).bitmap
    private val ramp = IntArray(palette.width * palette.height).also {
        palette.getPixels(it, 0, palette.width, 0, 0, palette.width, palette.height)
    }
    private var table = MapColorTable(ramp, palette.height, 1f)
    private var tableStrength = 1f
    private var before = Moment()
    private var after = Moment()

    init {
        val classes = IntArray(size)
        val x0 = firstColumn.coerceIn(0, geometry.columns - 1)
        val y0 = firstRow.coerceIn(0, geometry.rows - 1)
        val w = minOf(columns, geometry.columns - x0)
        val h = minOf(rows, geometry.rows - y0)
        plate.bitmap.getPixels(classes, 0, columns, x0, y0, w, h)
        for (r in 0 until rows) for (c in 0 until columns) {
            val i = r * columns + c
            val kind = (classes[i] shr 16 and 0xFF) / 17
            val x = firstColumn + c
            val y = firstRow + r
            val checker = (x + y) and 1
            ground[i] = (kind * 2 + checker).toByte()
            val entry = MapGround.entries[kind]
            bare[i] = MapColorTable.bare(entry, checker, hatched = false)
            hatched[i] = MapColorTable.bare(entry, checker, hatched = Math.floorMod(x + y, 8) == 0)
        }
    }

    /** One forecast step read at the middle of every cell. Main value 0..1, or negative if missing. */
    private inner class Moment {
        var source: Bitmap? = null
        val main = FloatArray(size)
        val snow = FloatArray(size)

        fun read(slice: Bitmap, offsetX: Float, offsetY: Float, texelsPerCell: Float) {
            if (source === slice) return
            source = slice
            val w = slice.width
            val h = slice.height
            val texels = IntArray(w * h)
            slice.getPixels(texels, 0, w, 0, 0, w, h)
            for (r in 0 until rows) {
                val fy = (firstRow + r) * texelsPerCell + offsetY - 0.5f
                for (c in 0 until columns) {
                    val i = r * columns + c
                    val fx = (firstColumn + c) * texelsPerCell + offsetX - 0.5f
                    if (fx < 0f || fy < 0f || fx > w - 1f || fy > h - 1f) {
                        main[i] = -1f
                        continue
                    }
                    val x = minOf(fx.toInt(), w - 2)
                    val y = minOf(fy.toInt(), h - 2)
                    val tx = fx - x
                    val ty = fy - y
                    val a = texels[y * w + x]
                    val b = texels[y * w + x + 1]
                    val d = texels[(y + 1) * w + x]
                    val e = texels[(y + 1) * w + x + 1]
                    fun blend(shift: Int): Float {
                        val north = (a shr shift and 0xFF) + ((b shr shift and 0xFF) - (a shr shift and 0xFF)) * tx
                        val south = (d shr shift and 0xFF) + ((e shr shift and 0xFF) - (d shr shift and 0xFF)) * tx
                        return (north + (south - north) * ty) / 255f
                    }
                    main[i] = if (blend(0) < 0.98f) -1f else blend(16)
                    snow[i] = blend(8)
                }
            }
        }
    }

    /** Draws the forecast for [epochSec] into [out], which is [columns] x [rows]. */
    fun paint(epochSec: Double, strength: Float, out: Bitmap) {
        val slice = field.slice(epochSec, geometry)
        if (slice == null) {
            out.setPixels(hatched, 0, columns, 0, 0, columns, rows)
            return
        }
        if (strength != tableStrength) {
            table = MapColorTable(ramp, palette.height, strength)
            tableStrength = strength
        }
        if (after.source === slice.before) before = after.also { after = before }
        before.read(slice.before, slice.offset.x, slice.offset.y, slice.texelsPerCell)
        after.read(slice.after, slice.offset.x, slice.offset.y, slice.texelsPerCell)
        val a = before
        val b = after
        val mix = slice.hourMix
        val last = palette.width - 1
        val hasSnow = field.layer == WeatherMapLayer.PRECIPITATION
        for (r in 0 until rows) {
            val y = firstRow + r
            for (c in 0 until columns) {
                val i = r * columns + c
                val from = a.main[i]
                val to = b.main[i]
                if (from < 0f || to < 0f) {
                    pixels[i] = hatched[i]
                    continue
                }
                if (hasSnow && from == 0f && to == 0f) {
                    pixels[i] = bare[i]
                    continue
                }
                val x = firstColumn + c
                val order = threshold[(y and 7) * 8 + (x and 7)]
                val step = minOf(((from + (to - from) * mix) * last + order).toInt(), last)
                val isSnow = hasSnow && a.snow[i] + (b.snow[i] - a.snow[i]) * mix >= order + 0.004f
                val fleck = if (isSnow && isFlake(x, y)) 1 else 0
                pixels[i] = table.color(ground[i].toInt(), if (isSnow) 1 else 0, step, fleck)
            }
        }
        out.setPixels(pixels, 0, columns, 0, 0, columns, rows)
    }

    private fun isFlake(x: Int, y: Int): Boolean {
        val bx = Math.floorDiv(x, 6).toFloat()
        val by = Math.floorDiv(y, 6).toFloat()
        return x - bx.toInt() * 6 == (hash21(bx, by) * 5f).toInt() && y - by.toInt() * 6 == (hash21(bx + 17f, by + 17f) * 5f).toInt()
    }
}
