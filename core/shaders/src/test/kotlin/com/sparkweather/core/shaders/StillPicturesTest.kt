package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSceneState
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** The sky, sea and Moon that widgets are drawn with, without a GPU. */
class StillPicturesTest {
    private val day = WeatherSceneState(condition = WeatherCondition.CLEAR_DAY, solarElevationDeg = 48f, cloudCover = 0.25f, precipIntensity = 0f, windSpeed = 4f)
    private val night = WeatherSceneState(condition = WeatherCondition.CLEAR_NIGHT, solarElevationDeg = -40f, cloudCover = 0f, precipIntensity = 0f, windSpeed = 2f)

    private fun light(argb: Int) = 0.30f * (argb shr 16 and 255) + 0.59f * (argb shr 8 and 255) + 0.11f * (argb and 255)

    @Test
    fun aSkyIsClosedAndTheSameEveryTime() {
        for (scene in listOf(day, night)) {
            val sky = StillSky.paint(scene, StillSkyView(60, 40, 50))
            assertTrue(sky.all { it ushr 24 == 255 })
            assertArrayEquals(sky, StillSky.paint(scene, StillSkyView(60, 40, 50)))
        }
        assertFalse("another place has other stars", StillSky.paint(night, StillSkyView(60, 40, 50)).contentEquals(StillSky.paint(night, StillSkyView(60, 40, 50, seed = 9))))
    }

    @Test
    fun theGroundForTextHasNoStars() {
        val calm = IntArray(120 * 80)
        val sky = StillSky.paint(night, StillSkyView(120, 80, 100, hasDisc = false), calm)
        assertTrue(sky.maxOf(::light) > calm.maxOf(::light) + 60f)
    }

    @Test
    fun theSkyStaysDarkEnoughForWhiteText() {
        val grey = day.copy(condition = WeatherCondition.CLEAR_DAY, cloudCover = 1f)
        for (scene in listOf(day, grey)) {
            val sky = StillSky.paint(scene, StillSkyView(120, 80, 100, hasDisc = false, ceiling = 0.42f))
            assertTrue("${scene.condition}: ${sky.maxOf(::light)}", sky.maxOf(::light) < 165f)
        }
    }

    /** The launcher starts again after the last picture, and nobody may see where. */
    @Test
    fun theSeaEndsAsItBegan() {
        val sea = SeaSurface(1.4f, seed = 5, loopS = 8f)
        fun water(t: Float) = sea.apply { moveTo(t) }.sheets.flatMap { sheet -> (0 until 40).map { sheet.sample(sheet.height, it * 0.37f, it * 0.91f) } }
        val first = water(0f)
        water(1f).forEachIndexed { i, height -> assertEquals(first[i], height, 0.002f) }
        val half = water(0.5f)
        assertTrue("and moves between", first.indices.any { kotlin.math.abs(first[it] - half[it]) > 0.05f })
    }

    /** The significant height is four times the standard deviation of the surface: the forecast's own definition. */
    @Test
    fun wavesAreAsHighAsTheForecastSays() {
        for (metres in listOf(0.3f, 1.2f, 4f)) {
            val sea = SeaSurface(metres, seed = 11, loopS = 8f)
            var sum = 0.0
            var squares = 0.0
            var n = 0
            for (t in 0 until 4) {
                sea.moveTo(t / 4f)
                for (x in 0 until 60) for (z in 0 until 60) {
                    val height = sea.sheets.sumOf { it.sample(it.height, x * sea.peakM / 12f, z * sea.peakM / 12f).toDouble() }
                    sum += height
                    squares += height * height
                    n++
                }
            }
            val mean = sum / n
            assertEquals(metres.toDouble(), 4 * sqrt(squares / n - mean * mean), metres * 0.25)
        }
    }

    @Test
    fun theLitSideOfTheMoonFollowsItsPhase() {
        val side = 40
        fun half(phase: Float, isRight: Boolean) = StillMoon.paint(side, phase, 0f, hasHalo = false)
            .filterIndexed { i, _ -> (i % side >= side / 2) == isRight }.sumOf { if (it ushr 24 == 0) 0.0 else light(it).toDouble() }
        assertTrue("first quarter", half(0.25f, true) > 2 * half(0.25f, false))
        assertTrue("last quarter", half(0.75f, false) > 2 * half(0.75f, true))
    }

    @Test
    fun aThinCrescentThatStandsAloneShowsItsDarkSide() {
        fun dark(phase: Float, isAlone: Boolean) = StillMoon.paint(40, phase, 0f, hasHalo = false, isAlone).let { light(it[20 * 40 + 10]) }
        assertTrue(dark(0.06f, true) > dark(0.06f, false) + 8f)
        assertEquals("a full one is as it was", dark(0.5f, false), dark(0.5f, true), 0f)
    }
}
