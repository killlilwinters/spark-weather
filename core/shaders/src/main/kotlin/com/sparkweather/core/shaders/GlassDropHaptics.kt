package com.sparkweather.core.shaders

import android.content.Context
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Decides which of the hits on the glass are felt, so that rain taps and never buzzes.
 *
 * Two hits are never closer than [MIN_GAP_MS]. After each one the hand rests a while longer, and how
 * long is drawn by lot: a fixed limit would even out a downpour into the beat of a clock. Light hits
 * wait longer than heavy ones, which are those worth feeling.
 */
internal class DropTickGate {
    private val rng = FastRandom(0x71C4)
    private var lastMs = Long.MIN_VALUE / 2
    private var rest = 0f

    /**
     * True if a hit of [strength], 0..1, at [nowMs] may be felt. Time may only go forwards. In a
     * [downpour], 0..1, the hand rests less: it patters like on an umbrella.
     */
    fun allows(nowMs: Long, strength: Float, downpour: Float = 0f): Boolean {
        val since = nowMs - lastMs
        val pause = (if (strength < HEAVY) LIGHT_REST_MS else HEAVY_REST_MS) * (1f - DOWNPOUR_HASTE * downpour)
        if (since < MIN_GAP_MS + rest * pause) return false
        lastMs = nowMs
        rest = rng.wait()
        return true
    }

    companion object {
        const val MIN_GAP_MS = 90L

        /** On average. Of the five drops a second of steady rain, about three are felt. */
        const val HEAVY_REST_MS = 80f
        const val LIGHT_REST_MS = 200f
        const val HEAVY = 0.5f

        /** How much of the rest a downpour takes away: about six taps a second are left of its patter. */
        const val DOWNPOUR_HASTE = 0.6f
    }
}

/**
 * The light tap of a drop on the glass. A scaled composition primitive where the motor has them; a
 * pulse of a few milliseconds where it can at least be told how strong; the lightest predefined
 * effect where it has those, and the view's own feedback otherwise.
 *
 * All of it is sent as touch feedback, which the system drops when the user has turned touch
 * vibration off. The motor is asked directly, so the view is asked first whether it may give
 * feedback at all: that is what Vibrations in Settings turns off. The effects are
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
        if (!view.isHapticFeedbackEnabled) return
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
