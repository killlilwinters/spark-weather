package com.sparkweather.core.shaders

import com.sparkweather.core.shaders.SkyMath.smoothstep
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * How deep in the cloud a strike runs at each height. It starts inside, where the cloud in front
 * hides it and glows with its light, and comes out below the cloud's base, in front of everything.
 */
internal class BoltDepth(
    /** The height it comes out at, as a fraction of the sky's. */
    val base: Float,
    /** How far behind the cloud's face it is above that, in heights of the sky. */
    val inside: Float,
    /** How far in front of the cloud it is below. */
    val front: Float
) {
    /** Behind the cloud's face if positive, in front of it if negative. */
    fun at(y: Float): Float = inside + (-front - inside) * smoothstep(base - 0.07f, base + 0.02f, y)
}

/**
 * Draws a [BoltShape] on the sky's cells: crisp lines one to four cells wide, never smoothed.
 *
 * Each cell is an opaque ARGB pixel for the sky shader:
 *  - red: its light at the return stroke, the channel's core at 255
 *  - green: when the leader reaches it, [BoltShape.arrival]: drawing only compares it with a time
 *  - blue, upper half: how long it glows on; the channel longest, tips of branches least
 *  - blue, lower half: when the return stroke comes by, [BoltShape.struck] out of [STRUCK_SPAN]
 */
internal object BoltRaster {
    /** A cell beside the core of a wide line has this share of its light: a stepped tone, not a blur. */
    const val FLANK = 0.6f

    /** Cells with at least this much blue belong to the channel, which later strokes light again. */
    const val CHANNEL_KEEPS = 0.9f

    /** The longest way the return stroke has: up the channel and down a branch as long again. */
    const val STRUCK_SPAN = 2f

    /**
     * Width of the channel in cells: about 3.5 dp on a phone, whose sky is 270 cells high at the
     * coarsest pixel size and 1080 at the finest.
     */
    fun channelWidth(gridH: Int): Int = (gridH / 250f).roundToInt().coerceIn(1, 4)

    /**
     * [hides] is how thick the cloud is at a place (fractions of the sky), see [CloudField]; with
     * [depth] it decides which cells the cloud covers. [into] is cleared first.
     */
    fun draw(
        shape: BoltShape,
        seed: Long,
        width: Int,
        height: Int,
        into: IntArray,
        depth: BoltDepth? = null,
        hides: ((u: Float, v: Float) -> Float)? = null
    ) {
        into.fill(OPAQUE, 0, width * height)
        val pen = Pen(width, height, into, shape.aspect, depth, hides)
        val channel = channelWidth(height)
        for (i in 0 until shape.size) {
            val from = shape.parent[i]
            if (from < 0) continue
            val level = shape.level[i]
            val isChannel = shape.order[i] == 0
            pen.cells = when {
                isChannel -> channel
                level >= 0.6f -> (channel - 1).coerceAtLeast(1)
                level >= 0.3f -> (channel - 2).coerceAtLeast(1)
                else -> 1
            }
            pen.light = if (isChannel) 1f else BRANCH_FLOOR + (1f - BRANCH_FLOOR) * level
            pen.arrival = shape.arrival[i]
            pen.struck = shape.struck[i]
            pen.keeps = if (isChannel) 1f else (0.12f + 0.7f * level).coerceAtMost(CHANNEL_KEEPS - 0.08f)
            kink(pen, seed * 7919L + i, 1, shape.x[from], shape.y[from], shape.x[i], shape.y[i])
        }
    }

    /**
     * Kinks on every scale: the middle of a step is moved aside by a share of its length, and so on
     * for each half down to a few cells. The same step is kinked the same way at every cell size,
     * only less deeply on a coarse grid.
     */
    private fun kink(pen: Pen, seed: Long, part: Int, x0: Float, y0: Float, x1: Float, y1: Float) {
        val length = hypot(x1 - x0, y1 - y0)
        if (length * pen.height <= FINEST_CELLS || part >= DEEPEST) {
            pen.line(x0, y0, x1, y1)
            return
        }
        val aside = (unit(seed, part) + unit(seed, part + DEEPEST) - 1f) * ROUGH
        val mx = (x0 + x1) / 2f - (y1 - y0) * aside
        val my = (y0 + y1) / 2f + (x1 - x0) * aside
        kink(pen, seed, part * 2, x0, y0, mx, my)
        kink(pen, seed, part * 2 + 1, mx, my, x1, y1)
    }

