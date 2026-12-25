package com.sparkweather.app

import android.content.Context
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibrationEffect.Composition
import android.os.Vibrator
import android.os.VibratorManager
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.sparkweather.core.shaders.LightningStroke
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * What a bolt feels like, written down before any motor is asked: one very strong kick with the
 * return stroke, and a short rumble that fades away behind it. Flickers of the channel are not
 * felt: they would read as further knocks.
 */
internal class ThunderScore(
    /** When each beat falls, in milliseconds after the stroke, in order. */
    val atMs: IntArray,
    val kind: Array<Beat>,
    /** 0..1 of all the motor has. */
    val strength: FloatArray
) {
    /** The kick is a [CRACK] and the [BOOM] right behind it; a [ROLL] is one beat of the rumble. */
    enum class Beat { CRACK, BOOM, ROLL }

    val size: Int get() = atMs.size
    val lengthMs: Int get() = atMs.last() + ROLL_MS

    companion object {
        /** The weakest bolt there is still kicks at this share of the motor's range; the strongest use all of it. */
        const val WEAKEST = 0.6f

        /** The rumble is over this long after a faint bolt and after the strongest. */
        const val SHORTEST_RUMBLE_MS = 260
        const val LONGEST_RUMBLE_MS = 460

        /** The body of the thunder follows its crack this closely, and the rolling begins after it. */
        private const val BOOM_AT_MS = 34
        private const val ROLL_FROM_MS = 105

        /** Rolls begin this far apart and come ever further apart, up to [SPARSER] times as far at the end. */
        private const val ROLL_GAP_MS = 48
        private const val SPARSER = 2.2f
        const val ROLL_MS = 50

        /** The rumble begins at this share of the kick and is all but gone at its end. */
        private const val ROLL_STRENGTH = 0.55f

        /** [energyRange] is the energy of the faintest bolt, which is felt at [WEAKEST]. */
        fun of(stroke: LightningStroke, energyRange: Float = FAINTEST_BOLT): ThunderScore {
            val power = ((stroke.energy - energyRange) / (1f - energyRange)).coerceIn(0f, 1f)
            val full = WEAKEST + (1f - WEAKEST) * power
            val rumble = SHORTEST_RUMBLE_MS + ((LONGEST_RUMBLE_MS - SHORTEST_RUMBLE_MS) * power).roundToInt()
            val random = Random(stroke.seed)

            val at = arrayListOf(0, BOOM_AT_MS)
            val kind = arrayListOf(Beat.CRACK, Beat.BOOM)
            val strength = arrayListOf(full, full)
            var ms = ROLL_FROM_MS
            while (ms < rumble) {
                val gone = ms / rumble.toFloat()
                at += ms
                kind += Beat.ROLL
                // Unevenly, as thunder comes back from near and far, but always fading
                strength += (full * ROLL_STRENGTH * exp(-3f * gone) * (0.75f + 0.25f * random.nextFloat())).coerceIn(0.04f, 1f)
                ms += (ROLL_GAP_MS * (1f + (SPARSER - 1f) * gone) * (0.85f + 0.3f * random.nextFloat())).roundToInt()
            }
            return ThunderScore(at.toIntArray(), kind.toTypedArray(), strength.toFloatArray())
        }

        /** Bolts are never fainter than this, see `StormSchedule`. */
        const val FAINTEST_BOLT = 0.72f

        /** Where the motor takes a strength for every moment: how long the crack and the boom run. */
        private const val CRACK_MS = 30
        private const val BOOM_MS = 60

        /** Between two beats the motor runs on at this share of the next one: a rumble, not a row of taps. */
        private const val HUM = 0.45f

        /**
         * Where it is only on or off, strength is time. The kick is one long buzz. The rumble is
         * buzzes too short to be knocks of their own, ever shorter and further apart.
         */
        private const val KICK_BUZZ_MS = 110
        private const val BUZZ_MS = 5
        private const val BUZZ_MORE_MS = 22
        private const val SHORTEST_OFF_MS = 12
    }

    /** At most [most] beats, for motors that take only so many at once: the faintest rolls go first. */
    fun capped(most: Int): ThunderScore {
        if (size <= most) return this
        val keep = (0 until size).sortedBy { if (kind[it] == Beat.ROLL) strength[it] else 2f }.takeLast(most).sorted()
        return ThunderScore(IntArray(most) { atMs[keep[it]] }, Array(most) { kind[keep[it]] }, FloatArray(most) { strength[keep[it]] })
    }

    /** For a motor with amplitudes: how long each stretch lasts, and how strong it is, 0..255. */
    fun amplitudeWave(): Pair<LongArray, IntArray> {
        val timings = ArrayList<Long>()
        val amplitudes = ArrayList<Int>()
        var endsAt = 0
        for (i in 0 until size) {
            val gap = atMs[i] - endsAt
            if (gap > 0) {
                timings += gap.toLong()
                amplitudes += if (i == 0) 0 else (255 * HUM * strength[i]).roundToInt()
            }
            val start = maxOf(atMs[i], endsAt)
            val length = when (kind[i]) {
                Beat.CRACK -> CRACK_MS
                Beat.BOOM -> BOOM_MS
                Beat.ROLL -> ROLL_MS / 2
            }
            // A beat ends where the next begins
            val until = if (i + 1 < size) minOf(start + length, maxOf(atMs[i + 1], start + 1)) else start + length
            timings += (until - start).toLong()
            amplitudes += (255 * strength[i]).roundToInt().coerceIn(1, 255)
            endsAt = until
        }
        return timings.toLongArray() to amplitudes.toIntArray()
    }

    /** For a motor that is only on or off: off, on, off, on and so on, in milliseconds. */
    fun onOffWave(): LongArray {
        val timings = ArrayList<Long>()
        timings += 0L
        var endsAt = (KICK_BUZZ_MS * strength[0]).roundToInt()
        timings += endsAt.toLong()
        for (i in 0 until size) {
            if (kind[i] != Beat.ROLL) continue
            val start = maxOf(atMs[i], endsAt + SHORTEST_OFF_MS)
            val on = BUZZ_MS + (BUZZ_MORE_MS * strength[i]).roundToInt()
            timings += (start - endsAt).toLong()
            timings += on.toLong()
            endsAt = start + on
        }
        return timings.toLongArray()
    }
}

