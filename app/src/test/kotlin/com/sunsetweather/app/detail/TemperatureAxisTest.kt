package com.sunsetweather.app.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemperatureAxisTest {
    private fun assertAxis(min: Float, max: Float, step: Float, axis: Axis) {
        assertEquals("min", min, axis.min, 0.001f)
        assertEquals("max", max, axis.max, 0.001f)
        assertEquals("step", step, axis.step, 0.001f)
    }

    @Test
    fun matchesTheRecordedWinterForecast() {
        // The iPhone showed -9° to 12° for a forecast running from about -5.5° felt to 8°
        assertAxis(-9f, 12f, 3f, temperatureAxis(-5.5f, 8f, fahrenheit = false))
    }

    @Test
    fun matchesTheRecordedAveragesChart() {
        // The same forecast with a normal range reaching -14° was shown from -15° to 12°
        assertAxis(-15f, 12f, 3f, temperatureAxis(-14f, 8f, fahrenheit = false))
    }

    @Test
    fun aFewDegreesNeverFillTheChart() {
        val axis = temperatureAxis(0f, 2f, fahrenheit = false)
        assertAxis(-9f, 12f, 3f, axis)
    }

    @Test
    fun aWideRangeTakesACoarserStep() {
        val axis = temperatureAxis(-38f, 41f, fahrenheit = false)
        assertEquals(10f, axis.step, 0.001f)
        assertTrue(axis.min <= -39f && axis.max >= 44f)
    }

    @Test
    fun fahrenheitStepsInFives() {
        val axis = temperatureAxis(22f, 46f, fahrenheit = true)
        assertEquals(5f, axis.step, 0.001f)
        assertEquals(0f, axis.min % 5f, 0.001f)
        assertTrue(axis.min <= 20f && axis.max >= 51f)
        assertTrue((axis.max - axis.min) / axis.step >= 7f)
    }

    @Test
    fun holdsAnyRangeInFewEnoughIntervals() {
        for (fahrenheit in listOf(false, true)) {
            var low = -60
            while (low <= 40) {
                for (span in listOf(0, 1, 4, 11, 23, 37, 58, 90)) {
                    val high = low + span
                    val axis = temperatureAxis(low.toFloat(), high.toFloat(), fahrenheit)
                    val intervals = (axis.max - axis.min) / axis.step
                    assertTrue("$low..$high", axis.min < low && axis.max > high)
                    assertTrue("$low..$high has $intervals", intervals >= 7f && intervals <= 9f)
                    assertEquals("$low..$high ticks", intervals.toInt() + 1, axis.ticks { "" }.size)
                }
                low += 7
            }
        }
    }
}
