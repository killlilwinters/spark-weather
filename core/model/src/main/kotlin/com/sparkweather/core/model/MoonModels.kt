package com.sparkweather.core.model

/** The dial and every sampled day use one tick per two hours, like the iPhone's Moon dial. */
const val MOON_TICKS_PER_DAY = 12

enum class MoonPhaseKind(val label: String, val labelUntilNext: String) {
    NEW("New Moon", "Waxing Crescent"),
    FIRST_QUARTER("First Quarter", "Waxing Gibbous"),
    FULL("Full Moon", "Waning Gibbous"),
    LAST_QUARTER("Last Quarter", "Waning Crescent")
}

data class MoonPhaseEvent(val kind: MoonPhaseKind, val epochSec: Long)

/**
 * How the Moon faces an observer on Earth, with lunar north up.
 *
 * The light vector points from the Moon to the Sun in the observer's frame: +X right, +Y up,
 * +Z towards the observer. Libration is the selenographic longitude and latitude (radians) of the
 * point facing Earth, positive towards Mare Crisium and lunar north. [axisAngleRad] is how far
 * lunar north leans counter-clockwise from celestial north.
 */
data class MoonGeometry(
    val lightX: Float,
    val lightY: Float,
    val lightZ: Float,
    val librationLon: Float,
    val librationLat: Float,
    val axisAngleRad: Float
)

/**
 * One local calendar day, sampled on every dial tick. Arrays hold [MOON_TICKS_PER_DAY] + 1 entries;
 * the last one is the first tick of the next day, so neighbouring days join without a step.
 * Ticks sit on local wall-clock hours, so they are unevenly spaced on daylight-saving days.
 */
class MoonDay(
    val epochDay: Long,
    val tickEpochSec: LongArray,
    val illumination: FloatArray,
    val distanceKm: FloatArray,
    val geometry: Array<MoonGeometry>,
    /** Null when the Moon does not rise on this day. */
    val riseEpochSec: Long?,
    /** Null when the Moon does not set on this day. */
    val setEpochSec: Long?,
    val isUpAllDay: Boolean,
    val isDownAllDay: Boolean
) {
    fun epochSecAt(tick: Float): Long {
        val i = tick.toInt().coerceIn(0, MOON_TICKS_PER_DAY - 1)
        return tickEpochSec[i] + ((tick - i) * (tickEpochSec[i + 1] - tickEpochSec[i])).toLong()
    }

    fun illuminationAt(tick: Float): Float = illumination.sample(tick)

    fun distanceKmAt(tick: Float): Float = distanceKm.sample(tick)

    private fun FloatArray.sample(tick: Float): Float {
        val i = tick.toInt().coerceIn(0, MOON_TICKS_PER_DAY - 1)
        return this[i] + (tick - i) * (this[i + 1] - this[i])
    }
}
