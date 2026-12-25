package com.sparkweather.core.shaders

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Which way rain and snow fall on the screen: down the picture, and to the side that the phone is
 * tilted to. Both depths of the weather read it, the sky and [PixelPrecipitationOverlay].
 *
 * What [ScreenGravity] says is already smooth. The angle passes through one more low-pass, which
 * cannot overshoot either; that of snow is slower, because it weighs less.
 */
internal class FallLean {
    /** Direction in which rain falls, x to the right and y down, one long. y is at least 0.5. */
    var rainX = 0f
        private set
    var rainY = 1f
        private set

    /** The same for snow. */
    var snowX = 0f
        private set
    var snowY = 1f
        private set

    private var rain = 0f
    private var snow = 0f
    private var isKnown = false
    private var unknownFor = 0f
    private var at = 0L

    /**
     * The direction at [frameNanos], for gravity pulling [down] or an unknown way. May be asked for
     * several times in a frame.
     */
    fun advance(frameNanos: Long, down: ScreenGravity.Down?) {
        if (frameNanos <= at) return
        val dt = if (at == 0L) 0f else min((frameNanos - at) / 1_000_000_000f, LONGEST_STEP_S)
        at = frameNanos
        if (down == null) {
            isKnown = false
            // A sensor takes a moment to speak after a pause. If it does not, as gently as any turn
            unknownFor += dt
            if (unknownFor < WAIT_S) return
        } else {
            unknownFor = 0f
        }
        // Only the sideways tilt. What falls towards the viewer once the screen faces the ground,
        // down.z above 0, would take over from here
        val target = if (down == null) 0f else leanFor(down.x, down.y, down.z)
        if (down != null && !isKnown) {
            // The first word after silence: there is nothing to turn from
            isKnown = true
            rain = target
            snow = target
        } else {
            rain = approach(rain, target, dt / RAIN_S)
            snow = approach(snow, target, dt / SNOW_S)
        }
        setDirections()
    }

    private fun setDirections() {
        rainX = sin(rain)
        rainY = cos(rain)
        snowX = sin(snow)
        snowY = cos(snow)
    }

    private fun approach(from: Float, to: Float, steps: Float): Float {
        // Exactly upright in the end, where the sky has less to compute
        if (abs(to - from) < ARRIVED) return to
        return from + (to - from) * (1f - exp(-steps))
    }

    companion object {
        /** The furthest that anything leans, in degrees. */
        const val MOST = 60f

        /** Up to here it leans exactly as far as the phone; beyond, it nears [MOST] ever more slowly. */
        private const val TRUE_UP_TO = 45f

        /** A phone held level is never quite level. Below the first angle it counts as such. */
        private const val UPRIGHT_BELOW = 2f
        private const val TRUE_FROM = 10f

        private const val RAIN_S = 0.12f
        private const val SNOW_S = 0.55f
        private const val WAIT_S = 0.5f
        private const val LONGEST_STEP_S = 0.1f
        private const val ARRIVED = 0.0005f
        private const val NO_GRAVITY = 0.2f
        private const val DEGREES = (180.0 / PI).toFloat()

        /**
         * The angle in radians, to the right, for gravity pulling along ([x], [y], [z]).
         *
         * Only how far one side of the phone is below the other counts. Tipped back, up to lying on a
         * table, a phone leans as much as upright: the picture still has its own down. An angle within
         * the screen would mean less and less there, and turn wildly in the end. On its head a phone
         * leans less again and nothing falls upwards.
         */
        fun leanFor(x: Float, y: Float, z: Float): Float {
            val all = sqrt(x * x + y * y + z * z)
            if (all < NO_GRAVITY) return 0f
            val angle = asin((x / all).coerceIn(-1f, 1f)) * DEGREES
            val size = abs(angle)
            val lean = when {
                size <= UPRIGHT_BELOW -> 0f
                size < TRUE_FROM -> (size - UPRIGHT_BELOW) * TRUE_FROM / (TRUE_FROM - UPRIGHT_BELOW)
                size <= TRUE_UP_TO -> size
                else -> {
                    val room = MOST - TRUE_UP_TO
                    TRUE_UP_TO + room * (1f - exp(-(size - TRUE_UP_TO) / room))
                }
            }
            return sign(angle) * lean / DEGREES
        }
    }
}
