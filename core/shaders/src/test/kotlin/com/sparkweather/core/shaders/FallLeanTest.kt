package com.sparkweather.core.shaders

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which way things fall for a phone held in every possible way. Degrees, to the right. */
class FallLeanTest {
    private val gravity = ScreenGravity(null)
    private val lean = FallLean()
    private var now = 1_000_000_000L

    private fun rad(degrees: Float) = degrees * (PI / 180.0).toFloat()
    private fun deg(sine: Float) = asin(sine) * (180.0 / PI).toFloat()
    /** For a phone turned to [side] and tipped back by [back]. */
    private fun leanFor(side: Float, back: Float = 0f): Float {
        val x = sin(rad(side))
        val rest = cos(rad(side))
        return FallLean.leanFor(x, rest * cos(rad(back)), -rest * sin(rad(back))) * (180.0 / PI).toFloat()
    }

    /** [seconds] of 60 frames each, hearing 50 times a second what [phone] says. */
    private fun hold(seconds: Float, onFrame: () -> Unit = {}, phone: () -> Float?) {
        repeat((seconds * 60).toInt()) {
            phone()?.let { gravity.hear(sin(rad(it)), cos(rad(it)), 0f) }
            now += 16_666_667L
            lean.advance(now, gravity.read(now))
            onFrame()
        }
    }

    @Test
    fun aSmallTurnIsUprightAndALargerOneIsTrue() {
        assertEquals(0f, leanFor(0f), 0f)
        assertEquals(0f, leanFor(1.9f), 0f)
        for (a in listOf(10f, 20f, 30f, 45f)) {
            assertEquals(a, leanFor(a), 0.01f)
            assertEquals(-a, leanFor(-a), 0.01f)
        }
    }

    @Test
    fun onItsSideItLeansTheMostAndOnItsHeadNothingFallsUp() {
        assertEquals(60f, leanFor(90f), 1.5f)
        assertEquals(-60f, leanFor(-90f), 1.5f)
        assertEquals(0f, leanFor(179.9f), 0.01f)
        assertEquals(0f, leanFor(-179.9f), 0.01f)
        var before = leanFor(-180f)
        for (i in -1800..1800) {
            val here = leanFor(i / 10f)
            assertTrue("$here at ${i / 10f}", abs(here) <= FallLean.MOST)
            assertTrue("jumps at ${i / 10f}", abs(here - before) < 0.2f)
            before = here
        }
    }

    @Test
    fun tippedBackAPhoneLeansAsMuchAsUpright() {
        for (side in listOf(-70f, -40f, -12f, 0f, 5f, 25f, 45f)) {
            for (back in listOf(45f, 80f, 90f)) assertEquals("$side, $back", leanFor(side), leanFor(side, back), 0.02f)
        }
    }

    @Test
    fun tippedBackItIsAsCalmAsUpright() {
        val random = Random(2)
        for (back in listOf(0f, 45f, 80f, 90f)) for (side in listOf(0f, 25f)) {
            var low = 90f
            var high = -90f
            var i = 0
            repeat(420) {
                // The noise of a sensor on all three axes, far more than a resting phone has
                fun noise() = random.nextFloat() * 0.02f - 0.01f
                gravity.hear(
                    sin(rad(side)) + noise(),
                    cos(rad(side)) * cos(rad(back)) + noise(),
                    -cos(rad(side)) * sin(rad(back)) + noise()
                )
                now += 16_666_667L
                lean.advance(now, gravity.read(now))
                if (i++ > 240) {
                    low = minOf(low, deg(lean.rainX))
                    high = maxOf(high, deg(lean.rainX))
                }
            }
            assertEquals("$side, $back", side, (low + high) / 2f, 0.3f)
            assertTrue("$side, $back: $low..$high", high - low < 0.4f)
        }
    }

    @Test
    fun tippingItBackAndForthChangesNothing() {
        gravity.override = ScreenGravity.Pose(lean = 20f, pitch = 0f)
        hold(4f) { null }
        for (pitch in 0 downTo -90 step 2) {
            gravity.override = ScreenGravity.Pose(lean = 20f, pitch = pitch.toFloat())
            hold(0.04f, onFrame = { assertEquals("$pitch", 20f, deg(lean.rainX), 0.6f) }) { null }
        }
        // Lying on a table, and tilted only then
        gravity.override = ScreenGravity.Pose(lean = -30f, pitch = -90f)
        hold(5f) { null }
        assertEquals(-30f, deg(lean.rainX), 0.1f)
        assertEquals(-30f, deg(lean.snowX), 0.1f)
    }

    @Test
    fun itTurnsSmoothlyWithoutOvershootAndSnowFollowsLater() {
        hold(0.5f) { 0f }
        var before = 0f
        var rainAt = 0f
        var snowAt = 0f
        var t = 0f
        hold(4f, onFrame = {
            t += 1f / 60f
            val rain = deg(lean.rainX)
            val snow = deg(lean.snowX)
            assertTrue("back at $t", rain >= before - 1e-3f)
            assertTrue("jumps at $t", rain - before < 5f)
            assertTrue("over at $t", rain <= 40.01f && snow <= rain + 1e-3f)
            if (rainAt == 0f && rain > 30f) rainAt = t
            if (snowAt == 0f && snow > 30f) snowAt = t
            before = rain
        }) { 40f }
        assertEquals(40f, deg(lean.rainX), 0.1f)
        assertEquals(40f, deg(lean.snowX), 0.3f)
        assertTrue("$rainAt", rainAt in 0.2f..0.6f)
        assertTrue("$snowAt", snowAt in 0.7f..1.5f)
    }

    @Test
    fun aTremblingHandIsNotSeen() {
        val random = Random(1)
        for (angle in listOf(0f, 25f)) {
            hold(3f) { angle }
            var low = 90f
            var high = -90f
            var i = 0
            // Two degrees at 9 Hz, and the sensor's own noise
            hold(4f, onFrame = {
                low = minOf(low, deg(lean.rainX))
                high = maxOf(high, deg(lean.rainX))
            }) { angle + 2f * sin(i++ * 0.94f) + random.nextFloat() * 0.6f - 0.3f }
            assertTrue("$low..$high", high - low < 0.35f)
        }
    }

    @Test
    fun aSensorThatFallsSilentLetsGo() {
        hold(3f) { 30f }
        hold(0.9f) { null }
        assertEquals(30f, deg(lean.rainX), 0.1f)
        hold(6f) { null }
        assertEquals(0f, lean.rainX, 0f)
        assertEquals(1f, lean.rainY, 0f)
    }

    @Test
    fun aPauseKeepsTheLeanAndTheFirstWordAfterItCountsAtOnce() {
        hold(3f) { 30f }
        repeat(20) {
            now += 16_666_667L
            lean.advance(now, null)
        }
        assertEquals(30f, deg(lean.rainX), 0.1f)
        val after = ScreenGravity(null)
        after.hear(sin(rad(-20f)), cos(rad(-20f)), 0f)
        now += 16_666_667L
        lean.advance(now, after.read(now))
        assertEquals(-20f, deg(lean.rainX), 0.01f)
        assertEquals(-20f, deg(lean.snowX), 0.01f)
    }

    @Test
    fun withoutAnySensorItIsExactlyUpright() {
        hold(5f) { null }
        assertEquals(0f, lean.rainX, 0f)
        assertEquals(1f, lean.snowY, 0f)
    }
}
