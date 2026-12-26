package com.sparkweather.core.shaders

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import kotlin.math.ceil

/**
 * In how few bands this phone can paint a picture of the sky without a frame being late.
 *
 * Learned from the time the GPU really takes, as Android reports it: a fast phone paints the whole sky
 * in every frame, a slow one keeps to the usual bands. Where Android does not tell, nothing is learned.
 */
internal class SkyBudget {
    /** The fewest bands known to fit. As many as there can be until something has been learned. */
    var fits = SkyBands.MAX_BANDS
        private set

    /** The bands of the pictures that are measured now, 0 while none are. */
    private var painted = 0
    private var since = 0L
    private var measured = 0
    private var worst = 0f
    private var late = 0

    // What was too much lately, so that it does not go back and forth between two paces
    private var tooFew = 0
    private var tooFewUntil = 0L

    /** A picture in [bands] bands begins with the frame of [frameNanos]. Frames before it say nothing about it. */
    fun begin(bands: Int, frameNanos: Long) {
        if (bands == painted) return
        painted = bands
        since = frameNanos
        startOver()
    }

    /** The frames from now on have no such picture. */
    fun rest() {
        painted = 0
    }

    /** What the frame of [vsyncNanos] cost the GPU, on a display with [periodMs] for each. */
    fun note(vsyncNanos: Long, gpuMs: Float, periodMs: Float) {
        if (painted == 0 || vsyncNanos < since || gpuMs <= 0f) return
        measured++
        worst = maxOf(worst, gpuMs)
        if (gpuMs > periodMs) late++
        if (late >= LATE_FRAMES) {
            tooFew = painted
            tooFewUntil = vsyncNanos + REMEMBERED_NS
            return settleOn(painted + 1)
        }
        if (vsyncNanos >= tooFewUntil) tooFew = 0
        if (measured < maxOf(painted, FRAMES_TO_JUDGE)) return
        // As if the sky were all there is in a frame, so it never promises too much
        val enough = ceil(worst * painted / (periodMs * SHARE)).toInt().coerceAtLeast(tooFew + 1)
        if (enough < painted) settleOn(enough) else startOver()
    }

    private fun settleOn(bands: Int) {
        fits = bands.coerceIn(1, SkyBands.MAX_BANDS)
        // Frames on their way still have the old bands: the next picture begins anew
        painted = 0
    }

    private fun startOver() {
        measured = 0
        worst = 0f
        late = 0
    }

    private companion object {
        /** How much of a frame the GPU may take. The rest is for what one swipe has and another has not. */
        const val SHARE = 0.9f
        const val FRAMES_TO_JUDGE = 3

        /** One late frame can have any reason. */
        const val LATE_FRAMES = 2

        /** A phone that was only busy, or just waking up, gets another chance after this. */
        const val REMEMBERED_NS = 20_000_000_000L
    }
}

/** Hands the GPU's time for each frame of [window] to [onFrame], on the main thread, while it is asked to. */
internal class GpuTimes(
    private val window: Window?,
    private val onFrame: (vsyncNanos: Long, gpuMs: Float) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private var isListening = false
    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        onFrame(metrics.getMetric(FrameMetrics.VSYNC_TIMESTAMP), metrics.getMetric(FrameMetrics.GPU_DURATION) / 1e6f)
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
