package com.sparkweather.app

import android.os.Vibrator

/**
 * What a phone's motor can do, by what Android reports about it and never by which phone it is.
 * Whatever wants more than a predefined click chooses its effect by this.
 */
internal enum class HapticMeans {
    /** Nothing to vibrate with. */
    NONE,

    /** Composed primitives: the most exact a motor offers. */
    PRIMITIVES,

    /** No primitives, but a strength for every moment of a waveform. */
    AMPLITUDES,

    /** Only on and off: strength is how long it runs. */
    ON_OFF;

    companion object {
        fun of(hasVibrator: Boolean, hasPrimitives: Boolean, hasAmplitudes: Boolean): HapticMeans = when {
            !hasVibrator -> NONE
            hasPrimitives -> PRIMITIVES
            hasAmplitudes -> AMPLITUDES
            else -> ON_OFF
        }

        /** [primitives] are those the effect cannot do without. */
        fun of(vibrator: Vibrator?, vararg primitives: Int): HapticMeans = of(
            hasVibrator = vibrator != null && vibrator.hasVibrator(),
            hasPrimitives = vibrator != null && primitives.isNotEmpty() && vibrator.areAllPrimitivesSupported(*primitives),
            hasAmplitudes = vibrator?.hasAmplitudeControl() == true
        )
    }
}
