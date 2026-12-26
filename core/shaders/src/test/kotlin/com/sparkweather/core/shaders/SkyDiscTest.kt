package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSceneState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

class SkyDiscTest {
    private fun at(elevation: Float, condition: WeatherCondition = WeatherCondition.CLEAR_DAY) =
        SkyDisc.of(condition.toSceneState().copy(solarElevationDeg = elevation, dayProgress = WeatherSceneState.afternoonAt(elevation)))

    @Test
    fun theMoonIsAlwaysAtItsPlace() {
        for (e in -900..200) {
            val disc = at(e / 10f, WeatherCondition.CLEAR_NIGHT)
            assertEquals(0.76f, disc.x, 0f)
            assertEquals(0.185f, disc.y, 0f)
            assertFalse(disc.isSun)
        }
        assertEquals(1f, at(-10f).light, 0f)
        // Even right at the horizon, where a forecast may already say night
        assertTrue(at(0f, WeatherCondition.CLEAR_NIGHT).light >= 0.4f)
    }

    /** A day in which the sun gets [highest] degrees high. */
    private fun day(progress: Float, highest: Float = 50f) = SkyDisc.of(
        WeatherCondition.CLEAR_DAY.toSceneState().copy(
            solarElevationDeg = highest * sin(PI.toFloat() * progress),
            dayProgress = progress
        )
    )

    @Test
    fun aSettingSunSitsBetweenTheTextAndTheFirstCard() {
        // The header's text ends at 945 px of 2160 and the first card starts at 1188
        val sun = at(3f)
        assertTrue(sun.isSun && sun.light == 1f)
        assertTrue("${sun.y}", sun.y - SkyDisc.RADIUS > 0.40f && sun.y + SkyDisc.RADIUS < 0.55f)
    }

    @Test
    fun theSunCrossesTheScreenAsOnTheIphone() {
        fun check(progress: Float, highest: Float, x: Float, y: Float) {
            val sun = day(progress, highest)
            assertEquals("x at $progress", x, sun.x, 0.04f)
            assertEquals("y at $progress", y, sun.y, 0.03f)
        }
        check(0.08f, highest = 38f, x = 0.01f, y = 0.165f)
        check(0.554f, highest = 80f, x = 0.54f, y = 0.03f)
        check(0.886f, highest = 47f, x = 0.95f, y = 0.14f)
    }

    @Test
    fun morningIsTheMirrorOfTheEvening() {
        for (p in 1..49) {
            val morning = day(p / 100f)
            val evening = day(1f - p / 100f)
            assertEquals(1f - evening.x, morning.x, 3e-3f)
            assertEquals(evening.y, morning.y, 3e-3f)
        }
    }

    @Test
    fun theSunPassesTheTextOnItsSides() {
        for (p in 1..99) {
            val sun = day(p / 100f)
            // On a phone twice as tall as it is wide, the radius spans twice the share of the width
            if (sun.y + SkyDisc.RADIUS > 0.20f && sun.y - SkyDisc.RADIUS < 0.42f) {
                assertTrue("at $p", abs(sun.x - 0.5f) - 2 * SkyDisc.RADIUS > 0.12f)
            }
        }
    }

    @Test
    fun nothingVisibleJumpsFromDayToNight() {
        val path = (450 downTo -200).map { at(it / 10f) }
        path.zipWithNext { a, b ->
            assertTrue(hypot(a.x - b.x, a.y - b.y) * minOf(a.light, b.light) < 0.009f)
            assertTrue(abs(a.light - b.light) < 0.08f)
        }
        // They change places in the dark
        val handover = path.zipWithNext().single { (a, b) -> a.isSun != b.isSun }
        assertTrue(handover.first.light < 0.01f && handover.second.light < 0.01f)
    }

    @Test
    fun otherSkiesKeepTheirLight() {
        fun check(condition: WeatherCondition, x: Float, y: Float) {
            val disc = SkyDisc.of(condition.toSceneState())
            assertEquals(condition.name, x, disc.x, 1e-4f)
            assertEquals(condition.name, y, disc.y, 1e-4f)
            assertEquals(condition.name, 1f, disc.light, 0f)
        }
        check(WeatherCondition.CLEAR_DAY, 0.57733f, 0.03338f)
        check(WeatherCondition.CLEAR_NIGHT, 0.76f, 0.185f)
        check(WeatherCondition.PARTLY_CLOUDY_NIGHT, 0.76f, 0.185f)
        check(WeatherCondition.HEAVY_RAIN, 0.76f, 0.185f)
        check(WeatherCondition.THUNDERSTORM, 0.76f, 0.185f)
        check(WeatherCondition.SNOW, 0.96400f, 0.15160f)
    }
}
