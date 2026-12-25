package com.sparkweather.core.model

import kotlin.math.roundToInt

/**
 * How far above white HDR light goes, as a multiple of what each light has by itself: 1 is the look
 * the lights were tuned to, 0 leaves everything at white. Stored in steps of a tenth, so the look
 * of 1 can be found again with a finger.
 */
object HdrIntensity {
    const val DEFAULT = 1f

    /** A storm then asks for ten times white, more than phones give; the display limits it. */
    const val MOST = 3f
    private const val STEPS_PER_UNIT = 10

    /** Where [intensity] is on a slider from 0 to 1. */
    fun position(intensity: Float): Float = clean(intensity) / MOST

    /** The intensity to store for a [position] on the slider. */
    fun atPosition(position: Float): Float = clean(position * MOST)

    fun clean(intensity: Float): Float =
        if (intensity.isFinite()) (intensity.coerceIn(0f, MOST) * STEPS_PER_UNIT).roundToInt() / STEPS_PER_UNIT.toFloat()
        else DEFAULT

    fun percent(intensity: Float): Int = (intensity * 100).roundToInt()
}
