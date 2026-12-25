package com.sparkweather.core.model

import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

enum class WeatherMapLayer(val title: String) {
    PRECIPITATION("Precipitation"),
    TEMPERATURE("Temperature"),
    AIR_QUALITY("Air Quality"),
    WIND("Wind")
}

/**
 * Wind is kept as a vector: averaging angles breaks at north, where 350 and 10 degrees meet.
 * [THUNDER] is 1 where the forecast names a thunderstorm and 0 where it does not.
 */
enum class GridVariable { TEMPERATURE_C, PRECIPITATION_MM, SNOW_FRACTION, WIND_U, WIND_V, EUROPEAN_AQI, THUNDER }

/** Position between two samples. [next] equals [index] on the last one. */
data class TimeSample(val index: Int, val next: Int, val fraction: Float) {
    companion object {
        /** Null when [epochSec] is outside the covered time. [startStep] counts steps since 1970. */
        fun at(startStep: Long, steps: Int, epochSec: Double, stepSec: Int = HOUR_SEC): TimeSample? {
            val position = epochSec / stepSec - startStep
            if (steps <= 0 || position < 0.0 || position > steps - 1.0) return null
            val index = min(floor(position).toInt(), steps - 1)
            return TimeSample(index, min(index + 1, steps - 1), (position - index).toFloat())
        }
    }
}

const val HOUR_SEC = 3600
const val QUARTER_SEC = 900

/**
 * Open-Meteo reports precipitation as the sum of the preceding step, so with hourly steps the value
 * stamped 05:00 describes 04:00-05:00 and is centred on 04:30.
 */
fun WeatherMapLayer.sampleTime(epochSec: Double, stepSec: Int = HOUR_SEC): Double =
    if (this == WeatherMapLayer.PRECIPITATION) epochSec + stepSec / 2.0 else epochSec

/** Snow share of the precipitation, from its water equivalent (Open-Meteo: 7 cm of snow = 10 mm). */
fun snowFraction(precipMm: Float, snowfallCm: Float): Float = when {
    precipMm.isNaN() || snowfallCm.isNaN() -> Float.NaN
    snowfallCm <= 0f -> 0f
    precipMm <= 0f -> 1f
    else -> min(1f, snowfallCm / 0.7f / precipMm)
}

/**
 * Whether a WMO weather code is a thunderstorm: 95 and 97 without hail, 96 and 99 with it. Like
 * precipitation, Open-Meteo's code for an hour describes the hour before it.
 */
fun isThunderstormCode(wmoCode: Int): Boolean = wmoCode in 95..99

/** [GridVariable.THUNDER] for a weather code. Missing stays missing: no code is not "no thunder". */
fun thunderOf(wmoCode: Float): Float = when {
    wmoCode.isNaN() -> Float.NaN
    isThunderstormCode(wmoCode.toInt()) -> 1f
    else -> 0f
}

/** Direction is where the wind comes from, clockwise from north. u points east, v points north. */
fun windU(speedMs: Float, directionDeg: Float): Float =
    -speedMs * kotlin.math.sin(Math.toRadians(directionDeg.toDouble())).toFloat()

fun windV(speedMs: Float, directionDeg: Float): Float =
    -speedMs * kotlin.math.cos(Math.toRadians(directionDeg.toDouble())).toFloat()

fun windFromDegrees(u: Float, v: Float): Float =
    ((Math.toDegrees(kotlin.math.atan2(-u.toDouble(), -v.toDouble())) + 360.0) % 360.0).toFloat()

/** Values at one place, as [variables] rows of [steps] values [stepSec] apart. NaN means no value. */
class PointSeries(
    val startStep: Long,
    val steps: Int,
    val fetchedAtMs: Long,
    private val variables: List<GridVariable>,
    val values: FloatArray,
    val stepSec: Int = HOUR_SEC
) {
    val hasValues: Boolean get() = values.any { !it.isNaN() }

    fun value(variable: GridVariable, epochSec: Double): Float {
        val row = variables.indexOf(variable)
        val t = TimeSample.at(startStep, steps, epochSec, stepSec)
        if (row < 0 || t == null) return Float.NaN
        val a = values[row * steps + t.index]
        return if (t.fraction == 0f) a else a + (values[row * steps + t.next] - a) * t.fraction
    }

    fun atStep(row: Int, step: Long): Float {
        val index = step - startStep
        return if (index in 0 until steps) values[row * steps + index.toInt()] else Float.NaN
    }
}

/**
 * Forecast values on a lattice that is regular in Web Mercator, so the map can interpolate them
 * linearly in screen space without any reprojection. Column i sits at x = i / [pointsPerWorld].
 */
