package com.sparkweather.core.shaders

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudScatterTest {
    private val rows = CloudScatter.ROWS
    private val columns = CloudScatter.columns(0.5f)

    private fun map(thickness: FloatArray, energy: Float = 1f, haze: Float = 0f, sources: LightSources.() -> Unit): IntArray =
        IntArray(columns * rows).also {
            CloudScatter.map(thickness, columns, rows, 0.5f, LightSources(64).apply(sources), energy, haze, it)
        }

    private fun cloud(of: IntArray, u: Float, v: Float) = of[(v * rows).toInt() * columns + (u * columns).toInt()] shr 16 and 0xFF
    private fun air(of: IntArray, u: Float, v: Float) = of[(v * rows).toInt() * columns + (u * columns).toInt()] shr 8 and 0xFF
    private fun even(thickness: Float) = FloatArray(columns * rows) { thickness }

    @Test
    fun dropletsScatterForwardsAndLoseNothing() {
        for (g in listOf(CloudScatter.G, CloudScatter.G / 2f, CloudScatter.G / 8f)) {
            assertTrue(CloudScatter.phase(g, 1f) > CloudScatter.phase(g, 0f))
            assertTrue(CloudScatter.phase(g, 0f) > CloudScatter.phase(g, -1f))
            // Over all directions the shares add up to one
            var sum = 0.0
            val steps = 20000
            for (i in 0 until steps) {
                val angle = (i + 0.5) / steps * PI
                sum += CloudScatter.phase(g, kotlin.math.cos(angle).toFloat()) * 2.0 * PI * sin(angle) * PI / steps
            }
            assertEquals(1.0, sum, 0.01)
        }
        assertTrue(CloudScatter.phase(CloudScatter.G, 1f) > 50f * CloudScatter.phase(CloudScatter.G, -1f))
    }

    @Test
    fun aChannelInFrontLightsTheCloudLessWithDistance() {
        val light = map(even(0.8f)) { for (i in 0..20) add(0.25f, 0.3f + i * 0.02f, 0.02f, -0.05f) }
        val near = cloud(light, 0.56f, 0.5f)
        val further = cloud(light, 0.74f, 0.5f)
        val far = cloud(light, 0.94f, 0.5f)
        assertTrue("$near $further $far", near > further && further > far && far >= 0)
        assertTrue(near > 60)
        for (cell in light) assertEquals(0xFF, cell ushr 24)
    }

    @Test
    fun aBillowInTheWayCastsAShadow() {
        val flat = even(0.4f)
        val billow = even(0.4f).also { for (row in 0 until rows) for (column in columns * 6 / 10 until columns * 7 / 10) it[row * columns + column] = 1.6f }
        val sources: LightSources.() -> Unit = { for (i in 0..20) add(0.2f, 0.3f + i * 0.02f, 0.02f, -0.03f) }
        assertTrue(cloud(map(billow, sources = sources), 0.9f, 0.5f) < cloud(map(flat, sources = sources), 0.9f, 0.5f))
    }

    @Test
    fun aSlopeThatFacesTheChannelIsBrighterThanOneThatFacesAway() {
        // A ridge to the right of the channel: its near side is lit, its far side is not
        val ridge = FloatArray(columns * rows) { 0.3f + 1.2f * kotlin.math.exp(-((it % columns + 0.5f) / columns - 0.7f).let { d -> d * d } / 0.006f) }
        val light = map(ridge) { for (i in 0..20) add(0.15f, 0.3f + i * 0.02f, 0.02f, -0.04f) }
        assertTrue("${cloud(light, 0.62f, 0.5f)} ${cloud(light, 0.79f, 0.5f)}", cloud(light, 0.62f, 0.5f) > cloud(light, 0.79f, 0.5f))
    }

    @Test
    fun aDischargeBehindTheFaceShinesThroughThinCloudAndIsHiddenByThick() {
        val sources: LightSources.() -> Unit = { for (i in 0..10) add(0.2f + i * 0.01f, 0.4f, 0.0015f, 0.06f) }
        // Beside it: straight in front of a discharge even thick cloud is bright
        val thin = cloud(map(even(0.25f), sources = sources), 0.9f, 0.4f)
        val thick = cloud(map(even(1.8f), sources = sources), 0.9f, 0.4f)
        assertTrue("$thin $thick", thin > thick && thin > 40 && thin < 255)
    }

    @Test
    fun deeperAndWeakerDischargesAreFainter() {
        fun peak(depth: Float, energy: Float) = map(even(0.6f), energy) { for (i in 0..10) add(0.2f + i * 0.01f, 0.4f, 0.000004f, depth) }
            .maxOf { it shr 16 and 0xFF }
        assertTrue("${peak(0.04f, 1f)} ${peak(0.2f, 1f)} ${peak(0.06f, 0.3f)}", peak(0.04f, 1f) > peak(0.2f, 1f))
        assertTrue(peak(0.06f, 1f) > peak(0.06f, 0.3f))
        assertTrue(peak(0.2f, 0.3f) > 0)
    }

    @Test
    fun onlyAChannelInTheOpenMakesTheAirGlowAndOnlyRightAroundIt() {
        val inFront = map(even(0.5f), haze = 1f) { for (i in 0..20) add(0.25f, 0.3f + i * 0.02f, 0.02f, -0.05f) }
        assertTrue(air(inFront, 0.5f, 0.5f) > air(inFront, 0.62f, 0.5f))
        assertTrue(air(inFront, 0.9f, 0.5f) <= 2)
        val dry = map(even(0.5f), haze = 0f) { for (i in 0..20) add(0.25f, 0.3f + i * 0.02f, 0.02f, -0.05f) }
        assertEquals(0, air(dry, 0.5f, 0.5f))
        val inside = map(even(0.5f), haze = 1f) { for (i in 0..20) add(0.25f, 0.3f + i * 0.02f, 0.02f, 0.05f) }
        assertEquals(0, air(inside, 0.5f, 0.5f))
    }

    @Test
    fun stepsOfAChannelThatShareATexelBecomeOneSource() {
        val bolt = StepLeader.grow(3, 0.5f)
        val sources = LightSources.of(bolt) { -0.05f }
        assertTrue(sources.size in 20 until bolt.size)
        var before = 0f
        for (i in 1 until bolt.size) {
            val from = bolt.parent[i]
            val mx = (bolt.x[i] + bolt.x[from]) / 2f
            val my = (bolt.y[i] + bolt.y[from]) / 2f
            if (my > -0.3f && my < 1.3f && mx > -0.3f && mx < 0.8f) before += bolt.level[i] * kotlin.math.hypot(bolt.x[i] - bolt.x[from], bolt.y[i] - bolt.y[from])
        }
        var after = 0f
        for (s in 0 until sources.size) after += sources.power[s]
        assertEquals(before, after, before * 0.01f)
    }

    @Test
    fun theCloudsAreTheSameEachTimeAndHaveShape() {
        val scene = SkyFrame().apply { set(com.sparkweather.core.model.WeatherCondition.THUNDERSTORM.toSceneState()) }
        fun field() = CloudField(0.5f, 3.2f, scene.cloudCover, scene.discX, scene.discY, scene.discLight, scene.storm)
        val a = CloudScatter.thicknessGrid(field(), columns)
        val b = CloudScatter.thicknessGrid(field(), columns)
        assertTrue(a.contentEquals(b))
        assertTrue(a.all { it >= 0f && it < 4f })
        assertTrue(a.max() - a.min() > 0.3f)
    }
}
