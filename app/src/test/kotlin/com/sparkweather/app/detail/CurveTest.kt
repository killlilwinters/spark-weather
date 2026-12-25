package com.sparkweather.app.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CurveTest {
    private val values = floatArrayOf(0f, 0f, 1f, 8f, 9f, 9f, 2f, 3f)

    @Test
    fun passesThroughEveryPoint() {
        for (i in values.indices) assertEquals(values[i], curveAt(values, i.toFloat()), 1e-4f)
    }

    @Test
    fun neverLeavesTheValuesItJoins() {
        for (step in 0..700) {
            val at = step / 100f
            val from = values[at.toInt()]
            val to = values[minOf(at.toInt() + 1, values.lastIndex)]
            val value = curveAt(values, at)
            assertTrue("$value at $at", value in minOf(from, to) - 1e-4f..maxOf(from, to) + 1e-4f)
        }
    }

    @Test
    fun straightWhenAskedAndEmptyWhereThereIsNothing() {
        assertEquals(4.5f, curveAt(values, 2.5f, smooth = false), 1e-4f)
        val gap = floatArrayOf(1f, Float.NaN, 3f)
        assertTrue(curveAt(gap, 1.5f).isNaN())
        assertEquals(1f, curveAt(gap, 0.5f), 0f)
    }

    @Test
    fun crossingsFindBothTwilights() {
        assertEquals(listOf(0.5f, 2.5f), crossings(floatArrayOf(-12f, 0f, 0f, -12f), -6f))
        assertEquals(emptyList<Float>(), crossings(floatArrayOf(3f, 4f, 5f), -6f))
    }
}
