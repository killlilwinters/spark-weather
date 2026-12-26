package com.sparkweather.app

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PageScrubTest {
    private val steps = ScrubSteps()
    private fun move(x: Float, last: Int = 5) = steps.move(x, step = 10f, last = last)

    @Test
    fun `the finger goes from city to city in both directions`() {
        steps.start(100f, page = 2)
        assertEquals(2, move(109f))
        assertEquals(3, move(110f))
        assertEquals(5, move(131f))
        assertEquals(4, move(119f))
        assertEquals(1, move(90f))
    }

    @Test
    fun `a finger that trembles where the city changed stays with it`() {
        steps.start(0f, page = 0)
        assertEquals(1, move(10f))
        repeat(5) {
            assertEquals(1, move(8f))
            assertEquals(1, move(12f))
        }
    }

    @Test
    fun `past the ends turning back counts at once`() {
        steps.start(0f, page = 4)
        assertEquals(5, move(300f))
        assertEquals(4, move(290f))
        assertEquals(0, move(-500f))
        assertEquals(1, move(-490f))
    }

    @Test
    fun `a single city stays`() {
        steps.start(0f, page = 0)
        assertEquals(0, move(80f, last = 0))
        assertEquals(0, move(-80f, last = 0))
    }

    @Test
    fun `the pages arrive exactly, never overshoot and take about as long at any frame rate`() {
        for (rate in listOf(60, 120)) {
            val glide = PageGlide()
            var at = 0f
            var frames = 0
            while (at != 1f) {
                val before = at
                at += glide.advance(1f - at, 1f / rate)
                if (abs(at - 1f) < 1e-6f) at = 1f
                assertTrue(at in before..1f)
                frames++
            }
            assertTrue("$rate: ${frames / rate.toFloat()}", frames / rate.toFloat() in 0.3f..0.7f)
        }
    }

    @Test
    fun `a new goal on the way keeps the speed`() {
        val glide = PageGlide()
        var at = 0f
        var last = 0f
        repeat(6) {
            last = glide.advance(1f - at, 1f / 60f)
            at += last
        }
        assertTrue(glide.advance(2f - at, 1f / 60f) > last * 0.9f)
    }
}
