package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSceneState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyLightsTest {
    private fun SkyLights.at(scene: WeatherSceneState, t: Float = 0f, headroom: Float = 1f) = apply {
        update(SkyFrame().apply { set(scene) }, FallingStar(), 540f, 1080f, t, headroom, bolts = scene.condition.isStorm)
    }

    private fun lights(condition: WeatherCondition, t: Float = 0f, headroom: Float = 1f) =
        SkyLights().at(condition.toSceneState(), t, headroom)

    @Test
    fun theMoonLightsTheGlassFromItsPlace() {
        val moon = lights(WeatherCondition.CLEAR_NIGHT).disc
        assertEquals(SkyDisc.MOON_X, moon.x, 0f)
        assertEquals(SkyDisc.MOON_Y, moon.y, 0f)
        assertTrue(moon.level > 0f && moon.level <= 1f)
    }

    @Test
    fun headroomMakesTheSunBrighterThanTheMoon() {
        val sun = lights(WeatherCondition.CLEAR_DAY, headroom = 2.5f).disc.level
        val moon = lights(WeatherCondition.CLEAR_NIGHT, headroom = 2f).disc.level
        assertTrue("$sun $moon", sun > moon && moon > 1f && sun <= 2.5f)
    }

    @Test
    fun anOvercastSkyHasNoDisc() {
        for (c in listOf(WeatherCondition.HEAVY_RAIN, WeatherCondition.SNOW, WeatherCondition.THUNDERSTORM)) {
            assertEquals(c.name, 0f, lights(c, headroom = 2.5f).disc.level, 0f)
        }
    }

    @Test
    fun lightningLightsTheGlassOnlyWhileItFlashes() {
        // The bolt shows in the last 9 % of each 3.125 s
        assertEquals(0f, lights(WeatherCondition.THUNDERSTORM, t = 1f).lightning.level, 0f)
        assertTrue(lights(WeatherCondition.THUNDERSTORM, t = 2.87f, headroom = 2.5f).lightning.level > 1.5f)
        assertEquals(0f, lights(WeatherCondition.CLEAR_DAY, t = 2.87f).lightning.level, 0f)
        for (i in 0..40) assertTrue(SkyLights.boltX(i * 3.2f) in 0.22f..0.78f)
    }

    @Test
    fun glassIsDrawnAnewOnlyWhenALightChanges() {
        val lights = SkyLights()
        val scene = WeatherCondition.CLEAR_NIGHT.toSceneState()
        lights.at(scene)
        val first = lights.revision
        for (i in 1..200) lights.at(scene, t = i / 26f)
        assertEquals(first, lights.revision)
        lights.at(scene, headroom = 1.5f)
        assertTrue(lights.revision != first)
    }

    @Test
    fun aCrescentIsFainterThanAFullMoon() {
        assertEquals(1f, SkyLights.moonShare(0.5f), 0f)
        assertEquals(0.25f, SkyLights.moonShare(0f), 0f)
        assertEquals(SkyLights.moonShare(0.3f), SkyLights.moonShare(0.7f), 1e-5f)
    }
}
