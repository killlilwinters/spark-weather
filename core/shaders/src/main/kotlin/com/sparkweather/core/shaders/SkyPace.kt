package com.sparkweather.core.shaders

import kotlin.math.abs
import kotlin.math.ceil

/**
 * How soon the next picture of the sky follows, and in how many bands it is painted.
 *
 * While the sun gives way to the moon, or the moon to the sun, the disc crosses a good part of the sky
 * within one swipe. At the usual pace of the clouds it would skip up the sky, so as long as it really
 * moves the pictures follow each other without a pause, in fewer bands. A page that is only held, a disc
 * behind clouds and every other change keep the usual pace: more pictures cost the GPU more in every
 * frame and would show nothing new.
 */
internal class SkyPace {
    private var x = Float.NaN
    private var y = Float.NaN

    /** True for a picture on which the disc has moved on. */
    var isHurried = false
        private set

    /** Call on every tick with the sky it is going to show. */
    fun follow(crossesHorizon: Boolean, sky: SkyFrame) {
        val isSeen = sky.discShown > 0f && sky.discLight > 0f
        if (!crossesHorizon || !isSeen) {
            isHurried = false
            x = Float.NaN
            return
        }
        // From where it was last seen to move, so that a slow finger adds up
        val hasMoved = !x.isNaN() && (abs(sky.discX - x) > DISC_STEP || abs(sky.discY - y) > DISC_STEP)
        if (hasMoved || x.isNaN()) {
            x = sky.discX
            y = sky.discY
        }
        isHurried = hasMoved
    }

    /** The bands of this picture, one for each frame. One while nothing moves over the sky. */
    fun bands(isMoving: Boolean, refreshRate: Float): Int = when {
        isHurried -> hurriedBands(refreshRate)
        isMoving -> SkyBands.countFor(refreshRate)
        else -> 1
    }

    /** How long to wait after a picture that took [spentMs]. */
    fun pauseMs(spentMs: Long): Long = if (isHurried) 0L else (SKY_TICK_MS - spentMs).coerceAtLeast(0L)

    companion object {
        /**
         * Time for one picture while the disc moves: two bands at 60 Hz, where the usual pace has three.
         * Less makes the disc smoother and each frame dearer.
         */
        const val DISC_PICTURE_MS = 33L

        /** How far the disc has to go to count as moving, as a share of the window: about one virtual pixel. */
        const val DISC_STEP = 0.002f

        fun hurriedBands(refreshRate: Float): Int =
            ceil(DISC_PICTURE_MS * refreshRate / 1000f).toInt().coerceIn(1, SkyBands.countFor(refreshRate))
    }
}