class WeatherGrid(
    val level: Int,
    val firstColumn: Int,
    val firstRow: Int,
    val columns: Int,
    val rows: Int,
    val startStep: Long,
    val steps: Int,
    val fetchedAtMs: Long,
    private val data: Map<GridVariable, FloatArray>,
    val stepSec: Int = HOUR_SEC
) {
    val pointsPerWorld: Int get() = pointsPerWorld(level)
    val spacing: Double get() = 1.0 / pointsPerWorld
    val left: Double get() = firstColumn * spacing
    val top: Double get() = firstRow * spacing

    val covers: Boolean by lazy { data.values.any { values -> values.any { !it.isNaN() } } }

    fun timeAt(epochSec: Double): TimeSample? = TimeSample.at(startStep, steps, epochSec, stepSec)

    /** True when any point has no value for [variable] at [step]. */
    fun hasGaps(variable: GridVariable, step: Int): Boolean {
        val values = slice(variable, step) ?: return true
        return values.any { it.isNaN() }
    }

    /** One moment as rows of [columns] values, or null if this grid does not hold [variable]. */
    fun slice(variable: GridVariable, step: Int): FloatArray? {
        val values = data[variable] ?: return null
        if (step !in 0 until steps) return null
        val size = columns * rows
        return values.copyOfRange(step * size, (step + 1) * size)
    }

    /** The value at one lattice point of this grid, linear in time. NaN where there is none. */
    fun at(variable: GridVariable, column: Int, row: Int, epochSec: Double): Float {
        val values = data[variable] ?: return Float.NaN
        val t = timeAt(epochSec) ?: return Float.NaN
        if (column !in 0 until columns || row !in 0 until rows) return Float.NaN
        val cell = row * columns + column
        val a = values[t.index * columns * rows + cell]
        return if (t.fraction == 0f) a else a + (values[t.next * columns * rows + cell] - a) * t.fraction
    }

    /** Whether [variable] is above [threshold] at any point and step. */
    fun exceeds(variable: GridVariable, threshold: Float): Boolean = data[variable]?.any { it > threshold } == true

    /** Bilinear in space, linear in time. NaN outside the grid or next to a missing point. */
    fun sample(variable: GridVariable, x: Double, y: Double, epochSec: Double): Float {
        val values = data[variable] ?: return Float.NaN
        val t = timeAt(epochSec) ?: return Float.NaN
        val size = columns * rows
        val a = bilinear(values, t.index * size, columns, rows, (x - left) / spacing, (y - top) / spacing)
        if (t.fraction == 0f) return a
        val b = bilinear(values, t.next * size, columns, rows, (x - left) / spacing, (y - top) / spacing)
        return a + (b - a) * t.fraction
    }

    companion object {
        /** 37 dp between points when the map zoom equals the level: any phone screen fits one request. */
        const val POINTS_PER_TILE = 14
        fun pointsPerWorld(level: Int): Int = POINTS_PER_TILE shl level
    }
}

fun bilinear(values: FloatArray, offset: Int, columns: Int, rows: Int, cx: Double, cy: Double): Float {
    if (cx.isNaN() || cy.isNaN() || cx < 0.0 || cy < 0.0 || cx > columns - 1.0 || cy > rows - 1.0) return Float.NaN
    val c0 = min(cx.toInt(), max(columns - 2, 0))
    val r0 = min(cy.toInt(), max(rows - 2, 0))
    val fx = (cx - c0).toFloat()
    val fy = (cy - r0).toFloat()
    // A neighbour with no weight must not matter, even when it is missing
    val c1 = if (fx == 0f) c0 else min(c0 + 1, columns - 1)
    val r1 = if (fy == 0f) r0 else min(r0 + 1, rows - 1)
    val v00 = values[offset + r0 * columns + c0]
    val v10 = values[offset + r0 * columns + c1]
    val v01 = values[offset + r1 * columns + c0]
    val v11 = values[offset + r1 * columns + c1]
    val north = v00 + (v10 - v00) * fx
    val south = v01 + (v11 - v01) * fx
    return north + (south - north) * fy
}

/**
 * Catmull-Rom refinement by [factor], so the coarse lattice shows no diamond-shaped creases.
 * Clamped to the four surrounding points: smoothing must not invent a colder low or heavier rain
 * than the forecast has. A cell with a missing corner stays missing.
 */
