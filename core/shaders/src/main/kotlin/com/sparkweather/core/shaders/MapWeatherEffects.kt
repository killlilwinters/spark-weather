package com.sparkweather.core.shaders

import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Snowflakes on the map. The ground is cut into blocks of [BLOCK] cells, each with [SLOTS] flakes.
 * A flake fades in on one cell, stays, fades out, and starts its next life on another cell of its
 * block, so the snow twinkles without anything moving.
 *
 * The map is drawn by a shader and its card by [flake] on the CPU. Both must put every flake on the
 * same cell, so all numbers that decide a place are whole and small enough to be exact in a float,
 * and the shader source takes its constants from here.
 */
object MapSnow {
    const val BLOCK = 6
    /** A flake keeps to this many cells each way, so flakes of two blocks never touch. */
    const val SPOTS = 5
    const val SLOTS = 2
    /** Blocks after which the pattern repeats. */
    const val WRAP = 64
    /** Steps of brightness between none and full. */
    const val TONES = 3

    /** Seconds from one fade-in to the next. A block's flakes each get one of these. */
    val LIFETIMES_SEC = floatArrayOf(3.1f, 3.9f, 4.7f, 5.9f)

    /** Share of a life spent fading in, and again fading out. */
    const val FADE = 0.28f
    /** Share of a life after which the flake is gone, until the next one appears elsewhere. */
    const val GONE = 0.9f

    /** Snow share of the precipitation below which no flake shows, and from which all do. */
    const val SHARE_FROM = 0.15f
    const val SHARE_TO = 0.6f

    /** How much a flake at full brightness lifts its cell. */
    const val LIFT = 0.35f

    /**
     * Share of a flake's light on the four cells beside it. Below a third, so that the faintest
     * flake is still brighter than any glow.
     */
    const val GLOW = 0.3f

    /**
     * Radiance of a flake at its brightest, where white is 1: only an HDR display shows more of it
     * than white. In the middle tone it is half-way there.
     */
    const val LEVEL = LightLevel.FLARE

    private const val HASH = 289f

    /** Remainder of a whole number in a float. The half keeps a rounded quotient on the right side. */
    internal fun wrap(x: Float, by: Float): Float = x - by * floor((x + 0.5f) / by)

    private fun whole(x: Float, by: Float): Float = floor((x + 0.5f) / by)

    /** Shuffles 0..288. Exact for whole [x] below 578, which is all it is ever given. */
    internal fun shuffle(x: Float): Float = wrap((34f * x + 1f) * x, HASH)

    /** What a block's flakes are told apart by. */
    internal fun blockSeed(blockX: Int, blockY: Int): Float =
        shuffle(shuffle(Math.floorMod(blockX, WRAP).toFloat()) + Math.floorMod(blockY, WRAP))

    /**
     * Flake [slot] of a block at the time of [clock]: [out] gets its cell in the block, x then y,
     * and how bright it is, 0..1.
     */
    fun flake(blockX: Int, blockY: Int, slot: Int, clock: SnowClock, out: FloatArray) {
        val seed = blockSeed(blockX, blockY)
        val character = shuffle(seed + 1f + 7f * slot)
        val kind = wrap(character, 4f).toInt()
        val started = clock.age[kind] + wrap(whole(character, 4f), 64f) / 64f
        val life = clock.life[kind] + floor(started)
        val age = started - floor(started)
        val place = shuffle(shuffle(seed + 3f + 11f * slot) + wrap(life, HASH))
        out[0] = wrap(place, SPOTS.toFloat())
        out[1] = wrap(whole(place, SPOTS.toFloat()), SPOTS.toFloat())
        out[2] = if (clock.isStill) 1f - slot else brightness(age)
    }

    /** Brightness over a life: in, held, out, and gone before the next one begins. */
    fun brightness(age: Float): Float = min((age / FADE).coerceIn(0f, 1f), ((GONE - age) / FADE).coerceIn(0f, 1f))

    /**
     * How much of a flake shows where the forecast has [cover] of the full colour and [snowShare]
     * of it falls as snow. Smooth, so that flakes come and go in steps as the forecast plays
     * instead of popping.
     */
    fun presence(cover: Float, snowShare: Float): Float {
        val t = ((snowShare - SHARE_FROM) / (SHARE_TO - SHARE_FROM)).coerceIn(0f, 1f)
        return cover.coerceIn(0f, 1f) * t * t * (3f - 2f * t)
    }

    /** The step of brightness a flake is drawn with, 0..[TONES]. */
    fun tone(brightness: Float, presence: Float): Int = floor(brightness * presence * TONES + 0.5f).toInt()

    /**
     * Light of a flake of [tone] on a cell [away] cells from it, as one of 2 x [TONES] steps from
     * faint to bright, 0 for none: first its glow, then the flake.
     */
    fun fleck(tone: Int, away: Int): Int = when {
        tone == 0 || away > 1 -> 0
        away == 1 -> tone
        else -> TONES + tone
    }

    /** What such a step is worth, 0..1. */
    fun lightOf(fleck: Int): Float = if (fleck <= TONES) GLOW * fleck / TONES else (fleck - TONES).toFloat() / TONES

    /** What a flake's colour is multiplied by at its brightest, see [MapFlash.peakGain]. 1 without headroom. */
    fun peakGain(headroom: Float, intensity: Float = 1f): Float = LightLevel.shown(LEVEL, headroom, intensity).pow(1f / 2.4f)
}