    /** A number in 0..1 that depends only on what it is given. */
    private fun unit(a: Long, b: Int): Float {
        var z = a * -0x61c8864680b583ebL + b * -0x4b47d0c5e2a8fb6dL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        z = z xor (z ushr 31)
        return (z ushr 40).toFloat() / (1 shl 24)
    }

    /** The shader's 8x8 Bayer matrix, 0 to just under 1. */
    fun bayer8(x: Int, y: Int): Float = bayer2(x, y) + 0.25f * bayer2(x shr 1, y shr 1) + 0.0625f * bayer2(x shr 2, y shr 2)

    private fun bayer2(x: Int, y: Int): Float {
        val v = (x and 1) * 0.5f + (y and 1) * 0.75f
        return v - floor(v)
    }

    private class Pen(
        val width: Int,
        val height: Int,
        val cellsOut: IntArray,
        val aspect: Float,
        val depth: BoltDepth?,
        val hides: ((Float, Float) -> Float)?
    ) {
        var cells = 1
        var light = 1f
        var arrival = 0f
        var struck = 0f
        var keeps = 1f

        /** A stepped line between two places given in heights of the sky. */
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) {
            var cx = floor(x0 * height).toInt()
            var cy = floor(y0 * height).toInt()
            val ex = floor(x1 * height).toInt()
            val ey = floor(y1 * height).toInt()
            val dx = abs(ex - cx)
            val dy = abs(ey - cy)
            val sx = if (cx < ex) 1 else -1
            val sy = if (cy < ey) 1 else -1
            // Thickened across the way it mostly runs
            val isSteep = dy >= dx
            var err = dx - dy
            while (true) {
                stamp(cx, cy, isSteep)
                if (cx == ex && cy == ey) break
                val e2 = 2 * err
                if (e2 > -dy) { err -= dy; cx += sx }
                if (e2 < dx) { err += dx; cy += sy }
            }
        }

        private fun stamp(cx: Int, cy: Int, isSteep: Boolean) {
            val first = -((cells - 1) / 2)
            for (k in 0 until cells) {
                val off = first + k
                val isFlank = cells >= 2 && (k == cells - 1 || cells >= 3 && k == 0)
                put(if (isSteep) cx + off else cx, if (isSteep) cy else cy + off, if (isFlank) light * FLANK else light)
            }
        }

        private fun put(cx: Int, cy: Int, value: Float) {
            if (cx < 0 || cy < 0 || cx >= width || cy >= height) return
            val v = (cy + 0.5f) / height
            val behind = depth?.at(v) ?: -1f
            if (behind > 0f && hides != null) {
                // Beer-Lambert through the cloud in front; what is left of the channel is taken
                // cell by cell through the matrix, as the clouds take the moon
                val seen = exp(-HIDING * behind * hides.invoke((cx + 0.5f) / width, v))
                if (seen <= bayer8(cx, cy)) return
            }
            val at = cy * width + cx
            val red = (value * 255f).roundToInt().coerceIn(1, 255)
            if (red <= (cellsOut[at] shr 16 and 0xFF)) return
            val green = (arrival * 255f).roundToInt().coerceIn(0, 255)
            // Two numbers of sixteen steps each; the texture is read cell by cell, never smoothed
            val blue = (keeps * 15f).roundToInt().coerceIn(0, 15) * 16 + (struck / STRUCK_SPAN * 15f).roundToInt().coerceIn(0, 15)
            cellsOut[at] = OPAQUE or (red shl 16) or (green shl 8) or blue
        }
    }

    private const val OPAQUE = 0xFF shl 24

    /** A step is kinked until its parts are this short, and never more than five times over. */
    private const val FINEST_CELLS = 4.5f
    private const val DEEPEST = 32

    /** How far aside the middle goes, as a share of the length: turns of about 17 degrees. */
    private const val ROUGH = 0.3f

    /** The faintest tip still has this share of the channel's light, or it would not be seen at all. */
    private const val BRANCH_FLOOR = 0.3f

    /** Optical depth of the cloud in front, per height of the sky behind its face and unit of thickness. */
    private const val HIDING = 70f
}
