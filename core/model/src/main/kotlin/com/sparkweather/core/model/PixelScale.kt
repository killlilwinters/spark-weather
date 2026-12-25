package com.sparkweather.core.model

import kotlin.math.roundToInt

/**
 * How coarse the pixel art may get. A virtual pixel is a whole number of screen pixels, or the
 * dither pattern would come out uneven.
 */
object PixelScale {
    /**
     * The look the app is designed at. There is nothing below it, as the dithering would melt into
     * a plain gradient.
     */
    const val FINEST = 2f

    /** Four times the designed look, the maintainer's choice. Round things turn visibly square here. */
    const val BOLDEST = 8f

    /** Where [px] is on a slider from 0 to 1. */
    fun position(px: Float): Float = (px.coerceIn(FINEST, BOLDEST) - FINEST) / (BOLDEST - FINEST)

    /** The size to store for a [position] on the slider. */
    fun atPosition(position: Float): Float = clean(FINEST + position * (BOLDEST - FINEST))

    fun clean(px: Float): Float = px.coerceIn(FINEST, BOLDEST).roundToInt().toFloat()

    /** "1x" at the finest, "2.5x" at two and a half times that. */
    fun label(px: Float): String {
        val times = px / FINEST
        return if (times % 1f == 0f) "${times.toInt()}x" else "${times}x"
    }
}
