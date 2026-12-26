package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.shaders.SkyMath.smoothstep
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Average wait between two falling stars. The waits are random (exponential), never regular. */
const val FALLING_STAR_MEAN_INTERVAL_S = 45f

/** Average wait between two star flares, which now and then come as a pair. */
const val STAR_FLARE_MEAN_INTERVAL_S = 4.5f

private const val FALLING_STAR_MIN_GAP_S = 8f
private const val STAR_FLARE_MIN_GAP_S = 0.9f
private const val STAR_FLARE_PAIR_CHANCE = 0.3f

/**
 * How dark and starry the sky is: 1 on a clear night, 0 by day, in twilight or under broken cloud,
 * where the night sky keeps its usual slate blue. Follows cloud cover and the sun without steps.
 */
fun nightClarity(scene: WeatherSceneState): Float =
    if (SkyDisc.isCalledNight(scene)) nightClarity(1f, scene.solarElevationDeg, scene.cloudCover) else 0f

/** The same from values, for a sky between two scenes. [canBeClear] is 1 where the forecast says night. */
internal fun nightClarity(canBeClear: Float, elevation: Float, cover: Float): Float {
    val night = 1f - smoothstep(-14f, -5f, elevation)
    val open = 1f - smoothstep(0.22f, 0.66f, cover)
    return canBeClear * (night * open)
}

/**
 * Every star of a [width] x [height] cell sky, scattered freely so that no tile grid shows.
 *
 * [map] holds one opaque ARGB pixel per cell for the sky shader:
 *  - red: brightness
 *  - green: a number the star's cells share, for its tint and twinkle
 *  - blue: the [nightClarity] at which the star starts to appear; 0 is always out
 */
class StarField(val width: Int, val height: Int, seed: Int = SEED) {
    val map = IntArray(width * height) { OPAQUE }

    /** Cells of the stars bright enough to flare, as x, y pairs. */
    val brightStars: IntArray

    init {
        val random = Random(seed)
        val area = width.toFloat() * height
        val bright = ArrayList<Int>()

        // The few crosses that also shine through gaps on cloudy nights
        repeat((area / 6900f).toInt()) {
            val kind = random.nextFloat()
            val shape = if (kind > 0.72f) HERO else if (kind > 0.35f) PLUS else POINT
            val level = if (shape === POINT) 0.52f else if (shape === PLUS) 0.92f else 1f
            plant(random, shape, level, clarity = 0f)?.let { (x, y) ->
                if (shape !== POINT) { bright += x; bright += y }
            }
        }

        // The dense field of small points on a clear night. Coarser cells get relatively more.
        val points = (650f * sqrt(area / (540f * 1080f))).toInt()
        repeat(points) {
            // More faint ones than bright ones
            val r = random.nextFloat()
            val level = 0.24f + 0.72f * r * sqrt(r)
            val kind = random.nextFloat()
            val shape = when {
                level > 0.50f && kind < 0.45f -> SOFT_PLUS
                level > 0.34f && kind < 0.80f -> BLOCK
                kind < 0.70f -> POINT
                else -> PAIR
            }
            plant(random, shape, level, clarity = 0.04f + 0.80f * random.nextFloat())?.let { (x, y) ->
                if (level > 0.62f) { bright += x; bright += y }
            }
        }
        brightStars = bright.toIntArray()
    }

    /** Returns the centre, or null if every try landed too close to another star. */
    private fun plant(random: Random, shape: FloatArray, level: Float, clarity: Float): Pair<Int, Int>? {
        val reach = if (shape === HERO) 4 else 2
        if (width <= 2 * reach || height <= 2 * reach) return null
        repeat(6) {
            val x = random.nextInt(reach, width - reach)
            val y = random.nextInt(reach, height - reach)
            if (isFree(x, y, reach + 1)) {
                val id = random.nextInt(256)
                val threshold = (clarity * 255f).toInt()
                for (i in shape.indices step SHAPE_STRIDE) {
                    val cell = (y + shape[i + 1].toInt()) * width + x + shape[i].toInt()
                    val value = (level * shape[i + 2] * 255f).toInt().coerceIn(0, 255)
                    map[cell] = OPAQUE or (value shl 16) or (id shl 8) or threshold
                }
                return x to y
            }
        }
        return null
    }

    private fun isFree(x: Int, y: Int, reach: Int): Boolean {
        for (cy in max(0, y - reach)..min(height - 1, y + reach)) {
            for (cx in max(0, x - reach)..min(width - 1, x + reach)) {
                if (map[cy * width + cx] != OPAQUE) return false
            }
        }
        return true
    }

    internal companion object {
        const val SEED = 20271
        private const val OPAQUE = 0xFF shl 24
        private const val SHAPE_STRIDE = 3

        // dx, dy, share of the star's brightness
        private val POINT = floatArrayOf(0f, 0f, 1f)
        private val PAIR = floatArrayOf(0f, 0f, 1f, 1f, 0f, 0.55f)
        private val BLOCK = floatArrayOf(0f, 0f, 1f, 1f, 0f, 0.62f, 0f, 1f, 0.62f, 1f, 1f, 0.34f)
        private val SOFT_PLUS = cross(0.34f)
        private val PLUS = cross(0.56f)
        private val HERO = cross(0.76f, 0.36f)

        private fun cross(vararg arms: Float): FloatArray {
            val cells = arrayListOf(0f, 0f, 1f)
            arms.forEachIndexed { i, share ->
                val d = i + 1f
                cells += listOf(d, 0f, share, -d, 0f, share, 0f, d, share, 0f, -d, share)
            }
            return cells.toFloatArray()
        }
    }
}

