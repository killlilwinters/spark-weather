package com.sparkweather.app

import com.sparkweather.app.ThunderScore.Beat
import com.sparkweather.core.shaders.LightningStroke
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThunderScoreTest {
    private fun stroke(energy: Float, seed: Long = 5) = LightningStroke(energy, seed)

    @Test
    fun itIsOneKickWithTheStrokeAndNothingAfterItIsAsStrong() {
        for (seed in 1L..50L) {
            val score = ThunderScore.of(stroke(0.9f, seed))
            assertEquals(0, score.atMs[0])
            assertEquals(Beat.CRACK, score.kind[0])
            assertEquals(Beat.BOOM, score.kind[1])
            assertTrue(score.atMs[1] < 50)
            assertEquals(score.strength[0], score.strength[1], 0f)
            // Whatever follows is rumble, far below the kick: nothing reads as another knock
            for (i in 2 until score.size) {
                assertEquals(Beat.ROLL, score.kind[i])
                assertTrue(score.atMs[i] > score.atMs[i - 1])
                assertTrue(score.strength[i] > 0f && score.strength[i] <= 0.56f * score.strength[0])
            }
        }
    }

    @Test
    fun theStrongestBoltsUseAllTheMotorHasAndFaintOnesLess() {
        assertEquals(1f, ThunderScore.of(stroke(1f)).strength[0], 0f)
        assertEquals(ThunderScore.WEAKEST, ThunderScore.of(stroke(ThunderScore.FAINTEST_BOLT)).strength[0], 0.001f)
        assertTrue(ThunderScore.of(stroke(0.86f)).strength[0] in 0.75f..0.85f)
    }

    @Test
    fun theRumbleIsShortFadesAndGetsSparser() {
        for (seed in 1L..50L) {
            val faint = ThunderScore.of(stroke(ThunderScore.FAINTEST_BOLT, seed))
            val strong = ThunderScore.of(stroke(1f, seed))
            assertTrue(faint.lengthMs <= ThunderScore.SHORTEST_RUMBLE_MS + ThunderScore.ROLL_MS)
            assertTrue(strong.lengthMs in 380..ThunderScore.LONGEST_RUMBLE_MS + ThunderScore.ROLL_MS)
            assertTrue(strong.lengthMs > faint.lengthMs)
            val rolls = (2 until strong.size).toList()
            assertTrue(rolls.size >= 4)
            val gaps = rolls.zipWithNext { a, b -> strong.atMs[b] - strong.atMs[a] }
            assertTrue(gaps.last() > gaps.first())
            assertTrue(gaps.min() >= 40)
            assertTrue(strong.strength[rolls.last()] < 0.35f * strong.strength[rolls.first()])
        }
    }

    @Test
    fun theSameBoltFeelsTheSame() {
        val a = ThunderScore.of(stroke(0.9f, 11))
        val b = ThunderScore.of(stroke(0.9f, 11))
        assertArrayEquals(a.atMs, b.atMs)
        assertArrayEquals(a.strength, b.strength, 0f)
    }

    @Test
    fun theMotorIsUsedByWhatAndroidReportsOfIt() {
        assertEquals(HapticMeans.NONE, HapticMeans.of(hasVibrator = false, hasPrimitives = true, hasAmplitudes = true))
        assertEquals(HapticMeans.PRIMITIVES, HapticMeans.of(hasVibrator = true, hasPrimitives = true, hasAmplitudes = true))
        assertEquals(HapticMeans.PRIMITIVES, HapticMeans.of(hasVibrator = true, hasPrimitives = true, hasAmplitudes = false))
        assertEquals(HapticMeans.AMPLITUDES, HapticMeans.of(hasVibrator = true, hasPrimitives = false, hasAmplitudes = true))
        assertEquals(HapticMeans.ON_OFF, HapticMeans.of(hasVibrator = true, hasPrimitives = false, hasAmplitudes = false))
    }

    @Test
    fun aMotorThatTakesFewBeatsLosesTheFaintestRollsOnly() {
        val score = ThunderScore.of(stroke(1f, 4))
        val few = score.capped(5)
        assertEquals(5, few.size)
        assertEquals(Beat.CRACK, few.kind[0])
        assertEquals(Beat.BOOM, few.kind[1])
        for (i in 1 until few.size) assertTrue(few.atMs[i] > few.atMs[i - 1])
        val dropped = (2 until score.size).filter { score.atMs[it] !in few.atMs }
        assertTrue(dropped.isNotEmpty())
        assertTrue(dropped.maxOf { score.strength[it] } <= (2 until few.size).minOf { few.strength[it] })
        assertTrue(score.capped(100) === score)
    }

    @Test
    fun withAmplitudesTheKickIsFullAndTheMotorHumsOnWhileItFades() {
        val score = ThunderScore.of(stroke(1f, 6))
        val (timings, amplitudes) = score.amplitudeWave()
        assertEquals(timings.size, amplitudes.size)
        assertEquals(255, amplitudes[0])
        assertTrue(timings.all { it > 0 })
        assertTrue(amplitudes.all { it in 1..255 })
        // Only the crack and the boom right behind it are at full strength
        assertEquals(2, amplitudes.count { it == 255 })
        assertEquals(score.lengthMs.toFloat(), timings.sum().toFloat(), 30f)
        // After the kick it never comes back up to half of it
        var at = 0L
        for (i in timings.indices) {
            if (at > 100) assertTrue(amplitudes[i] < 150)
            at += timings[i]
        }
    }

    @Test
    fun onAndOffAloneItIsOneLongBuzzAndEverShorterSparserOnesBehindIt() {
        for (seed in 1L..30L) {
            val wave = ThunderScore.of(stroke(1f, seed)).onOffWave()
            assertEquals(0L, wave[0])
            assertEquals(0, wave.size % 2)
            val on = wave.filterIndexed { i, _ -> i % 2 == 1 }
            val off = wave.filterIndexed { i, _ -> i % 2 == 0 }.drop(1)
            assertEquals(110L, on[0])
            // Too short to be knocks of their own
            assertTrue(on.drop(1).all { it in 5..20 })
            assertTrue(on.last() < on[1])
            assertTrue(off.all { it >= 12 })
            assertTrue(off.last() > off.first())
            assertTrue(wave.sum() in 350..560)
        }
        // A faint bolt kicks more briefly
        assertTrue(ThunderScore.of(stroke(ThunderScore.FAINTEST_BOLT)).onOffWave()[1] < 70)
    }
}
