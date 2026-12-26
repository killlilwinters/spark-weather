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
 *
 * That is the least there is. All of the sky changes with the finger between two cities, and at that pace it
 * does so in steps one can see, so a phone that can paint it more often without a late frame does, up to a
 * new sky in every frame. [SkyBudget] knows what fits.
 */
internal class SkyPace(private val budget: SkyBudget = SkyBudget()) {
    private var x = Float.NaN
    private var y = Float.NaN

    /** True for a picture on which the disc has moved on. */
    var isHurried = false
        private set

    /** True while the sky changes between two cities, and a moment longer, so that a slow finger is not lost. */
    var isTravelling = false
        private set
    private var lastMove = Float.NaN

    /**
     * Call on every tick with the sky it is going to show. [hasTravelled] if pages on the move have made it
     * another than on the last tick.
     */
    fun follow(crossesHorizon: Boolean, sky: SkyFrame, hasTravelled: Boolean = false, now: Float = 0f) {
        if (hasTravelled) lastMove = now
        isTravelling = hasTravelled || !lastMove.isNaN() && now - lastMove < TRAVEL_REST_S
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
    fun bands(isMoving: Boolean, refreshRate: Float): Int {
        usual = when {
            isHurried -> hurriedBands(refreshRate)
            isMoving -> SkyBands.countFor(refreshRate)
            else -> 1
        }
        isAhead = isMoving && isTravelling && budget.fits < SkyBands.countFor(refreshRate)
        return if (isAhead) minOf(usual, budget.fits) else usual
    }

    /** What [bands] would be without a budget. */
    var usual = 1
        private set

    /** True if the next picture may follow at once because the phone has the time for it. */
    private var isAhead = false

    /** How long to wait after a picture that took [spentMs]. */
    fun pauseMs(spentMs: Long): Long = if (isHurried || isAhead) 0L else (SKY_TICK_MS - spentMs).coerceAtLeast(0L)

    companion object {
        /**
         * Time for one picture while the disc moves: two bands at 60 Hz, where the usual pace has three.
         * Less makes the disc smoother and each frame dearer.
         */
        const val DISC_PICTURE_MS = 33L

        /** How far the disc has to go to count as moving, as a share of the window: about one virtual pixel. */
        const val DISC_STEP = 0.002f

        /** So long after its last change the sky is still taken to be changing. */
        const val TRAVEL_REST_S = 0.15f

        fun hurriedBands(refreshRate: Float): Int =
            ceil(DISC_PICTURE_MS * refreshRate / 1000f).toInt().coerceIn(1, SkyBands.countFor(refreshRate))
    }
}
