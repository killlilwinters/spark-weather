package com.sparkweather.core.shaders

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The way of the far rain and snow, which must bend and never leap. */
class SkyFlowTest {
    private val flow = SkyFlow()
    private val wind = 0.6f
    private val rainSpeed = 510f + 315f * 0.8f

    /** Where a drop of a middling column has come on the screen, as the shader places it. */
    private fun rain(): Pair<Float, Float> {
        val down = flow.rainDown + flow.rainTogether
        return flow.rainAcross - SkyFlow.rainSlant(wind) * down to down
    }

    private fun advance(t: Float, lean: Float) =
        flow.advance(t, wind, 0.8f, sin(lean), cos(lean), sin(lean), cos(lean))

    @Test
    fun uprightItIsTimeTimesSpeed() {
        for (i in 0..500) flow.advance(i * 0.04f, wind, 0.8f)
        assertEquals(20f * rainSpeed, flow.rainDown, 2f)
        assertEquals(20f, flow.snowDown, 1e-3f)
        assertEquals(0f, flow.rainTogether, 0f)
        assertEquals(0f, flow.rainAcross, 0f)
        assertEquals(0f, flow.snowAcross, 0f)
    }

    @Test
    fun aDropGoesTheWayItsStreakPoints() {
        for (degrees in listOf(-60f, -35f, 35f, 60f)) {
            val a = Math.toRadians(degrees.toDouble()).toFloat()
            advance(100f, a)
            val from = rain()
            for (i in 1..50) advance(100f + i * 0.01f, a)
            val to = rain()
            val slope = (to.first - from.first) / (to.second - from.second)
            assertEquals((sin(a) - SkyFlow.rainSlant(wind)) / cos(a), slope, 0.02f)
        }
    }

    @Test
    fun aTurnOfThePhoneBendsTheWayAndNeverBreaksIt() {
        advance(1000f, 0f)
        var before = rain()
        var snowBefore = flow.snowAcross to flow.snowDown
        for (i in 1..400) {
            // From one side to the other and back, as fast as [FallLean] ever turns
            advance(1000f + i * 0.0386f, 1.04f * sin(i * 0.1f))
            val now = rain()
            val step = hypot(now.first - before.first, now.second - before.second)
            assertTrue("$i: $step", step < rainSpeed * 0.0386f * 1.35f)
            assertTrue(now.second > before.second)
            val snow = hypot(flow.snowAcross - snowBefore.first, flow.snowDown - snowBefore.second)
            assertTrue("$i: $snow", abs(snow - 0.0386f) < 0.001f)
            before = now
            snowBefore = flow.snowAcross to flow.snowDown
        }
    }
}
