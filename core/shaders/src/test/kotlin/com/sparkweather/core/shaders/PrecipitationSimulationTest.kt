package com.sparkweather.core.shaders

import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rain and snow while the weather changes under a finger: whatever is drawn keeps falling. */
class PrecipitationSimulationTest {
    private val simulation = PrecipitationSimulation(WeatherCardBoundsRegistry())
    private val batch = PixelQuadBatch()
    private var frame = 0L
    private var before = FloatArray(0)

    /** One frame. Returns how many cells were drawn, and checks that they are not where they were. */
    private fun frame(precip: Float, isSnow: Boolean = false): Int {
        frame++
        simulation.step(
            frameNanos = frame * 16_666_667L, precip = precip, isSnow = isSnow, windSpeed = 0.5f,
            rightPageFrom = 2f, snowsOnLeft = isSnow, snowsOnRight = false,
            viewportW = 1080f, viewportH = 2160f, pixelSizePx = 4f, density = 2.75f, rootX = 0f, rootY = 0f
        )
        batch.begin(null)
        simulation.draw(batch)
        val now = batch.verts.copyOf(batch.quadCount * 8)
        if (now.isNotEmpty()) assertFalse("frame $frame: what is drawn stands still", now.contentEquals(before))
        before = now
        return batch.quadCount
    }

    private fun untilAsleep(isSnow: Boolean): Int {
        var frames = 0
        while (simulation.isActive) {
            frame(0f, isSnow)
            assertTrue("still awake after $frames dry frames", ++frames < 600)
        }
        return frames
    }

    @Test
    fun rainKeepsFallingWhileAFingerHoldsTheWeatherHalfWay() {
        repeat(120) { frame(0.9f) }
        var drawn = 0
        // Thinning out, held, and coming back
        for (i in 0 until 90) drawn += frame(0.9f - 0.6f * i / 90f)
        repeat(180) { drawn += frame(0.3f) }
        for (i in 0 until 90) drawn += frame(0.3f + 0.6f * i / 90f)
        assertTrue("$drawn", drawn > 360 * 20)
    }

    @Test
    fun theLastDropsReachTheGroundAndNothingStaysBehind() {
        repeat(120) { frame(0.9f) }
        // Longer than any drop falls, shorter than it could hang about
        val frames = untilAsleep(isSnow = false)
        assertTrue("$frames", frames in 10..120)
        assertEquals(0, frame(0f))
        // Turning back before the page changes: it rains again
        simulation.wake()
        var drawn = 0
        repeat(120) { drawn += frame(0.9f) }
        assertTrue(simulation.isActive && drawn > 1000)
    }

    @Test
    fun rainThatDipsUnderTheThresholdAndReturnsNeverStops() {
        repeat(120) { frame(0.9f) }
        // Dry for a moment only, as when a finger turns round right where the rain ends
        repeat(8) { frame(0.04f) }
        assertTrue(simulation.isActive)
        var drawn = 0
        repeat(120) { drawn += frame(0.5f) }
        assertTrue(simulation.isActive && drawn > 1000)
    }

    @Test
    fun rainTurnsToSnowWithoutLeavingDropsInTheAir() {
        repeat(120) { frame(0.9f) }
        for (i in 0 until 60) frame(0.9f * (1f - i / 60f))
        repeat(60) { frame(0f) }
        var flakes = 0
        for (i in 0 until 60) flakes += frame(0.78f * i / 60f, isSnow = true)
        repeat(120) { flakes += frame(0.78f, isSnow = true) }
        assertTrue("$flakes", flakes > 2000)
        val frames = untilAsleep(isSnow = true)
        assertTrue("$frames", frames < 400)
        assertEquals(0, frame(0f, isSnow = true))
    }

    /** Every streak of upright rain is one straight column of cells, however strong the wind. */
    @Test
    fun uprightRainFallsStraightDown() {
        val sim = PrecipitationSimulation(WeatherCardBoundsRegistry())
        for (f in 1..300) {
            sim.step(
                frameNanos = f * 16_666_667L, precip = 1f, isSnow = false, windSpeed = 1.5f,
                rightPageFrom = 2f, snowsOnLeft = false, snowsOnRight = false,
                viewportW = 1080f, viewportH = 2160f, pixelSizePx = 4f, density = 2.75f, rootX = 0f, rootY = 0f
            )
        }
        fun columns(): Set<Float> {
            batch.begin(null)
            sim.draw(batch)
            return (0 until batch.quadCount).map { batch.verts[it * 8] }.toSet()
        }
        val before = columns()
        sim.step(
            frameNanos = 301 * 16_666_667L, precip = 1f, isSnow = false, windSpeed = 1.5f,
            rightPageFrom = 2f, snowsOnLeft = false, snowsOnRight = false,
            viewportW = 1080f, viewportH = 2160f, pixelSizePx = 4f, density = 2.75f, rootX = 0f, rootY = 0f
        )
        val after = columns()
        assertTrue(before.size > 20)
        // Only a drop that has just come in is in a new column
        assertTrue("${(after - before).size} of ${after.size}", (after - before).size <= after.size / 10)
    }

    /** Cells drawn over ten seconds in each ninth of the screen, row by row, for a phone at [degrees]. */
    private fun spread(degrees: Float, isSnow: Boolean): FloatArray {
        val a = Math.toRadians(degrees.toDouble()).toFloat()
        val sim = PrecipitationSimulation(WeatherCardBoundsRegistry())
        val lit = FloatArray(9)
        for (f in 1..1200) {
            sim.step(
                frameNanos = f * 16_666_667L, precip = 0.8f, isSnow = isSnow, windSpeed = 0.5f,
                rightPageFrom = 2f, snowsOnLeft = isSnow, snowsOnRight = false,
                viewportW = 1080f, viewportH = 2160f, pixelSizePx = 4f, density = 2.75f, rootX = 0f, rootY = 0f,
                rainLeanX = sin(a), rainLeanY = cos(a), snowLeanX = sin(a), snowLeanY = cos(a)
            )
            if (f < 600) continue
            batch.begin(null)
            sim.draw(batch)
            for (q in 0 until batch.quadCount) {
                val x = batch.verts[q * 8]
                val y = batch.verts[q * 8 + 1]
                val area = (batch.verts[q * 8 + 6] - x) * (batch.verts[q * 8 + 7] - y)
                val col = (x / 360f).toInt().coerceIn(0, 2)
                val row = (y / 720f).toInt().coerceIn(0, 2)
                lit[row * 3 + col] += area
            }
        }
        return lit
    }

    @Test
    fun leaningRainAndSnowFillTheScreenAsEvenlyAndAsDenselyAsUpright() {
        for (isSnow in listOf(false, true)) {
            val upright = spread(0f, isSnow).average()
            for (degrees in listOf(-60f, -30f, -5f, 5f, 30f, 60f)) {
                val lit = spread(degrees, isSnow)
                val text = "snow $isSnow, $degrees: ${lit.joinToString { "%.2f".format(it / upright) }}"
                // As many drops, but the streak of a slower drop is shorter
                assertTrue(text, lit.average() / upright in 0.65..1.2)
                assertTrue(text, lit.all { it / lit.average() in 0.65..1.4 })
            }
        }
    }
}
