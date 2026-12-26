package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CitySkiesTest {
    @Test
    fun `a card finds all it changes in the main sky`() {
        for (sky in listOf(WEATHER_SKY_AGSL, SDR_SKY_AGSL)) {
            val card = asCardSky(sky)
            assertFalse(card.contains("0.14 * uPrecip"))
            assertFalse(card.contains("0.15 * uPrecip"))
            assertFalse(card.contains("exp(-distCel * 3.2)"))
            assertFalse(card.contains("distCel * 1.85"))
            assertTrue(card.contains("(i == 2) ? 0.08 : 0.07"))
            assertTrue(card.contains("0.26 * (1.0 - d1)"))
            assertTrue(card.contains("rFar * 0.38 + rMid * 0.66, 0.0, 0.66"))
        }
    }

    @Test
    fun `the sun and the moon of every weather stand on the card`() {
        val shownPart = 121f / CardSky.Height.value
        for (condition in WeatherCondition.entries) for (elevation in -2..60 step 2) {
            val frame = SkyFrame().apply { set(condition.toSceneState().copy(solarElevationDeg = elevation.toFloat())) }
            CardSky.fit(frame)
            assertTrue("$condition at $elevation: ${frame.discY}", frame.discY in -0.02f..shownPart - SkyDisc.RADIUS)
        }
    }

    @Test
    fun `cities have different stars`() {
        assertNotEquals(StarField(200, 180, seed = 1).map.toList(), StarField(200, 180, seed = 2).map.toList())
        assertEquals(StarField(200, 180).map.toList(), StarField(200, 180).map.toList())
    }

    @Test
    fun `a storm in a card has no bolts`() {
        val schedule = StormSchedule(Random(5), hasBolts = false)
        var at = 0f
        repeat(200) {
            val plan = schedule.next(at)
            assertEquals(StrikeKind.CLOUD_FLASH, plan.kind)
            at = plan.startsAt
        }
    }
}
