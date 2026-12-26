package com.sparkweather.app.widget

import com.sparkweather.core.shaders.bayer8
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** Something solid in front of the sky of a widget. */
internal fun interface WidgetLand {
    /** A color for each cell that is not [sky], and 0 for those that are. */
    fun paint(sky: IntArray, columns: Int, rows: Int): IntArray
}

/**
 * Hills one behind another, as far as the eye can see today. Each stands at a distance, and the air in
 * front of it takes its contrast away by the law that visibility itself is defined with (Koschmieder):
 * a dark hill as far off as the visibility keeps 2% of it and is gone. So the picture is the measurement.
 *
 * @param dp cells to a dp, so that hills are as wide at every Pixel Size.
 * @param isDay hills are green under the sun and only dark at night.
 */
internal class HillsInHaze(private val visibilityKm: Float, private val dp: Float, private val seed: Int, private val isDay: Boolean) : WidgetLand {
    /** @param crest and [swing] are shares of the height of the picture, [wide] is the length of a hill in dp. */
    private class Ridge(val km: Float, val crest: Float, val swing: Float, val wide: Float, val treeDp: Float = 0f)

    override fun paint(sky: IntArray, columns: Int, rows: Int): IntArray {
        val land = IntArray(columns * rows)
        val haze = hazeOf(sky, columns, rows)
        if (!isDay) glow(land, sky, haze, columns, rows)
        Ridges.forEachIndexed { n, ridge ->
            val seen = exp(-CONTRAST_LOST * ridge.km / visibilityKm.coerceAtLeast(0.05f))
            if (seen < HARDLY) return@forEachIndexed
            val body = bodyOf(haze, n)
            val tops = IntArray(columns) { x -> top(ridge, n, x, rows) }
            for (x in 0 until columns) for (y in max(0, tops[x]) until rows) {
                // Mist gathers at the foot of a hill, where the next one begins
                val down = (y - tops[x]) / (rows * MIST_DEPTH)
                val clear = seen * (1f - MIST * down.coerceIn(0f, 1f) * (1f - seen))
                val level = clear * TONES
                val tone = (floor(level) + if (level - floor(level) > bayer8(x, y)) 1 else 0) / TONES
                land[y * columns + x] = WidgetCanvas.mix(haze, body, tone)
            }
        }
        return land
    }

    /** At night the sky is lighter low above the land, or nothing would tell the hills from it. */
    private fun glow(land: IntArray, sky: IntArray, haze: Int, columns: Int, rows: Int) {
        val foot = rows * (1f - Ridges[0].crest)
        // A clear night keeps its stars, and thick air hides them
        val height = GLOW_HEIGHT + THICK_AIR * exp(-visibilityKm / 5f)
        for (y in 0 until rows) {
            val level = (1f - (foot - y) / (rows * height)).coerceIn(0f, 1f) * TONES
            if (level <= 0f) continue
            for (x in 0 until columns) {
                val tone = (floor(level) + if (level - floor(level) > bayer8(x, y)) 1 else 0) / TONES
                if (tone > 0f) land[y * columns + x] = WidgetCanvas.mix(sky[y * columns + x], haze, tone)
            }
        }
    }

    private fun top(ridge: Ridge, n: Int, x: Int, rows: Int): Int {
        val at = x / dp / ridge.wide
        // The far ones are mountains with edges, the near ones rounded
        val rough = if (n < MOUNTAINS) 1f - abs(noise(at * 1.7f, n) * 2f - 1f) * 0.7f - noise(at * 6f, n + 31) * 0.3f
        else noise(at, n) * 0.75f + noise(at * 2.7f, n + 31) * 0.25f
        val ground = rows - (ridge.crest + ridge.swing * (rough - 0.5f)) * rows
        return (ground - tree(ridge, n, x)).roundToInt()
    }

