package com.sparkweather.core.model

import kotlin.math.roundToInt

/**
 * How coarse the pixel art may get. A virtual pixel is a whole number of screen pixels, or the
 * dither pattern would come out uneven. [FINEST] is the look the app is designed at; there is
 * nothing below it, as the dithering would melt into a plain gradient.
 */
class PixelScale private constructor(private val boldest: Float) {
    /** Where [px] is on a slider from 0 to 1. */
    fun position(px: Float): Float = (px.coerceIn(FINEST, boldest) - FINEST) / (boldest - FINEST)

    /** The size to store for a [position] on the slider. */
    fun atPosition(position: Float): Float =
        (FINEST + position.coerceIn(0f, 1f) * (boldest - FINEST)).roundToInt().toFloat()

    companion object {
        const val FINEST = 2f

        /** More than any screen offers, for a stored value that makes no sense. */
        private const val LIMIT = 8f

        /**
         * In dp. Judged on a phone: at 1.8 the moon keeps its seas and glass its rim; from 2.2 on,
         * round things turn square and the rims of buttons and of the selector crumble.
         */
        private const val BOLDEST_DP = 1.8f

        /** The range for a screen with [density] pixels to the dp, so it goes as far on every phone. */
        fun forDensity(density: Float) = PixelScale((BOLDEST_DP * density).roundToInt().toFloat().coerceIn(3f, LIMIT))

        fun clean(px: Float): Float = px.coerceIn(FINEST, LIMIT).roundToInt().toFloat()

        /** "1x" at the finest, "2.5x" at two and a half times that. */
        fun label(px: Float): String {
            val times = px / FINEST
            return if (times % 1f == 0f) "${times.toInt()}x" else "${times}x"
        }
    }
}
