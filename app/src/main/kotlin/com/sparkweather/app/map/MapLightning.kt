package com.sparkweather.app.map

import com.sparkweather.core.model.GridVariable
import com.sparkweather.core.model.WeatherGrid
import com.sparkweather.core.model.WeatherMapLayer
import com.sparkweather.core.model.WebMercator
import com.sparkweather.core.model.sampleTime
import com.sparkweather.core.shaders.MapEffects
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

/**
 * Where the hourly forecast names a thunderstorm. Nothing flashes anywhere else: a place with no
 * weather code, or with a storm but no precipitation to light up, stays dark.
 */
internal class Thunderstorms(private val grid: WeatherGrid) {
    /** False for most forecasts, which then cost nothing more. */
    val isForecast: Boolean = grid.exceeds(GridVariable.THUNDER, 0.5f)

    private fun time(epochSec: Double) = WeatherMapLayer.PRECIPITATION.sampleTime(epochSec, grid.stepSec)

    /** 0..1 at a place between forecast points and hours; 0 where the forecast does not say. */
    fun thunder(x: Double, y: Double, epochSec: Double): Float =
        grid.sample(GridVariable.THUNDER, x, y, time(epochSec)).let { if (it.isNaN()) 0f else it }

    private fun rain(x: Double, y: Double, epochSec: Double): Float =
        grid.sample(GridVariable.PRECIPITATION_MM, x, y, time(epochSec)).let { if (it.isNaN()) 0f else it }

    /** Whether a flash may start at this place and time. */
    fun allows(x: Double, y: Double, epochSec: Double): Boolean =
        thunder(x, y, epochSec) >= LightningSchedule.MIN_THUNDER && rain(x, y, epochSec) >= LightningSchedule.MIN_RAIN_MM

    /** Whether any place on the map has a storm with rain within [hours] from [epochSec]. */
    fun isNear(epochSec: Double, hours: Int): Boolean {
        for (h in 0..hours) for (row in 0 until grid.rows) for (column in 0 until grid.columns) {
            val at = time(epochSec + h * 3600.0)
            if (grid.at(GridVariable.THUNDER, column, row, at) >= 0.5f &&
                grid.at(GridVariable.PRECIPITATION_MM, column, row, at) >= LightningSchedule.MIN_RAIN_MM
            ) return true
        }
        return false
    }

    /**
     * The forecast point with a storm in the rectangle that [rank] puts first, as world x and y,
     * or null if there is none. Points are told apart the same way on every map of the same place.
     */
    fun strike(left: Double, top: Double, right: Double, bottom: Double, epochSec: Double, rank: (Long) -> Long): Pair<Double, Double>? {
        val spacing = grid.spacing
        val at = time(epochSec)
        var best: Pair<Double, Double>? = null
        var bestRank = Long.MAX_VALUE
        val firstColumn = maxOf(ceil((left - grid.left) / spacing).toInt(), 0)
        val lastColumn = minOf(floor((right - grid.left) / spacing).toInt(), grid.columns - 1)
        val firstRow = maxOf(ceil((top - grid.top) / spacing).toInt(), 0)
        val lastRow = minOf(floor((bottom - grid.top) / spacing).toInt(), grid.rows - 1)
        for (row in firstRow..lastRow) for (column in firstColumn..lastColumn) {
            // Written so that a missing value is no storm
            if (!(grid.at(GridVariable.THUNDER, column, row, at) >= 0.5f)) continue
            if (!(grid.at(GridVariable.PRECIPITATION_MM, column, row, at) >= LightningSchedule.MIN_RAIN_MM)) continue
            val wrapped = Math.floorMod(grid.firstColumn + column, grid.pointsPerWorld)
            val place = (grid.level.toLong() shl 48) or (wrapped.toLong() shl 24) or (grid.firstRow + row).toLong()
            val order = rank(place)
            if (order < bestRank) {
                bestRank = order
                best = (grid.firstColumn + column) * spacing to (grid.firstRow + row) * spacing
            }
        }
        return best
    }

