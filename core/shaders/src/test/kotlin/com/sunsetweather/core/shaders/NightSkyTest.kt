package com.sunsetweather.core.shaders

import com.sunsetweather.core.model.WeatherCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class NightSkyTest {
    private val clearNight = WeatherCondition.CLEAR_NIGHT.toSceneState()
    private val field = StarField(540, 1080)

    @Test
    fun onlyClearNightsAreFullyDark() {
        assertEquals(1f, nightClarity(clearNight), 0f)
        WeatherCondition.entries.filter { it != WeatherCondition.CLEAR_NIGHT }.forEach {
            assertEquals(it.name, 0f, nightClarity(it.toSceneState()), 0f)
        }
    }

    @Test
    fun clarityFollowsCloudAndSunWithoutSteps() {
        fun largestStep(values: List<Float>) = values.zipWithNext { a, b -> abs(a - b) }.max()
        val byCloud = (0..100).map { nightClarity(clearNight.copy(cloudCover = it / 100f)) }
        val bySun = (-200..0).map { nightClarity(clearNight.copy(solarElevationDeg = it / 10f)) }
        assertTrue(largestStep(byCloud) < 0.05f)
        assertTrue(largestStep(bySun) < 0.05f)
        assertEquals(byCloud.sortedDescending(), byCloud)
        assertEquals(bySun.sortedDescending(), bySun)
    }

    @Test
    fun starsShowNoTileGrid() {
        val lit = field.map.indices.filter { (field.map[it] shr 16) and 0xFF > 0 }
        assertTrue(lit.size > 600)
        // With a grid of any size, some columns modulo that size would stay empty or crowded
        for (tile in 16..64) {
            val perColumn = IntArray(tile)
            lit.forEach { perColumn[(it % 540) % tile]++ }
            val mean = lit.size / tile.toFloat()
            assertTrue("tile $tile", perColumn.max() < mean * 2.6f && perColumn.min() > mean * 0.1f)
        }
    }

    @Test
    fun starsFallAtTheirAverageRateAndNeverOnABeat() {
        val events = NightSkyEvents(Random(7))
        val falls = ArrayList<Float>()
        var wasLit = false
        var flareTime = 0
        val steps = 24 * 3600 * 10
        for (i in 0 until steps) {
            events.advance(i / 24f, field, isStill = false)
            val lit = events.fallingStar.light > 0f
            if (lit && !wasLit) falls += i / 24f
            wasLit = lit
            if (events.flares.any { it.light > 0.05f }) flareTime++
        }
        val gaps = falls.zipWithNext { a, b -> b - a }
        assertEquals(FALLING_STAR_MEAN_INTERVAL_S, gaps.average().toFloat(), 6f)
        assertTrue(gaps.min() >= 8f && gaps.max() > 120f)
        // Most of the time no star flares
        assertTrue(flareTime / steps.toFloat() in 0.08f..0.35f)
    }

    @Test
    fun reducedMotionHasNoFlaresOrFallingStars() {
        val events = NightSkyEvents(Random(7))
        for (i in 0 until 24 * 600) {
            events.advance(i / 24f, field, isStill = i > 24 * 300)
            if (i > 24 * 300) {
                assertEquals(0f, events.fallingStar.light, 0f)
                assertTrue(events.flares.all { it.light == 0f })
            }
        }
    }
}
