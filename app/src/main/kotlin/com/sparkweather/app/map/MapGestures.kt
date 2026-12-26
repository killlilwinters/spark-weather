package com.sparkweather.app.map

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WebMercator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log2

/** Runs one camera movement at a time; touching the map stops whatever is under way. */
internal class MapMotion(private val state: WeatherMapState, private val scope: CoroutineScope) {
    private var job: Job? = null

    /** Reduce Motion: going to another city jumps there. */
    var reduceMotion = false

    fun stop() {
        job?.cancel()
        job = null
    }

    private fun run(block: suspend () -> Unit) {
        stop()
        state.isMoving = true
        job = scope.launch {
            try {
                block()
                state.isMoving = false
            } catch (e: CancellationException) {
                throw e
            }
        }
    }

    fun fling(velocity: Offset, density: Float) = run {
        var v = velocity
        var last = withFrameNanos { it }
        while (v.getDistance() > 10f * density) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            // Exact integral of the decaying speed, so the distance does not depend on frame rate
            val decay = exp(-FRICTION * dt)
            state.panBy(v * ((1f - decay) / FRICTION))
            v *= decay
        }
    }

    fun zoomTo(levels: Double, focus: Offset) = run {
        var done = 0f
        animate(0f, 1f, animationSpec = tween(260, easing = FastOutSlowInEasing)) { value, _ ->
            state.zoomBy(levels * (value - done), focus)
            done = value
        }
    }

    fun flyTo(place: SavedLocation) {
        val x = WebMercator.nearestCopy(WebMercator.x(place.longitude), state.centerX)
        val y = WebMercator.y(place.latitude)
        val fromX = state.centerX
        val fromY = state.centerY
        val fromZoom = state.zoom
        val toZoom = if (fromZoom < 4.2) REGIONAL_MAP_ZOOM else fromZoom
        val screens = maxOf(abs(x - fromX), abs(y - fromY)) * state.pixelsPerWorld / state.viewport.height.coerceAtLeast(1f)
        if (screens > 3 || reduceMotion) {
            // Another part of the world: flying there would load a trail of tiles nobody looks at
            stop()
            state.isMoving = false
            state.moveTo(x, y, toZoom)
            return
        }
        run {
            animate(0f, 1f, animationSpec = tween(520, easing = FastOutSlowInEasing)) { t, _ ->
                state.moveTo(fromX + (x - fromX) * t, fromY + (y - fromY) * t, fromZoom + (toZoom - fromZoom) * t)
            }
        }
    }

    private companion object {
        /** Per second; a little firmer than iOS, whose maps coast for a very long time. */
        const val FRICTION = 3.2f
    }
}

internal suspend fun PointerInputScope.mapGestures(state: WeatherMapState, motion: MapMotion) {
    var lastTapTime = 0L
    var lastTapPosition = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        state.isTouched = true
        try {
            motion.stop()
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var travelled = Offset.Zero
            var isDragging = false
            var released = down.uptimeMillis
            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                event.changes.firstOrNull()?.let { released = it.uptimeMillis }
                if (pressed.isEmpty()) break
                val pan = event.calculatePan()
                travelled += pan
                if (pressed.size > 1 || travelled.getDistance() > viewConfiguration.touchSlop) isDragging = true
                if (isDragging) {
                    state.panBy(pan)
                    event.changes.forEach { it.consume() }
                }
                if (pressed.size > 1) {
                    // After the pan, so the ground between the fingers stays between them
                    val factor = event.calculateZoom()
                    val focus = event.calculateCentroid(useCurrent = true)
                    if (factor > 0f && factor != 1f && focus != Offset.Unspecified) {
                        state.isMoving = true
                        state.zoomBy(log2(factor.toDouble()), focus)
                    }
                    tracker.resetTracking()
                } else {
                    tracker.addPosition(pressed[0].uptimeMillis, pressed[0].position)
                }
            }
            if (isDragging) {
                state.isMoving = false
                val velocity = tracker.calculateVelocity()
                val speed = Offset(velocity.x, velocity.y)
                if (speed.getDistance() > 60 * density) motion.fling(speed, density)
                lastTapTime = 0L
            } else {
                state.isMoving = false
                val isDouble = released - lastTapTime < viewConfiguration.doubleTapTimeoutMillis &&
                    (down.position - lastTapPosition).getDistance() < 48 * density
                if (isDouble) motion.zoomTo(1.0, down.position)
                lastTapTime = if (isDouble) 0L else released
                lastTapPosition = down.position
            }
        } finally {
            // Only now: a fling has begun, so there is no moment of rest in between
            state.isTouched = false
        }
    }
}