/** A star that shines for a moment. [light] runs from 0 to 1 and back. */
class StarFlare {
    var x = 0f
        private set
    var y = 0f
        private set
    var light = 0f
        private set
    private var start = 0f
    private var length = 0f

    internal val isOver: Boolean get() = length == 0f

    internal fun begin(x: Int, y: Int, start: Float, length: Float) {
        this.x = x.toFloat()
        this.y = y.toFloat()
        this.start = start
        this.length = length
    }

    /** A fast rise and a slower fall. */
    internal fun advance(t: Float) {
        if (length == 0f) return
        val p = (t - start) / length
        light = when {
            p < 0f -> 0f
            p < 0.22f -> smoothstep(0f, 0.22f, p)
            p < 1f -> { val d = 1f - (p - 0.22f) / 0.78f; d * d }
            else -> 0f
        }
        if (p >= 1f) length = 0f
    }

    internal fun clear() {
        light = 0f
        length = 0f
    }
}

/** One star falling in a straight line. Positions are cells, [light] runs from 0 to 1 and back. */
class FallingStar {
    var x = 0f
        private set
    var y = 0f
        private set
    var dirX = 1f
        private set
    var dirY = 0f
        private set
    var tail = 0f
        private set
    var light = 0f
        private set
    private var fromX = 0f
    private var fromY = 0f
    private var start = 0f
    private var length = 0f
    private var travel = 0f
    private var fullTail = 0f

    internal val isOver: Boolean get() = length == 0f

    internal fun begin(random: Random, width: Int, height: Int, start: Float) {
        // Mostly sideways and down, to either side, from anywhere in the open upper sky
        val angle = (18f + 44f * random.nextFloat()) * (PI.toFloat() / 180f)
        val side = if (random.nextBoolean()) 1f else -1f
        dirX = cos(angle) * side
        dirY = sin(angle)
        travel = width * (0.42f + 0.45f * random.nextFloat())
        val middle = width * (0.15f + 0.70f * random.nextFloat())
        fromX = middle - dirX * travel * 0.5f
        fromY = height * (0.03f + 0.26f * random.nextFloat())
        fullTail = travel * (0.24f + 0.16f * random.nextFloat())
        length = 0.65f + 0.55f * random.nextFloat()
        this.start = start
    }

    internal fun advance(t: Float) {
        if (length == 0f) return
        val p = (t - start) / length
        if (p >= 1f || p < 0f) {
            light = 0f
            if (p >= 1f) length = 0f
            return
        }
        x = fromX + dirX * travel * p
        y = fromY + dirY * travel * p
        tail = fullTail * min(1f, p * 3.5f)
        light = smoothstep(0f, 0.18f, p) * (1f - smoothstep(0.62f, 1f, p))
    }

    internal fun clear() {
        light = 0f
        length = 0f
    }
}

/**
 * Decides when stars flare and fall, on the sky's own clock. A pause just stops the clock, so
 * nothing is missed or caught up on. Call [advance] before drawing.
 */
class NightSkyEvents(private val random: Random = Random.Default) {
    val flares = arrayOf(StarFlare(), StarFlare())
    val fallingStar = FallingStar()
    private var now = -1f
    private var nextFlare = 0f
    private var nextFall = 0f

    fun advance(t: Float, field: StarField, isStill: Boolean) {
        if (isStill) {
            flares.forEach { it.clear() }
            fallingStar.clear()
            now = -1f
            return
        }
        // First call, or the clock went back
        if (now < 0f || t < now) {
            flares.forEach { it.clear() }
            fallingStar.clear()
            nextFlare = t + flareGap()
            nextFall = t + fallGap()
        }
        now = t

        if (t >= nextFlare) {
            if (flares.all { it.isOver }) {
                flare(flares[0], field, t)
                if (random.nextFloat() < STAR_FLARE_PAIR_CHANCE) {
                    flare(flares[1], field, t + 0.1f + 0.5f * random.nextFloat())
                }
            }
            nextFlare = t + flareGap()
        }
        if (t >= nextFall && fallingStar.isOver) {
            fallingStar.begin(random, field.width, field.height, t)
            nextFall = t + fallGap()
        }
        flares.forEach { it.advance(t) }
        fallingStar.advance(t)
    }

    private fun flare(flare: StarFlare, field: StarField, start: Float) {
        val stars = field.brightStars
        if (stars.isEmpty()) return
        // Prefer a star high enough to be seen above the cards
        repeat(12) {
            val i = random.nextInt(stars.size / 2) * 2
            if (stars[i + 1] < field.height * 0.52f && !isNearMoon(field, stars[i], stars[i + 1])) {
                flare.begin(stars[i], stars[i + 1], start, 0.5f + 0.8f * random.nextFloat())
                return
            }
        }
    }

    private fun isNearMoon(field: StarField, x: Int, y: Int): Boolean =
        hypot(x - SkyDisc.MOON_X * field.width, y - SkyDisc.MOON_Y * field.height) < 0.14f * field.height

    private fun flareGap() = wait(STAR_FLARE_MEAN_INTERVAL_S, STAR_FLARE_MIN_GAP_S)
    private fun fallGap() = wait(FALLING_STAR_MEAN_INTERVAL_S, FALLING_STAR_MIN_GAP_S)

    /** Exponential waits: any moment is as likely as the next, which is what looks random. */
    private fun wait(mean: Float, shortest: Float): Float =
        shortest - (mean - shortest) * ln(1f - random.nextFloat())
}
