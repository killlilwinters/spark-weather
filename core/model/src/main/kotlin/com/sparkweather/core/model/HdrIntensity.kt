package com.sparkweather.core.model

import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * How far above white HDR light goes, as a multiple of what each light has by itself: 1 is the look
 * the lights were tuned to, 0 leaves everything at white. Stored in steps of a tenth, so the look
 * of 1 can be found again with a finger.
 */
object HdrIntensity {
    const val DEFAULT = 1f

    /** The end of the slider where the display does not tell its limit, and never beyond it: white text would look grey. */
    const val MOST = 3f
    private const val STEPS_PER_UNIT = 10

    /**
     * The end of the slider on a display that goes up to [highest] times white, null if it does not
     * tell: the first step at which even the light that asks for least, [faintest] times white by
     * itself, takes all of it. Beyond that no light gets a brighter peak. Never below [DEFAULT],
     * whose look has to stay within reach on every display.
     */
    fun end(highest: Float?, faintest: Float): Float {
        if (highest == null || !highest.isFinite() || highest <= 1f) return MOST
        // Less a hair, or a limit that is exactly a step would be rounded to the next one
        val steps = ceil((highest - 1f) / (faintest - 1f) * STEPS_PER_UNIT - 0.01f)
        return (steps / STEPS_PER_UNIT).coerceIn(DEFAULT, MOST)
    }

    /** Where [intensity] is on a slider from 0 to 1 that goes up to [end]. */
    fun position(intensity: Float, end: Float = MOST): Float = minOf(clean(intensity), end) / end

    /** The intensity to store for a [position] on that slider. */
    fun atPosition(position: Float, end: Float = MOST): Float = minOf(clean(position * end), end)

    fun clean(intensity: Float): Float =
        if (intensity.isFinite()) (intensity.coerceIn(0f, MOST) * STEPS_PER_UNIT).roundToInt() / STEPS_PER_UNIT.toFloat()
        else DEFAULT

    fun percent(intensity: Float): Int = (intensity * 100).roundToInt()
}
