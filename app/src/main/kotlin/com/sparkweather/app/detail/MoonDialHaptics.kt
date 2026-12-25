package com.sparkweather.app.detail

import android.content.Context
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.sparkweather.core.model.MOON_TICKS_PER_DAY
import kotlin.math.abs

internal enum class DialPulse { NONE, TICK, DAY }

/**
 * Decides which dial steps the motor can still render as separate clicks. Slow dragging clicks on
 * every tick. Once ticks pass faster than [minGapMs] the dial turns into a coarser ratchet: it
 * clicks on every 2nd, 3rd, 6th or 12th tick, all of which meet at midnight, with wider gaps
 * than a slow drag so that a fling rattles down instead of buzzing.
 */
internal class DialPulseGate(private val minGapMs: Long) {
    private var lastStepMs = Long.MIN_VALUE / 2
    private var lastPulseMs = Long.MIN_VALUE / 2
    private var msPerTick = minGapMs * 2f

    fun step(from: Int, to: Int, nowMs: Long): DialPulse {
        if (from == to) return DialPulse.NONE
        val sinceLastStep = nowMs - lastStepMs
        // Steps land on display frames, so single intervals jump between multiples of 16 ms. The cap
        // lets the average drop quickly when a fling follows a pause.
        val measured = (sinceLastStep.toFloat() / abs(to - from)).coerceAtMost(minGapMs * 2f)
        msPerTick += 0.5f * (measured - msPerTick)
        lastStepMs = nowMs

        if (nowMs - lastPulseMs < minGapMs || !passesMultipleOf(stride(), from, to)) return DialPulse.NONE
        lastPulseMs = nowMs
        return if (passesMultipleOf(MOON_TICKS_PER_DAY, from, to)) DialPulse.DAY else DialPulse.TICK
    }

    private fun stride(): Int = when {
        msPerTick >= minGapMs -> 1
        msPerTick * 2 >= minGapMs * FAST_GAP -> 2
        msPerTick * 3 >= minGapMs * FAST_GAP -> 3
        msPerTick * 6 >= minGapMs * FAST_GAP -> 6
        else -> MOON_TICKS_PER_DAY
    }

    /** True when a multiple of [stride] is among the ticks passed, counting [to] but not [from]. */
    private fun passesMultipleOf(stride: Int, from: Int, to: Int): Boolean {
        val low = if (to > from) from + 1 else to
        val high = if (to > from) to else from - 1
        return Math.floorDiv(high, stride) * stride >= low
    }

    private companion object {
        const val FAST_GAP = 1.7f
    }
}

/**
 * Watch-crown clicks for the Moon dial. Uses the sharpest effect the motor offers: scaled
 * composition primitives, then the vendor's predefined effects, then the view's own feedback.
 *
 * All of them are sent as touch feedback, which the system drops when the user has turned touch
 * vibration off.
 */
internal class MoonDialHaptics(context: Context, private val view: View) {
    private val vibrator: Vibrator? =
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }
    private val attributes = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)

    private val hasPrimitives =
        vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK) == true
    private val hasPredefined = vibrator != null && !hasPrimitives &&
        vibrator.areAllEffectsSupported(VibrationEffect.EFFECT_TICK, VibrationEffect.EFFECT_CLICK) !=
        Vibrator.VIBRATION_EFFECT_SUPPORT_NO

    private val tick = when {
        hasPrimitives -> primitive(0.45f)
        hasPredefined -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
        else -> null
    }
    private val day = when {
        hasPrimitives -> primitive(0.85f)
        hasPredefined -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        else -> null
    }

    /** Predefined effects ring longer than a primitive tick, so they need more room between them. */
    private val gate = DialPulseGate(minGapMs = if (hasPrimitives) 40L else 55L)

    fun step(from: Int, to: Int, nowMs: Long) = play(gate.step(from, to, nowMs))

    /** Confirms a tap on a calendar day or on the return button. */
    fun confirm() = play(DialPulse.DAY)

    private fun play(pulse: DialPulse) {
        if (pulse == DialPulse.NONE || !view.isHapticFeedbackEnabled) return
        val effect = if (pulse == DialPulse.DAY) day else tick
        if (vibrator != null && effect != null) {
            vibrator.vibrate(effect, attributes)
        } else {
            view.performHapticFeedback(
                if (pulse == DialPulse.DAY) HapticFeedbackConstants.KEYBOARD_TAP
                else HapticFeedbackConstants.CLOCK_TICK
            )
        }
    }

    private fun primitive(scale: Float): VibrationEffect = VibrationEffect.startComposition()
        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale)
        .compose()
}

@Composable
internal fun rememberMoonDialHaptics(): MoonDialHaptics {
    val view = LocalView.current
    return remember(view) { MoonDialHaptics(view.context, view) }
}