/**
 * Lets a bolt be felt, in one of two ways, chosen by [HapticMeans]:
 *  - Advanced, where the motor has the primitives for it: a click and a thud at once for the kick,
 *    low ticks for the rumble, each at its strength and its moment.
 *  - Simple: a waveform shaped by amplitude where the motor has amplitudes, and where it is only on
 *    or off one long buzz and ever shorter, sparser ones behind it.
 *
 * All of it is sent as touch feedback, which Android drops when the user has turned touch vibration
 * off, and none of it when the app's own Vibrations switch is off.
 */
internal class ThunderHaptics(context: Context, private val view: View) {
    private val vibrator: Vibrator? =
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.takeIf { it.hasVibrator() }
    private val attributes = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
    private val means = HapticMeans.of(vibrator, *PRIMITIVES)
    private val durations: IntArray =
        if (means == HapticMeans.PRIMITIVES) vibrator!!.getPrimitiveDurations(*PRIMITIVES) else IntArray(PRIMITIVES.size)

    fun play(stroke: LightningStroke) {
        val motor = vibrator ?: return
        if (!view.isHapticFeedbackEnabled) return
        // Not in the middle of drawing the picture it belongs to
        view.post {
            if (!view.isHapticFeedbackEnabled) return@post
            val score = ThunderScore.of(stroke)
            val effect = when (means) {
                HapticMeans.PRIMITIVES -> composed(score.capped(MOST_PRIMITIVES))
                HapticMeans.AMPLITUDES -> score.amplitudeWave().let { VibrationEffect.createWaveform(it.first, it.second, -1) }
                HapticMeans.ON_OFF -> VibrationEffect.createWaveform(score.onOffWave(), -1)
                HapticMeans.NONE -> return@post
            }
            motor.vibrate(effect, attributes)
        }
    }

    private fun composed(score: ThunderScore): VibrationEffect {
        val composition = VibrationEffect.startComposition()
        // A primitive's delay counts from the end of the one before it
        var endsAt = 0
        for (i in 0 until score.size) {
            val which = when (score.kind[i]) {
                ThunderScore.Beat.CRACK -> CLICK
                ThunderScore.Beat.BOOM -> THUD
                ThunderScore.Beat.ROLL -> LOW_TICK
            }
            composition.addPrimitive(PRIMITIVES[which], score.strength[i], (score.atMs[i] - endsAt).coerceAtLeast(0))
            endsAt = maxOf(endsAt, score.atMs[i]) + durations[which]
        }
        return composition.compose()
    }

    private companion object {
        /** All three are needed for the advanced version. */
        val PRIMITIVES = intArrayOf(Composition.PRIMITIVE_CLICK, Composition.PRIMITIVE_THUD, Composition.PRIMITIVE_LOW_TICK)
        const val CLICK = 0
        const val THUD = 1
        const val LOW_TICK = 2

        /**
         * Motors take only so many primitives in one effect, and Android does not say how many
         * before version 16; none that has primitives takes fewer than this.
         */
        const val MOST_PRIMITIVES = 16
    }
}

@Composable
internal fun rememberThunderHaptics(): ThunderHaptics {
    val view = LocalView.current
    return remember(view) { ThunderHaptics(view.context, view) }
}
