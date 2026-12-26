package com.sparkweather.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class HdrIntensityTest {
    @Test
    fun theLookOfTheDefaultCanBeFoundAgain() {
        assertEquals(1f, HdrIntensity.DEFAULT, 0f)
        for (near in listOf(0.32f, 1f / 3f, 0.345f)) assertEquals(1f, HdrIntensity.atPosition(near), 0f)
        assertEquals(100, HdrIntensity.percent(HdrIntensity.DEFAULT))
    }

    @Test
    fun theSliderEndsWhereTheFaintestLightTakesAllTheDisplayHas() {
        assertEquals(1.3f, HdrIntensity.end(2.25f, 2f), 0f)
        // Exactly on a step is that step
        for (highest in listOf(2.1f, 2.3f, 2.5f, 3f, 3.9f)) assertEquals(highest - 1f, HdrIntensity.end(highest, 2f), 1e-5f)
        // Neither the default nor the design's own limit is lost
        for (highest in listOf(1.06f, 1.5f, 2f)) assertEquals(HdrIntensity.DEFAULT, HdrIntensity.end(highest, 2f), 0f)
        for (highest in listOf(4f, 5f, 8f)) assertEquals(HdrIntensity.MOST, HdrIntensity.end(highest, 2f), 0f)
        for (unknown in listOf(null, Float.NaN, Float.POSITIVE_INFINITY, 1f, 0f, -1f)) {
            assertEquals(HdrIntensity.MOST, HdrIntensity.end(unknown, 2f), 0f)
        }
    }

    @Test
    fun aShorterSliderReachesEveryStepOfItsOwn() {
        for (tenths in 10..30) {
            val end = tenths / 10f
            for (i in 0..tenths) {
                val step = i / 10f
                assertEquals(step, HdrIntensity.atPosition(HdrIntensity.position(step, end), end), 0f)
            }
            // What was stored for a longer one stands at its end
            assertEquals(1f, HdrIntensity.position(HdrIntensity.MOST, end), 0f)
            assertEquals(end, HdrIntensity.atPosition(1f, end), 0f)
        }
    }

    @Test
    fun everyStepSurvivesTheSlider() {
        for (i in 0..30) {
            val step = i / 10f
            assertEquals(step, HdrIntensity.atPosition(HdrIntensity.position(step)), 0f)
        }
        assertEquals(0f, HdrIntensity.atPosition(-1f), 0f)
        assertEquals(HdrIntensity.MOST, HdrIntensity.atPosition(2f), 0f)
        assertEquals(HdrIntensity.DEFAULT, HdrIntensity.clean(Float.NaN), 0f)
    }
}