    val spacing: Double get() = grid.spacing
}

/**
 * When and where lightning flashes. Time is cut into slots and the ground into tiles; a tile with
 * a storm flashes in a slot by chance, at most once. Everything is drawn from the tile and the
 * slot alone, so the card and the full map flash alike, and it is all kept comfortable to look at:
 * small, sparse, and never quick in one place.
 */
internal object LightningSchedule {
    const val SLOT_SEC = 1.6
    /** A flash starts this early in its slot, which keeps two in one place at least 1.2 s apart. */
    const val START_WITHIN_SEC = 0.4
    /** From the first light to the last. */
    const val FLASH_SEC = 0.78f
    /** Tiles are between this and twice as wide: a phone screen holds five to twenty. */
    const val TILE_DP = 124.0
    /**
     * Chance that the smallest tile with a storm flashes in a slot. A wider tile is that much more
     * likely to, which keeps a lone storm at a flash every four to eight seconds and a storm from
     * edge to edge of a phone at about two a second.
     */
    const val CHANCE = 0.2f
    const val MIN_RADIUS_DP = 18f
    const val MAX_RADIUS_DP = 30f
    /** A flash is off its forecast point by at most this, or 0.4 of the way to the next. */
    const val MAX_STRAY_DP = 24.0
    /** A trace of rain is drawn too thin to light up. */
    const val MIN_RAIN_MM = 0.2f
    /** Between forecast points, this much of a storm is still one. */
    const val MIN_THUNDER = 0.4f

    fun slotOf(epochSec: Double): Long = floor(epochSec / SLOT_SEC).toLong()

    /** Tiles across the world at [zoom], a power of two. */
    fun tilesPerWorld(zoom: Double): Double {
        val exact = WebMercator.WORLD_DP * 2.0.pow(zoom) / TILE_DP
        return 2.0.pow(floor(ln(exact) / ln(2.0)))
    }

    /** dp across the world at [zoom]. */
    fun worldDp(zoom: Double): Double = WebMercator.WORLD_DP * 2.0.pow(zoom)

    /** Chance that a tile with a storm flashes in a slot at [zoom]. */
    fun chance(zoom: Double): Float = (CHANCE * worldDp(zoom) / tilesPerWorld(zoom) / TILE_DP).toFloat()

    /**
     * Light of a flash [seconds] after it began, 0..1: up at once and long enough to be seen, a dip, one weaker stroke after
     * it, with [strokes] of 3 a faint third, and then a soft way out.
     */
    fun envelope(seconds: Float, strokes: Int): Float {
        if (seconds <= 0f || seconds >= FLASH_SEC) return 0f
        val times = if (strokes >= 3) LONG_TIMES else SHORT_TIMES
        val lights = if (strokes >= 3) LONG_LIGHTS else SHORT_LIGHTS
        for (k in 1 until times.size) {
            if (seconds < times[k]) {
                val t = (seconds - times[k - 1]) / (times[k] - times[k - 1])
                return lights[k - 1] + (lights[k] - lights[k - 1]) * t
            }
        }
        val left = 1f - (seconds - times.last()) / (FLASH_SEC - times.last())
        return lights.last() * left * left
    }

    private val SHORT_TIMES = floatArrayOf(0f, 0.035f, 0.075f, 0.13f, 0.18f, 0.28f)
    private val SHORT_LIGHTS = floatArrayOf(0f, 1f, 1f, 0.38f, 0.72f, 0.28f)
    private val LONG_TIMES = floatArrayOf(0f, 0.035f, 0.075f, 0.13f, 0.18f, 0.28f, 0.325f)
    private val LONG_LIGHTS = floatArrayOf(0f, 1f, 1f, 0.38f, 0.72f, 0.28f, 0.36f)

    /** A number in 0..1 that depends on nothing but what it is given. */
    fun roll(a: Long, b: Long, c: Long, salt: Int): Float {
        var z = a * -0x61c8864680b583ebL + b * -0x4b47d0c5e2a8fb6dL + c * 0x2545F4914F6CDD1DL + salt * 0x632BE59BD9B4E019L
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        z = z xor (z ushr 31)
        return (z ushr 40).toFloat() / (1 shl 24)
    }

