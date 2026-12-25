package com.sparkweather.app

import com.sparkweather.core.model.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PagerSkyTest {
    private fun position(page: Int, offset: Float, settled: Int = page, target: Int = page, isScrolling: Boolean = true) =
        PagerSkyPosition.of(page, offset, settled, target, isScrolling, last = 3)

    @Test
    fun betweenTwoPagesTheLeftOneAndTheWayAreTheSameFromBothSides() {
        // The pager calls the nearer page current: past the middle that is the one on the right
        for (at in listOf(position(1, 0.4f), position(2, -0.6f))) {
            assertTrue(PagerSkyPosition.isBetween(at))
            assertEquals(1, PagerSkyPosition.left(at))
            assertEquals(0.4f, PagerSkyPosition.fraction(at), 1e-4f)
        }
    }

    @Test
    fun aPageAtRestIsAlone() {
        for (at in listOf(position(2, 0f, isScrolling = false), position(2, 0.0005f), position(2, -0.0005f))) {
            assertFalse(PagerSkyPosition.isBetween(at))
            assertFalse(PagerSkyPosition.arrivesByMoving(at))
            assertEquals(2, PagerSkyPosition.left(at))
        }
    }

    @Test
    fun aJourneyOverSeveralCitiesGoesStraightToTheLast() {
        val at = position(2, 0.3f, settled = 3, target = 0)
        assertFalse(PagerSkyPosition.isBetween(at))
        assertEquals(0, PagerSkyPosition.left(at))
        assertTrue(PagerSkyPosition.arrivesByMoving(at))
    }

    @Test
    fun aPulledEdgeStaysOnItsPage() {
        assertEquals(0, PagerSkyPosition.left(position(0, -0.2f)))
        assertFalse(PagerSkyPosition.isBetween(position(0, -0.2f)))
        assertEquals(3, PagerSkyPosition.left(position(3, 0.2f)))
        assertFalse(PagerSkyPosition.isBetween(position(3, 0.2f)))
    }

    @Test
    fun aSceneIsKeptUntilItsForecastChanges() {
        val scenes = PageScenes()
        val rain = WeatherCondition.HEAVY_RAIN.toSceneState()
        assertNull(scenes.find(9, "morning", null))
        scenes.put(9, "morning", null, rain)
        val forecast = scenes.find(9, "morning", null)
        assertSame(rain, forecast)
        assertNull(scenes.find(9, "evening", null))
        assertNull(scenes.find(9, "morning", WeatherCondition.SNOW))
    }
}