fun refineGrid(values: FloatArray, columns: Int, rows: Int, factor: Int): FloatArray {
    val outColumns = (columns - 1) * factor + 1
    val outRows = (rows - 1) * factor + 1
    val out = FloatArray(outColumns * outRows)
    val line = FloatArray(4)

    fun at(c: Int, r: Int, fallback: Float): Float {
        val v = values[r.coerceIn(0, rows - 1) * columns + c.coerceIn(0, columns - 1)]
        return if (v.isNaN()) fallback else v
    }

    for (oy in 0 until outRows) {
        val r0 = min(oy / factor, max(rows - 2, 0))
        val r1 = min(r0 + 1, rows - 1)
        val fy = (oy - r0 * factor).toFloat() / factor
        for (ox in 0 until outColumns) {
            val c0 = min(ox / factor, max(columns - 2, 0))
            val c1 = min(c0 + 1, columns - 1)
            val fx = (ox - c0 * factor).toFloat() / factor
            val a = values[r0 * columns + c0]
            val b = values[r0 * columns + c1]
            val c = values[r1 * columns + c0]
            val d = values[r1 * columns + c1]
            val sum = a + b + c + d
            out[oy * outColumns + ox] = if (sum.isNaN()) {
                Float.NaN
            } else {
                for (k in 0..3) {
                    val r = r0 + k - 1
                    val nearLeft = if (k <= 1) a else c
                    val nearRight = if (k <= 1) b else d
                    line[k] = catmullRom(
                        at(c0 - 1, r, nearLeft), at(c0, r, nearLeft),
                        at(c1, r, nearRight), at(c0 + 2, r, nearRight), fx
                    )
                }
                catmullRom(line[0], line[1], line[2], line[3], fy)
                    .coerceIn(min(min(a, b), min(c, d)), max(max(a, b), max(c, d)))
            }
        }
    }
    return out
}

private fun catmullRom(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float =
    p1 + 0.5f * t * (p2 - p0 + t * (2f * p0 - 5f * p1 + 4f * p2 - p3 + t * (3f * (p1 - p2) + p3 - p0)))

/** Colour scale of one layer. Stops are evenly spaced along the ramp whatever their values are. */
class MapRamp(private val stops: List<Pair<Float, Long>>) {
    val values: List<Float> get() = stops.map { it.first }
    val colors: List<Long> get() = stops.map { it.second }

    /** 0..1 along the ramp. */
    fun position(value: Float): Float {
        if (value.isNaN()) return Float.NaN
        val last = stops.lastIndex
        if (value <= stops[0].first) return 0f
        for (i in 1..last) {
            val hi = stops[i].first
            if (value < hi) {
                val lo = stops[i - 1].first
                return (i - 1 + (value - lo) / (hi - lo)) / last
            }
        }
        return 1f
    }

    /** ARGB of [count] equal steps, first and last stop included. */
    fun steps(count: Int): IntArray = IntArray(count) { k ->
        val p = k.toFloat() / (count - 1) * stops.lastIndex
        val i = min(p.toInt(), stops.lastIndex - 1)
        val f = p - i
        var argb = 0
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val a = ((stops[i].second shr shift) and 0xFF).toInt()
            val b = ((stops[i + 1].second shr shift) and 0xFF).toInt()
            argb = argb or ((a + (b - a) * f + 0.5f).toInt() shl shift)
        }
        argb
    }
}

object MapRamps {
    val temperatureC = MapRamp(
        listOf(
            -40f to 0xFF513C79, -30f to 0xFF454188, -20f to 0xFF31498C, -10f to 0xFF25588F,
            0f to 0xFF236B84, 10f to 0xFF26705A, 20f to 0xFF687432, 30f to 0xFF905926,
            40f to 0xFF832D29, 50f to 0xFF5A192E
        )
    )
    /** One bright blue, lighter with the wind. */
    val windMs = MapRamp(
        listOf(0f to 0xFF12659B, 15f to 0xFF2F92CC, 25f to 0xFF62BBE8, 35f to 0xFFB4E8FA)
    )
    /** mm per hour. Fully transparent below a trace, so dry ground is plain map. */
    val rainMm = MapRamp(
        listOf(
            0.05f to 0x00000000, 0.2f to 0xFF1F5C94, 0.7f to 0xFF2C80C4, 2f to 0xFF45A8E6,
            4f to 0xFF3BC4B0, 8f to 0xFFE0C04A, 16f to 0xFFE0703A, 32f to 0xFFC03A78
        )
    )
    val snowMm = MapRamp(
        listOf(
            0.05f to 0x00000000, 0.2f to 0xFF55688C, 0.7f to 0xFF7E92B8, 2f to 0xFFA6B8D8,
            4f to 0xFFC8D4EC, 8f to 0xFFE2E6F6, 16f to 0xFFEEDDF6, 32f to 0xFFF0C6F0
        )
    )
    /** European AQI bands: good, fair, moderate, poor, very poor, extremely poor. */
    val europeanAqi = MapRamp(
        listOf(
            0f to 0xFF18595E, 20f to 0xFF246C55, 40f to 0xFF5B7234, 60f to 0xFF8D712D,
            80f to 0xFF8B462D, 100f to 0xFF6E243A, 150f to 0xFF4B2050
        )
    )

    fun of(layer: WeatherMapLayer): MapRamp = when (layer) {
        WeatherMapLayer.PRECIPITATION -> rainMm
        WeatherMapLayer.TEMPERATURE -> temperatureC
        WeatherMapLayer.WIND -> windMs
        WeatherMapLayer.AIR_QUALITY -> europeanAqi
    }
}

fun windSpeed(u: Float, v: Float): Float = hypot(u, v)
