package com.sunsetweather.app.map

import android.graphics.Canvas
import com.sunsetweather.core.shaders.PixelQuadBatch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.random.Random

/**
 * Pixel streaks carried by the forecast wind. Their positions are map cells, so they stay on the
 * ground while the map is dragged, and their screen speed depends only on the wind, not on zoom.
 */
internal class WindStreaks(private val random: Random = Random.Default) {
    private var count = 0
    private var x = DoubleArray(0)
    private var y = DoubleArray(0)
    private var age = FloatArray(0)
    private var life = FloatArray(0)
    private var length = IntArray(0)
    private var filled = IntArray(0)
    private var trailX = LongArray(0)
    private var trailY = LongArray(0)
    private var cellsPerWorld = 0.0
    private val bands = Array(BANDS) { FloatArray(1024) }
    private val bandSize = IntArray(BANDS)
    private val batch = PixelQuadBatch()

    private fun resize(wanted: Int) {
        if (wanted == count) return
        count = wanted
        x = DoubleArray(count)
        y = DoubleArray(count)
        age = FloatArray(count)
        life = FloatArray(count)
        length = IntArray(count)
        filled = IntArray(count)
        trailX = LongArray(count * TRAIL)
        trailY = LongArray(count * TRAIL)
    }

    /** Moves everything by [seconds]. The view is in world units. */
    fun advance(
        seconds: Float,
        wind: WindMoment,
        cells: Double,
        cellsPerDp: Float,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double
    ) {
        val areaDp = (right - left) * cells * (bottom - top) * cells / (cellsPerDp * cellsPerDp)
        resize((areaDp / DP_PER_STREAK).toInt().coerceIn(12, MAX_STREAKS))
        if (cells != cellsPerWorld) {
            // Another zoom has another grid: trails cannot be carried over
            cellsPerWorld = cells
            life.fill(0f)
        }
        val padX = (right - left) * 0.08
        val padY = (bottom - top) * 0.08
        for (i in 0 until count) {
            age[i] += seconds
            val outside = x[i] < left - padX || x[i] > right + padX || y[i] < top - padY || y[i] > bottom + padY
            if (age[i] >= life[i] || outside) {
                val isFirst = life[i] == 0f
                x[i] = left - padX + random.nextDouble() * (right - left + 2 * padX)
                y[i] = top - padY + random.nextDouble() * (bottom - top + 2 * padY)
                life[i] = 1.6f + random.nextFloat() * 2.4f
                // Start mid-life the first time, so the map is not empty and then full at once
                age[i] = if (isFirst) random.nextFloat() * life[i] * 0.7f else 0f
                filled[i] = 0
            }
            val u = wind.east(x[i], y[i])
            val v = wind.north(x[i], y[i])
            if (u.isNaN() || v.isNaN()) {
                filled[i] = 0
                continue
            }
            val speed = hypot(u, v)
            if (speed < 0.05f) continue
            length[i] = (8f + speed * 1.6f).toInt().coerceAtMost(TRAIL)
            val travel = (8f + speed * 5.5f) * cellsPerDp * seconds
            val steps = ceil(travel).toInt().coerceIn(1, 12)
            val dx = u / speed * travel / steps / cells
            val dy = -v / speed * travel / steps / cells
            repeat(steps) {
                x[i] += dx
                y[i] += dy
                push(i, floor(x[i] * cells).toLong(), floor(y[i] * cells).toLong())
            }
        }
    }

    private fun push(i: Int, cx: Long, cy: Long) {
        val base = i * TRAIL
        if (filled[i] > 0 && trailX[base] == cx && trailY[base] == cy) return
        // A step round a corner leaves a needless elbow: drop it to keep diagonals one cell thin
        val hasElbow = filled[i] > 1 &&
            (trailX[base] == cx || trailY[base] == cy) &&
            abs(trailX[base + 1] - cx) == 1L && abs(trailY[base + 1] - cy) == 1L
        val keepFrom = if (hasElbow) 1 else 0
        val moved = min(filled[i] - keepFrom, TRAIL - 1)
        System.arraycopy(trailX, base + keepFrom, trailX, base + 1, moved)
        System.arraycopy(trailY, base + keepFrom, trailY, base + 1, moved)
        trailX[base] = cx
        trailY[base] = cy
        filled[i] = moved + 1
    }

    fun draw(canvas: Canvas, plate: PlateGeometry, originX: Float, originY: Float, cellPx: Float) {
        if (plate.cellsPerWorld != cellsPerWorld) return
        bandSize.fill(0)
        for (i in 0 until count) {
            val shown = min(filled[i], length[i])
            if (shown < 2) continue
            val fade = min(1f, min(age[i] / 0.35f, (life[i] - age[i]) / 0.5f)).coerceAtLeast(0f)
            val base = i * TRAIL
            for (k in 0 until shown) {
                val strength = fade * (1f - k.toFloat() / shown)
                val band = (strength * BANDS).toInt().coerceAtMost(BANDS - 1)
                if (strength < 0.08f) continue
                var points = bands[band]
                if (bandSize[band] + 2 > points.size) {
                    points = points.copyOf(points.size * 2)
                    bands[band] = points
                }
                points[bandSize[band]++] = originX + (trailX[base + k] - plate.firstCellX) * cellPx
                points[bandSize[band]++] = originY + (trailY[base + k] - plate.firstCellY) * cellPx
            }
        }
        // One mesh: the renderer would otherwise take thousands of points one by one
        batch.begin(canvas)
        for (band in 0 until BANDS) {
            val points = bands[band]
            for (i in 0 until bandSize[band] step 2) {
                batch.quad(points[i], points[i + 1], points[i] + cellPx, points[i + 1] + cellPx, COLORS[band])
            }
        }
        batch.end()
    }

    private companion object {
        const val TRAIL = 30
        const val BANDS = 4
        const val MAX_STREAKS = 280
        const val DP_PER_STREAK = 1100
        val COLORS = intArrayOf(0x4096DCFF, 0x70AEE4FF, 0xA8C8EEFF.toInt(), 0xF0F2FBFF.toInt())
    }
}
