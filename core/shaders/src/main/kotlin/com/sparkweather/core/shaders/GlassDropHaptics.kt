package com.sparkweather.core.shaders

import android.content.Context
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import kotlin.math.min

/**
 * Decides which of the hits on the glass are felt, so that rain taps and never buzzes.
 *
 * Two hits are never closer than [MIN_GAP_MS], and over a longer time no more than [PER_SECOND] a
 * second get through; a few may come quickly after a quiet moment, as real rain does. When it is
 * down to its last, only the heavier hits are let through: they are the ones worth feeling.
 */
internal class DropTickGate {
    private var lastMs = Long.MIN_VALUE / 2
    private var saved = MOST_SAVED

    /** True if a hit of [strength], 0..1, at [nowMs] may be felt. Time may only go forwards. */
    fun allows(nowMs: Long, strength: Float): Boolean {
        val since = nowMs - lastMs
        if (since < MIN_GAP_MS) return false
        val now = min(saved + since.coerceAtMost(LONG_AGO_MS) * PER_SECOND / 1000f, MOST_SAVED)
        if (now < 1f) return false
        if (now < 2f && strength < WORTH_THE_LAST) return false
        saved = now - 1f
        lastMs = nowMs
        return true
    }

    companion object {
        const val MIN_GAP_MS = 90L
        const val PER_SECOND = 3.5f
        const val MOST_SAVED = 3f
        const val WORTH_THE_LAST = 0.5f
        private const val LONG_AGO_MS = 10_000L
    }
}

/**
 * The light tap of a drop on the glass. A scaled composition primitive where the motor has them; a
 * pulse of a few milliseconds where it can at least be told how strong; the lightest predefined
 * effect where it has those, and the view's own feedback otherwise.
 *
 * All of it is sent as touch feedback, which the system drops when the user has turned touch
 * vibration off. The motor is asked directly, so the view is asked first whether it may give
 * feedback at all: that is what the app's own switch for vibrations turns off. The effects are
 * made once: nothing is allocated when it rains.
 */
internal class GlassDropHaptics(context: Context, private val view: View) {
    private val vibrator: Vibrator? =
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }
    private val attributes = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)

    private val hasTick = vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK) == true
    private val hasLowTick = vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK) == true
    private val hasStrengths = vibrator != null && !hasTick && vibrator.hasAmplitudeControl()
    private val hasPredefined = vibrator != null && !hasTick && !hasStrengths &&
        vibrator.areAllEffectsSupported(VibrationEffect.EFFECT_TICK) == Vibrator.VIBRATION_EFFECT_SUPPORT_YES

    /** From the lightest drop to the heaviest. All of them are far below a tap on a button. */
    private val rain: Array<VibrationEffect>? = when {
        hasTick -> Array(LEVELS) { primitive(VibrationEffect.Composition.PRIMITIVE_TICK, RAIN_LIGHTEST + (RAIN_HEAVIEST - RAIN_LIGHTEST) * it / (LEVELS - 1)) }
        hasStrengths -> Array(LEVELS) { pulse(RAIN_PULSE_MS, RAIN_PULSE_LIGHTEST + (RAIN_PULSE_HEAVIEST - RAIN_PULSE_LIGHTEST) * it / (LEVELS - 1)) }
        hasPredefined -> arrayOf(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
        else -> null
    }

    /** Snow lands softly: the duller primitive where there is one, and weaker in any case. */
    private val snow: Array<VibrationEffect>? = when {
        hasLowTick -> Array(LEVELS) { primitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, SNOW_LIGHTEST + (SNOW_HEAVIEST - SNOW_LIGHTEST) * it / (LEVELS - 1)) }
        hasTick -> Array(LEVELS) { primitive(VibrationEffect.Composition.PRIMITIVE_TICK, (SNOW_LIGHTEST + (SNOW_HEAVIEST - SNOW_LIGHTEST) * it / (LEVELS - 1)) * 0.6f) }
        hasStrengths -> Array(LEVELS) { pulse(SNOW_PULSE_MS, SNOW_PULSE_LIGHTEST + (SNOW_PULSE_HEAVIEST - SNOW_PULSE_LIGHTEST) * it / (LEVELS - 1)) }
        else -> null
    }

    /** A hit of [strength], 0..1. Whether it may be felt at all is for [DropTickGate] to say. */
    fun tick(strength: Float, isSnow: Boolean) {
        if (!view.isHapticFeedbackEnabled || !view.rootView.isHapticFeedbackEnabled) return
        val effects = if (isSnow) snow else rain
        if (vibrator != null && effects != null) {
            val level = (strength.coerceIn(0f, 1f) * effects.size).toInt().coerceAtMost(effects.size - 1)
            vibrator.vibrate(effects[level], attributes)
        } else if (!isSnow) {
            // Without a choice of strength a flake would feel like a drop, so only rain is felt
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    private fun primitive(kind: Int, scale: Float): VibrationEffect =
        VibrationEffect.startComposition().addPrimitive(kind, scale).compose()

    /** [strength] of the motor's most, for a moment too short for it to get going. */
    private fun pulse(ms: Long, strength: Float): VibrationEffect =
        VibrationEffect.createOneShot(ms, (strength * 255f).toInt().coerceIn(1, 255))

    private companion object {
        const val LEVELS = 4
        const val RAIN_LIGHTEST = 0.12f
        const val RAIN_HEAVIEST = 0.42f
        const val SNOW_LIGHTEST = 0.10f
        const val SNOW_HEAVIEST = 0.30f

        /** Without primitives: a short sharp pulse for a drop, a longer and much weaker one for a flake. */
        const val RAIN_PULSE_MS = 6L
        const val RAIN_PULSE_LIGHTEST = 0.12f
        const val RAIN_PULSE_HEAVIEST = 0.40f
        const val SNOW_PULSE_MS = 10L
        const val SNOW_PULSE_LIGHTEST = 0.06f
        const val SNOW_PULSE_HEAVIEST = 0.16f
    }
}