    /** How far a fir stands out above the ground at a column: a narrow top on a wider foot, and gaps between them. */
    private fun tree(ridge: Ridge, n: Int, x: Int): Float {
        if (ridge.treeDp <= 0f) return 0f
        val pitch = max(3f, ridge.treeDp * 0.62f * dp)
        val slot = floor(x / pitch).toInt()
        var most = 0f
        for (i in slot - 1..slot + 1) {
            val size = hash(i, n + 77)
            if (size < BARE) continue
            val middle = (i + 0.5f + (hash(i, n + 91) - 0.5f) * 0.7f) * pitch
            val high = ridge.treeDp * dp * (0.5f + 0.7f * size)
            most = max(most, high * (1f - abs(x + 0.5f - middle) / (high * 0.36f).coerceAtLeast(1f)))
        }
        return most
    }

    /** The light of the air is that of the sky low above the land. */
    private fun hazeOf(sky: IntArray, columns: Int, rows: Int): Int {
        val row = (rows * (1f - Ridges[0].crest)).toInt().coerceIn(0, rows - 1)
        var r = 0
        var g = 0
        var b = 0
        var n = 0
        for (y in max(0, row - HAZE_ROWS)..row) for (x in 0 until columns) sky[y * columns + x].let {
            r += it ushr 16 and 0xFF
            g += it ushr 8 and 0xFF
            b += it and 0xFF
            n++
        }
        val air = (0xFF shl 24) or (r / n shl 16) or (g / n shl 8) or b / n
        return if (isDay) air else WidgetCanvas.mix(air, NIGHT_GLOW, 0.6f)
    }

    /** Dark against the sky, and the nearer the greener. */
    private fun bodyOf(haze: Int, n: Int): Int {
        val near = n / (Ridges.size - 1f)
        val dark = WidgetCanvas.mix(haze, 0xFF05090C.toInt(), 0.62f + 0.22f * near)
        return if (isDay) WidgetCanvas.mix(dark, 0xFF16321F.toInt(), 0.25f + 0.45f * near) else dark
    }

    private fun noise(x: Float, n: Int): Float {
        val whole = floor(x)
        val part = x - whole
        val ease = part * part * (3f - 2f * part)
        return hash(whole.toInt(), n) * (1f - ease) + hash(whole.toInt() + 1, n) * ease
    }

    private fun hash(i: Int, n: Int): Float {
        var h = i * 374761393 + n * 668265263 + seed * 69069
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
    }

    private companion object {
        /** At the distance that is the visibility, 2% of the contrast is left. */
        const val CONTRAST_LOST = 3.912f
        const val HARDLY = 0.015f
        const val MOUNTAINS = 2
        const val TONES = 6f
        const val MIST = 0.8f
        const val MIST_DEPTH = 0.16f
        const val HAZE_ROWS = 6
        const val NIGHT_GLOW = 0xFF3A5080.toInt()
        const val GLOW_HEIGHT = 0.2f
        const val THICK_AIR = 0.4f

        /** So many of a hundred places for a tree are empty. */
        const val BARE = 0.22f

        val Ridges = listOf(
            Ridge(km = 24f, crest = 0.46f, swing = 0.16f, wide = 95f),
            Ridge(km = 13f, crest = 0.38f, swing = 0.14f, wide = 110f),
            Ridge(km = 6f, crest = 0.30f, swing = 0.10f, wide = 88f),
            Ridge(km = 2.6f, crest = 0.23f, swing = 0.08f, wide = 120f),
            Ridge(km = 0.9f, crest = 0.16f, swing = 0.07f, wide = 100f, treeDp = 5f),
            Ridge(km = 0.15f, crest = 0.06f, swing = 0.05f, wide = 140f, treeDp = 13f)
        )
    }
}

/** The earth under the sun's way: everything below the [horizon], in pixels, lies in its shadow. */
internal class BelowHorizon(private val horizon: Int, private val cell: Int) : WidgetLand {
    override fun paint(sky: IntArray, columns: Int, rows: Int): IntArray =
        IntArray(columns * rows) { i -> if (i / columns * cell >= horizon) WidgetCanvas.mix(sky[i], 0xFF060C14.toInt(), SHADE) else 0 }

    private companion object {
        const val SHADE = 0.34f
    }
}
