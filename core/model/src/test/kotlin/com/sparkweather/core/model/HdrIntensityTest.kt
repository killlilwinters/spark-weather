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