/** Where every kind of flake is in its life. Still, each block shows one flake and keeps it. */
class SnowClock {
    /** Lives lived so far, wrapped to what the shuffle takes, by lifetime. */
    val life = FloatArray(MapSnow.LIFETIMES_SEC.size)
    /** How far into the present life, 0..1. */
    val age = FloatArray(MapSnow.LIFETIMES_SEC.size)
    var isStill = true
        private set

    /** The time on everybody's clock, so the card and the full map show the same flakes. */
    fun moveTo(epochSec: Double) {
        isStill = false
        for (k in life.indices) {
            val lives = epochSec / MapSnow.LIFETIMES_SEC[k]
            val whole = floor(lives)
            life[k] = (whole % 289.0).toFloat()
            age[k] = (lives - whole).toFloat()
        }
    }

    fun stop() {
        isStill = true
        life.fill(0f)
        age.fill(0f)
    }
}

/**
 * How lightning looks on the map: never a bolt, only its light scattered by the precipitation it
 * is in. Brightest in the middle and where the cloud is thick, nothing outside the cloud, in a few
 * dithered tones. While a stroke is at its brightest, a small white spark stands in its middle.
 */
object MapFlash {
    /** Flashes the shader takes at once. */
    const val MAX = 8
    const val TONES = 4
    /** How far the brightest tone goes from the cloud's colour to [COLOR]. */
    const val MIX = 0.9f
    /** Share of the light that the thinnest precipitation still scatters. */
    const val THIN_CLOUD = 0.4f
    /** Ramp position from which precipitation scatters all of it. */
    const val THICK_FROM = 0.7f
    const val RED = 0.9f
    const val GREEN = 0.94f
    const val BLUE = 1f

    /**
     * Radiance of the spark in the middle of a flash, where white is 1: like the bolt in the sky it
     * takes all the room there is. Only an HDR display shows more of it than white.
     */
    const val LEVEL = LightLevel.LIGHTNING
    /** Share of that gain that the brightest tone of the scattered light gets. */
    const val CLOUD = 0.75f

    /** Length of the spark's four rays at full light, as a share of the flash's radius: 5 to 9 dp. */
    const val SPARK = 0.3f
    /** Light below which there is no spark: it is gone between two strokes. */
    const val SPARK_FROM = 0.5f
    /** Precipitation that shows less than this of the light has no spark either. */
    const val SPARK_CLOUD = 0.15f

    /** Cells from the middle to the end of a ray, or less than 0 for no spark. */
    fun sparkArm(radius: Float, light: Float): Float =
        if (light < SPARK_FROM) -1f else max(radius * SPARK * (light - SPARK_FROM) / (1f - SPARK_FROM), 1f)

    /** Whether a cell [dx] and [dy] cells from the middle belongs to the spark: a star with four thin rays. */
    fun isSpark(dx: Int, dy: Int, arm: Float, shown: Float): Boolean =
        arm >= 0f && shown > SPARK_CLOUD && sqrt(dx.toFloat()) + sqrt(dy.toFloat()) <= sqrt(arm) + 0.001f

    /** Light at a distance from the middle, as its square over the square of the radius. */
    fun falloff(distanceSquared: Float): Float = max(1f - distanceSquared, 0f).let { it * it }

    /** Share of a flash's light that precipitation at ramp [position] scatters. */
    fun scatter(position: Float): Float {
        val t = (position / THICK_FROM).coerceIn(0f, 1f)
        return THIN_CLOUD + (1f - THIN_CLOUD) * t * t * (3f - 2f * t)
    }

    /**
     * The tone a cell gets, 0..[TONES]. [glow] is the light reaching it, [shown] how opaque the
     * precipitation is drawn there times its [scatter], and [order] the cell's place in the dither
     * pattern.
     */
    fun tone(glow: Float, shown: Float, order: Float): Int = min(floor(min(glow, 1f) * shown * TONES + order).toInt(), TONES)

    /** [argb] lit by [tone]. */
    fun lit(argb: Int, tone: Int): Int {
        val mix = tone * MIX / TONES
        fun channel(shift: Int, target: Float): Int {
            val c = (argb ushr shift and 0xFF) / 255f
            return ((c + (target - c) * mix) * 255f + 0.5f).toInt()
        }
        return (0xFF shl 24) or (channel(16, RED) shl 16) or (channel(8, GREEN) shl 8) or channel(0, BLUE)
    }

    /**
     * What the spark is multiplied by, as the shader's encoded colours take it. 1 without
     * headroom, so that in SDR a flash only ever reaches white. The light around it gets [CLOUD] of that.
     */
    fun peakGain(headroom: Float, intensity: Float = 1f): Float = LightLevel.shown(LEVEL, headroom, intensity).pow(1f / 2.4f)
}

/** What moves on the map besides the forecast. [WeatherMapShader] reads it for every frame it draws. */
class MapEffects {
    val snow = SnowClock()
    /** Four numbers a flash: x, y and radius in cells from the plate's corner, then its light, 0..1. */
    val flashes = FloatArray(MapFlash.MAX * 4)
    var flashCount = 0
    /** See [MapFlash.peakGain]. */
    var flashPeak = 1f
    /** See [MapSnow.peakGain]. */
    var snowPeak = 1f

    fun clearFlashes() {
        flashCount = 0
        flashes.fill(0f)
    }

    fun addFlash(x: Float, y: Float, radius: Float, light: Float) {
        if (flashCount >= MapFlash.MAX || light <= 0f) return
        val at = flashCount++ * 4
        flashes[at] = x
        flashes[at + 1] = y
        flashes[at + 2] = max(radius, 1f)
        flashes[at + 3] = light
    }
}
