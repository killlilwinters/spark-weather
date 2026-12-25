package com.sunsetweather.core.shaders

import com.sunsetweather.core.model.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class SkyDiscTest {
    private fun at(elevation: Float, condition: WeatherCondition = WeatherCondition.CLEAR_DAY) =
        SkyDisc.of(condition.toSceneState().copy(solarElevationDeg = elevation))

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

    @Test
    fun aLowSunSitsBetweenTheTextAndTheFirstCard() {
        // The header's text ends at 945 px of 2160 and the first card starts at 1188
        for (e in 5..7) {
            val sun = at(e.toFloat())
            assertTrue(sun.isSun && sun.light == 1f)
            assertTrue(sun.y - SkyDisc.RADIUS > 0.42f && sun.y + SkyDisc.RADIUS < 0.55f)
        }
    }

    @Test
    fun theSunPassesTheTextOnTheRight() {
        for (e in 60..450) {
            val sun = at(e / 10f)
            // On a phone twice as tall as it is wide, the radius spans twice the share of the width
            if (sun.y + SkyDisc.RADIUS > 0.20f && sun.y - SkyDisc.RADIUS < 0.42f) {
                assertTrue("at $e", sun.x - 2 * SkyDisc.RADIUS > 0.62f)
            }
        }
    }

    @Test
    fun nothingVisibleJumpsFromDayToNight() {
        val path = (450 downTo -200).map { at(it / 10f) }
        path.zipWithNext { a, b ->
            assertTrue(hypot(a.x - b.x, a.y - b.y) * minOf(a.light, b.light) < 0.006f)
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
        check(WeatherCondition.CLEAR_DAY, 0.74f, 0.14f)
        check(WeatherCondition.CLEAR_NIGHT, 0.76f, 0.185f)
        check(WeatherCondition.PARTLY_CLOUDY_NIGHT, 0.76f, 0.185f)
        check(WeatherCondition.HEAVY_RAIN, 0.76f, 0.185f)
        check(WeatherCondition.THUNDERSTORM, 0.76f, 0.185f)
        check(WeatherCondition.SNOW, 0.74f, 0.19f - 0.05f * 42f / 75f)
    }
}