    /** Places in an order that changes with every slot. */
    fun rank(place: Long, slot: Long): Long {
        var z = place * -0x61c8864680b583ebL + slot * -0x4b47d0c5e2a8fb6dL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return (z xor (z ushr 31)) ushr 1
    }
}

/** One flash, tied to the ground. */
internal class LightningFlash(
    val x: Double,
    val y: Double,
    val radius: Double,
    val startSec: Double,
    val strength: Float,
    val strokes: Int
)

/**
 * The flashes one map shows. [advance] starts those that are due and forgets those that are over;
 * a flash keeps its place on the ground through pans and zooms.
 *
 * Not thread safe.
 */
internal class MapLightning {
    private val flashes = ArrayList<LightningFlash>()
    private val decided = HashSet<Long>()
    private var slot = Long.MIN_VALUE

    val isFlashing: Boolean get() = flashes.isNotEmpty()
    val active: List<LightningFlash> get() = flashes

    fun clear() {
        flashes.clear()
        decided.clear()
    }

    /**
     * [nowSec] is the time on the clock, which paces the flashes. [forecastSec] is the time the map
     * shows: only a storm forecast for then and there flashes. The view is in world units.
     */
    fun advance(
        nowSec: Double,
        forecastSec: Double,
        storms: Thunderstorms?,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        zoom: Double
    ) {
        for (k in flashes.indices.reversed()) if (nowSec - flashes[k].startSec >= LightningSchedule.FLASH_SEC) flashes.removeAt(k)
        val now = LightningSchedule.slotOf(nowSec)
        if (now != slot) {
            slot = now
            decided.clear()
        }
        if (storms == null || !storms.isForecast) return

        val tiles = LightningSchedule.tilesPerWorld(zoom)
        val perWorld = tiles.toLong()
        val perDp = 1.0 / LightningSchedule.worldDp(zoom)
        // The tiles lie elsewhere in every slot, so that no grid shows over time
        val shiftX = LightningSchedule.roll(now, 0, 0, 1).toDouble()
        val shiftY = LightningSchedule.roll(now, 0, 0, 2).toDouble()
        val slotStart = now * LightningSchedule.SLOT_SEC
        val chance = LightningSchedule.chance(zoom)
        for (ty in floor(top * tiles + shiftY).toLong()..floor(bottom * tiles + shiftY).toLong()) {
            for (tx in floor(left * tiles + shiftX).toLong()..floor(right * tiles + shiftX).toLong()) {
                val wrapped = Math.floorMod(tx, perWorld)
                val key = (tx shl 32) xor (ty and 0xFFFFFFFFL)
                if (key in decided) continue
                val tile = wrapped * 65_536L + ty + perWorld * 4_294_967_296L
                val start = slotStart + LightningSchedule.roll(tile, now, 0, 3) * LightningSchedule.START_WITHIN_SEC
                if (nowSec < start) continue
                decided.add(key)
                // A tile that only now came into view: its flash would begin half-way
                if (nowSec - start > MAX_LATE_SEC) continue
                if (LightningSchedule.roll(tile, now, 0, 4) >= chance) continue

                val tileLeft = (tx - shiftX) / tiles
                val tileTop = (ty - shiftY) / tiles
                val place = storms.strike(tileLeft, tileTop, tileLeft + 1 / tiles, tileTop + 1 / tiles, forecastSec) {
                    LightningSchedule.rank(it, now)
                } ?: continue
                val radius = LightningSchedule.MIN_RADIUS_DP +
                    (LightningSchedule.MAX_RADIUS_DP - LightningSchedule.MIN_RADIUS_DP) * LightningSchedule.roll(tile, now, 0, 5)
                val stray = min(LightningSchedule.MAX_STRAY_DP * perDp, 0.4 * storms.spacing)
                // Kept clear of the tile's edge, so the light of two tiles never meets
                val edge = LightningSchedule.MAX_RADIUS_DP * perDp
                val x = (place.first + (LightningSchedule.roll(tile, now, 0, 6) * 2 - 1) * stray)
                    .coerceIn(tileLeft + edge, tileLeft + 1 / tiles - edge)
                val y = (place.second + (LightningSchedule.roll(tile, now, 0, 7) * 2 - 1) * stray)
                    .coerceIn(tileTop + edge, tileTop + 1 / tiles - edge)
                if (!storms.allows(x, y, forecastSec)) continue
                flashes.add(
                    LightningFlash(
                        x = x,
                        y = y,
                        radius = radius * perDp,
                        startSec = start,
                        strength = 0.78f + 0.22f * LightningSchedule.roll(tile, now, 0, 8),
                        strokes = if (LightningSchedule.roll(tile, now, 0, 9) < 0.4f) 3 else 2
                    )
                )
            }
        }
    }

