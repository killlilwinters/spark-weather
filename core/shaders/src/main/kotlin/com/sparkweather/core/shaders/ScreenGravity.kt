package com.sparkweather.core.shaders

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Where down is, as seen by whoever looks at the screen: the one place that asks the motion sensor.
 *
 * Whoever needs it calls [listen] with itself, and again with false as soon as it does not: the
 * sensor runs only while somebody listens and the app is in front. Then, once a frame, [read] gives
 * the smoothed direction. There is no snapshot state, so a sensor event composes and draws nothing.
 *
 * Main thread only. Made by [rememberScreenGravity].
 */
class ScreenGravity internal constructor(private val sensor: Source?) {
    /** What speaks to [hear] while it is on. */
    internal interface Source {
        fun turn(on: Boolean, to: ScreenGravity)
    }

    /** The pull of gravity along the axes of the screen, about 1 long. Filled anew by every [read]. */
    class Down internal constructor() {
        /** To the right edge of the picture, however it is turned on the phone. */
        var x = 0f
            internal set

        /** To its lower edge: 1 for a phone held upright. */
        var y = 1f
            internal set

        /** Out of the glass towards the viewer: -1 lying on its back, 1 with the screen facing the ground. */
        var z = 0f
            internal set
    }

    /**
     * How the phone is held, in place of the sensor, for the Display Lab. In degrees: [lean] is how
     * far it is tilted sideways, the right edge down, whatever the [pitch]; that tips it from upright,
     * 0, until the screen faces the ground, 90, or the ceiling, -90.
     */
    data class Pose(val lean: Float, val pitch: Float)

    var override: Pose? = null
        set(value) {
            field = value
            update()
        }

    /** False while the user wants none of it: the sensor stays off, a [Pose] counts for nothing and [read] knows nothing. */
    var isEnabled = true
        set(value) {
            if (field == value) return
            field = value
            update()
        }

    internal var isInFront = false
        set(value) {
            field = value
            update()
        }

    private val listeners = ArrayList<Any>(2)
    private var isOn = false

    private val down = Down()
    private var heardX = 0f
    private var heardY = 1f
    private var heardZ = 0f
    private var hasHeard = false
    private var silence = 0f
    private var at = 0L

    /** Says whether [who] needs [read] to work. May be repeated on every frame. */
    fun listen(who: Any, on: Boolean) {
        if (on == who in listeners) return
        if (on) listeners += who else listeners -= who
        update()
    }

    private fun update() {
        val on = isEnabled && listeners.isNotEmpty() && isInFront && override == null
        if (on == isOn) return
        isOn = on
        // Whatever was heard before may no longer be so
        hasHeard = false
        silence = 0f
        sensor?.turn(on, this)
    }

    /**
     * The direction at [frameNanos], the time of a frame; the same object every time. Null if nobody
     * knows: there is no sensor, it has not spoken yet or no more, or nobody listens.
     */
    fun read(frameNanos: Long): Down? {
        val dt = if (at == 0L) 0f else ((frameNanos - at) / 1_000_000_000f).coerceAtLeast(0f)
        at = maxOf(at, frameNanos)
        if (!isEnabled) {
            hasHeard = false
            return null
        }
        val pose = override
        if (pose != null) {
            val lean = pose.lean / DEGREES
            val pitch = pose.pitch / DEGREES
            hear(sin(lean), cos(lean) * cos(pitch), cos(lean) * sin(pitch))
        }
        silence += dt
        if (silence > LOST_AFTER_S) hasHeard = false
        if (!hasHeard) return null
        // Cannot overshoot. A trembling hand is gone after it, a turn of the phone is not held up
        val near = 1f - exp(-min(dt, LONGEST_STEP_S) / HAND_S)
        down.x += (heardX - down.x) * near
        down.y += (heardY - down.y) * near
        down.z += (heardZ - down.z) * near
        return down
    }

    /** One word of the sensor, in the axes of [Down]. The first counts at once, with nothing to turn from. */
    internal fun hear(x: Float, y: Float, z: Float) {
        heardX = x
        heardY = y
        heardZ = z
        silence = 0f
        if (hasHeard) return
        hasHeard = true
        down.x = x
        down.y = y
        down.z = z
    }

    /**
     * The same from a motion sensor, in m/s²: the push against gravity along the phone's own axes, x
     * to the right, y up and z out of the glass. [quarterTurns] is how the picture is turned on the
     * phone, as in [android.view.Display.getRotation].
     */
    internal fun hearSensor(x: Float, y: Float, z: Float, quarterTurns: Int) {
        val right = when (quarterTurns) { 1 -> -y; 2 -> -x; 3 -> y; else -> x }
        val up = when (quarterTurns) { 1 -> x; 2 -> -y; 3 -> -x; else -> y }
        hear(-right / G, up / G, -z / G)
    }

    internal companion object {
        const val G = SensorManager.STANDARD_GRAVITY
        private const val HAND_S = 0.14f
        private const val LOST_AFTER_S = 1f
        private const val LONGEST_STEP_S = 0.1f
        private const val DEGREES = (180.0 / PI).toFloat()
    }
}

/** The phone's gravity sensor, or else its accelerometer with the shaking taken out. */
private class PhoneSensor(
    private val manager: SensorManager,
    private val sensor: Sensor,
    private val quarterTurns: () -> Int
) : ScreenGravity.Source, SensorEventListener {
    private var to: ScreenGravity? = null
    private var x = 0f
    private var y = 0f
    private var z = 0f
    private var at = 0L

    override fun turn(on: Boolean, to: ScreenGravity) {
        this.to = to.takeIf { on }
        at = 0L
        if (on) manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME) else manager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val to = to ?: return
        val isPure = sensor.type == Sensor.TYPE_GRAVITY
        val part = if (isPure || at == 0L) 1f else 1f - exp(-(event.timestamp - at) / 1e9f / SHAKING_S)
        at = event.timestamp
        x += (event.values[0] - x) * part
        y += (event.values[1] - y) * part
        z += (event.values[2] - z) * part
        to.hearSensor(x, y, z, quarterTurns())
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        /** Steps and taps are shorter than this, turning a phone takes longer. */
        const val SHAKING_S = 0.35f
    }
}

/** One for a whole screen, to be shared by all that falls or runs on it. */
@Composable
fun rememberScreenGravity(): ScreenGravity {
    val context = LocalContext.current
    val view = LocalView.current
    val gravity = remember(context, view) {
        val manager = context.getSystemService(SensorManager::class.java)
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        ScreenGravity(sensor?.let { PhoneSensor(manager, it, quarterTurns = { view.display?.rotation ?: 0 }) })
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, gravity) {
        // Added to a resumed app, it is told of ON_RESUME at once
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) gravity.isInFront = true
            if (event == Lifecycle.Event.ON_PAUSE) gravity.isInFront = false
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            gravity.isInFront = false
        }
    }
    return gravity
}
