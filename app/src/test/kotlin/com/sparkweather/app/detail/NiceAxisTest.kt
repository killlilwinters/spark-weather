package com.sparkweather.app.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class NiceAxisTest {
    @Test
    fun rainOver30DaysIsReadInQuartersOfAHundred() {
        val axis = niceAxis(0f, 69.3f, count = 3, minStep = 5f, quarters = true)
        check(axis, max = 75f, step = 25f)
    }

    @Test
    fun otherChartsKeepWholeSteps() {
        check(niceAxis(0f, 90f), max = 100f, step = 20f)
        check(niceAxis(0f, 69.3f, count = 3, minStep = 5f), max = 100f, step = 50f)
    }

    private fun check(axis: Axis, max: Float, step: Float) {
        assertEquals(0f, axis.min, 0.001f)
        assertEquals(max, axis.max, 0.001f)
        assertEquals(step, axis.step, 0.001f)
    }
}