    /**
     * Hands the flashes to the renderer as they are at [nowSec], in cells of [plate]. A flash dims
     * if the forecast the map shows has moved on from its storm.
     */
    fun write(effects: MapEffects, plate: PlateGeometry, nowSec: Double, forecastSec: Double, storms: Thunderstorms?) {
        effects.clearFlashes()
        if (storms == null) return
        for (flash in flashes) {
            val light = flash.strength * LightningSchedule.envelope((nowSec - flash.startSec).toFloat(), flash.strokes) *
                (storms.thunder(flash.x, flash.y, forecastSec) / 0.5f).coerceIn(0f, 1f)
            effects.addFlash(
                x = ((flash.x - plate.left) * plate.cellsPerWorld).toFloat(),
                y = ((flash.y - plate.top) * plate.cellsPerWorld).toFloat(),
                radius = (flash.radius * plate.cellsPerWorld).toFloat(),
                light = light
            )
        }
    }

    private companion object {
        /** A frame or two late is a flash seen from its start; later than this it is left out. */
        const val MAX_LATE_SEC = 0.12
    }
}

/**
 * The snow and lightning of one map as time passes, for either renderer. Stopped, flakes are still
 * and nothing flashes, which is also what Reduce Motion gets.
 *
 * Not thread safe.
 */
internal class MapLiveEffects {
    private val effects = MapEffects()
    private val lightning = MapLightning()
    private var nowSec = 0.0
    private var snowSec = 0.0

    val isFlashing: Boolean get() = lightning.isFlashing

    /**
     * Moves on to [nowSec] on the clock, see [MapLightning.advance]. True if the map has to be
     * drawn again for it: a flash is on or has just ended, or the flakes have taken a step.
     */
    fun advance(
        nowSec: Double,
        forecastSec: Double,
        storms: Thunderstorms?,
        hasSnow: Boolean,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        zoom: Double
    ): Boolean {
        val wasFlashing = lightning.isFlashing
        lightning.advance(nowSec, forecastSec, storms, left, top, right, bottom, zoom)
        this.nowSec = nowSec
        val snows = hasSnow && (effects.snow.isStill || nowSec - snowSec >= SNOW_STEP_SEC)
        if (snows) {
            effects.snow.moveTo(nowSec)
            snowSec = nowSec
        }
        return snows || wasFlashing || lightning.isFlashing
    }

    fun stop() {
        lightning.clear()
        effects.snow.stop()
        effects.clearFlashes()
    }

    /** What to draw [plate] with, at the time last given to [advance]. */
    fun on(plate: PlateGeometry, forecastSec: Double, storms: Thunderstorms?, flashPeak: Float = 1f, snowPeak: Float = 1f): MapEffects {
        lightning.write(effects, plate, nowSec, forecastSec, storms)
        effects.flashPeak = flashPeak
        effects.snowPeak = snowPeak
        return effects
    }

    companion object {
        /** Flakes fade in three tones over a second or so: eleven looks a second are plenty. */
        const val SNOW_STEP_SEC = 0.09
    }
}
