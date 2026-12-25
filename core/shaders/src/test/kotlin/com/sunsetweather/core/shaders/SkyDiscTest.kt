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
        for (e in -900..-51) {
            val disc = at(e / 10f, WeatherCondition.CLEAR_NIGHT)
            assertEquals(0.76f, disc.x, 0f)
            assertEquals(0.185f, disc.y, 0f)
            assertFalse(disc.isSun)
        }
        assertEquals(1f, at(-10f).light, 0f)
    }

    @Test
    fun aLowSunSitsRightOfTheTextAndAboveTheCard() {
        for (e in 1..6) {
            val sun = at(e.toFloat())
            assertTrue(sun.isSun && sun.light == 1f)
            // On a phone twice as tall as it is wide, the radius spans twice the share of the width
            assertTrue(sun.x - 2 * SkyDisc.RADIUS > 0.70f)
            assertTrue(sun.y in 0.43f..0.47f)
        }
    }

    @Test
    fun nothingVisibleJumpsFromDayToNight() {
        val path = (450 downTo -200).map { at(it / 10f) }
        path.zipWithNext { a, b ->
            assertTrue(hypot(a.x - b.x, a.y - b.y) * minOf(a.light, b.light) < 0.006f)
            assertTrue(abs(a.light - b.light) < 0.06f)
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
