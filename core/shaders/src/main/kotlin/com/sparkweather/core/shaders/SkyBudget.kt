package com.sparkweather.core.shaders

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import kotlin.math.abs
import kotlin.math.ceil

/**
 * In how few bands this phone can paint a picture of the sky without a frame being late.
 *
 * Learned from the time the GPU really takes, as Android reports it: a fast phone paints the whole sky
 * in every frame, a slow one keeps to the usual bands. Where Android does not tell, nothing is learned.
 */
internal class SkyBudget {
    /** What is known of one refresh rate. Many displays change theirs with every touch, and then back. */
    private class Learned(val periodMs: Float) {
        var fits = SkyBands.MAX_BANDS

        // What was too much lately, so that it does not go back and forth between two paces
        var tooFew = 0
        var tooFewUntil = 0L
        var tooFewFor = FIRST_PENALTY_NS
    }

    private val rates = ArrayList<Learned>(MOST_RATES)
    private var known = Learned(0f)

    /** The fewest bands known to fit. As many as there can be until something has been learned. */
    val fits: Int get() = known.fits

    /** The bands of the pictures that are measured, and those they would have without a budget. */
    private var painted = 0
    private var usual = 0
    private var isMeasuring = false
    private var since = 0L
    private var cells = 0

    // The frames of this pace since it was last judged, and all of them
    private var measured = 0
    private var worst = 0f
    private var frames = 0
    private var lastLate = NEVER

    /**
     * Call before asking what [fits]: a sky of [cells] pixels on a display with [periodMs] for each frame.
     * Another size of the pixels is another task, of which nothing is known.
     */
    fun prepare(cells: Int, periodMs: Float) {
        if (cells == this.cells && isSame(known.periodMs, periodMs)) return
        if (cells != this.cells || rates.size >= MOST_RATES) rates.clear()
        this.cells = cells
        var rate: Learned? = null
        for (i in rates.indices) if (isSame(rates[i].periodMs, periodMs)) rate = rates[i]
        known = rate ?: Learned(periodMs).also { rates += it }
        painted = 0
        isMeasuring = false
    }

    private fun isSame(a: Float, b: Float) = abs(a - b) <= SAME_PERIOD_MS

    /** A picture in [bands] bands begins with the frame of [frameNanos], where [usual] would do without a budget. */
    fun begin(bands: Int, usual: Int, frameNanos: Long) {
        this.usual = usual
        if (isMeasuring && bands == painted) return
        since = frameNanos
        isMeasuring = true
        // After a short rest at the same pace, what was late before it still counts: a swipe can be over
        // before two of its frames are reported
        if (bands == painted) return
        painted = bands
        frames = 0
        lastLate = NEVER
        startOver()
    }

    /** The frames from now on have no such picture. */
    fun rest() {
        isMeasuring = false
    }

    /** What the frame of [vsyncNanos] cost the GPU. */
    fun note(vsyncNanos: Long, gpuMs: Float) {
        // The first frame of a pace can have the time of the one before it, when the renderer catches up
        if (!isMeasuring || vsyncNanos <= since || gpuMs <= 0f) return
        frames++
        measured++
        worst = maxOf(worst, gpuMs)
        val periodMs = known.periodMs
        val sinceLate = frames - lastLate
        // One late frame can have any reason, two of them close to each other have the same one
        val isClose = sinceLate <= maxOf(2 * painted, CLOSE_FRAMES)
        if (gpuMs > periodMs) {
            lastLate = frames
            if (isClose && painted < usual) giveWay(vsyncNanos)
            return
        }
        val isWarned = vsyncNanos < known.tooFewUntil
        if (measured < maxOf(painted, FRAMES_TO_JUDGE)) return
        // As if the sky were all there is in a frame, so it never promises too much
        val sure = ceil(worst * painted / (periodMs * SHARE)).toInt()
        // Much of a frame is not the sky, though. With time to spare one band less is worth a try, but
        // not soon after a try has failed
        val tried = if (!isWarned && worst <= periodMs * SPARE_SHARE) painted - 1 else painted
        val next = minOf(sure, tried).coerceAtLeast(if (isWarned) known.tooFew + 1 else 1)
        if (next < painted && !isClose) settleOn(next) else startOver()
    }

    /** Straight back to the usual pace: on the way there every step would cost late frames of its own. */
    private fun giveWay(now: Long) {
        known.tooFew = painted
        known.tooFewUntil = now + known.tooFewFor
        known.tooFewFor = (known.tooFewFor * 2).coerceAtMost(LONGEST_PENALTY_NS)
        settleOn(SkyBands.MAX_BANDS)
    }

    private fun settleOn(bands: Int) {
        known.fits = bands.coerceIn(1, SkyBands.MAX_BANDS)
        // Frames on their way still have the old bands: the next picture begins anew
        painted = 0
        isMeasuring = false
    }

    private fun startOver() {
        measured = 0
        worst = 0f
    }

    private companion object {
        /** How much of a frame the GPU may take. The rest is for what one swipe has and another has not. */
        const val SHARE = 0.9f

        /** Up to this it has so much time left that it may try for more. */
        const val SPARE_SHARE = 0.8f
        const val FRAMES_TO_JUDGE = 3
        const val CLOSE_FRAMES = 8
        const val NEVER = -1000

        /** A phone that was only busy, or just waking up, gets another chance after this, and later each time. */
        const val FIRST_PENALTY_NS = 20_000_000_000L
        const val LONGEST_PENALTY_NS = 320_000_000_000L
        const val SAME_PERIOD_MS = 0.5f
        const val MOST_RATES = 6
    }
}

/** Tells [budget] the GPU's time for each frame of [window], on the main thread, while it is asked to. */
internal class GpuTimes(private val window: Window?, private val budget: SkyBudget) {
    private val handler = Handler(Looper.getMainLooper())
    private var isListening = false
    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        budget.note(metrics.getMetric(FrameMetrics.VSYNC_TIMESTAMP), metrics.getMetric(FrameMetrics.GPU_DURATION) / 1e6f)
    }

    fun listen(on: Boolean) {
        if (on == isListening || window == null) return
        isListening = on
        if (on) window.addOnFrameMetricsAvailableListener(listener, handler)
        else window.removeOnFrameMetricsAvailableListener(listener)
    }
}

internal tailrec fun Context.window(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.window()
    else -> null
}
