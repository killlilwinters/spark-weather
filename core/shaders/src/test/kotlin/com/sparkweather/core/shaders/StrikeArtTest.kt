package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherCondition
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StrikeArtTest {
    private val width = 216
    private val height = 432
    private val scene = SkyFrame().apply { set(WeatherCondition.THUNDERSTORM.toSceneState()) }
    private val clouds = CloudField(width / height.toFloat(), 2f, scene.cloudCover, scene.discX, scene.discY, scene.discLight, scene.storm)

    private fun art(kind: StrikeKind, seed: Int) = StrikeArt.make(StormSchedule(Random(seed)).plan(kind, 0f), width, height, clouds, 1f)

    @Test
    fun aBoltIsAChannelOnTheCellsAndOneMapOfLight() {
        for (seed in 1..8) {
            val bolt = art(StrikeKind.BOLT, seed)
            assertEquals(width * height, bolt.bolt!!.size)
            assertEquals(1, bolt.lights.size)
            assertEquals(bolt.columns * bolt.rows, bolt.lights[0].size)
            assertTrue(bolt.lights[0].maxOf { it shr 16 and 0xFF } > 120)
            // For glass: the part in the open, from top to bottom
            val path = bolt.path!!
            assertTrue(path.size >= 20)
            for (i in path.indices step 2) assertTrue(path[i] in 0f..1f && path[i + 1] in 0f..1f)
            for (i in 3 until path.size step 2) assertTrue(path[i] >= path[i - 2])
        }
    }

    @Test
    fun theLeadersLightReachesFurtherDownAsItGrows() {
        val bolt = art(StrikeKind.BOLT, 3)
        var last = 0f
        for (i in 0..20) {
            val depth = bolt.leaderDepth(i / 20f)
            assertTrue(depth >= last)
            last = depth
        }
        assertTrue(bolt.leaderDepth(0f) < 0.3f)
        assertTrue(bolt.leaderDepth(1f) >= 0.95f)
    }

    @Test
    fun aFlashInTheCloudHasNoChannelAndLightsAnotherStretchWithEachPulse() {
        var crawled = false
        for (seed in 1..30) {
            val flash = art(StrikeKind.CLOUD_FLASH, seed)
            assertNull(flash.bolt)
            assertNull(flash.path)
            assertEquals(flash.plan.timeline.pulses, flash.lights.size)
            if (flash.lights.size > 1 && !flash.lights[0].contentEquals(flash.lights[1])) crawled = true
            for (light in flash.lights) assertTrue(light.all { it shr 8 and 0xFF == 0 })
        }
        assertTrue(crawled)
    }

    @Test
    fun theCloudBehindTheHeaderNeverTakesSoMuchLightThatWhiteFiguresAreLost() {
        val box = KeepClear.HEADER
        // The strongest there is, right behind the figures
        val plan = StrikePlan(StrikeKind.CLOUD_FLASH, 9, 0f, energy = 1f, depth = 0.03f, x = 0.5f, y = 0.33f, reach = 0.3f, timeline = StrikeTimeline.cloudFlash(Random(1)))
        val guarded = StrikeArt.make(plan, width, height, clouds, 1f)
        val free = StrikeArt.make(plan, width, height, clouds, 1f, keepClear = null)
        var held = false
        for (row in 0 until guarded.rows) for (column in 0 until guarded.columns) {
            val u = (column + 0.5f) / guarded.columns
            val v = (row + 0.5f) / guarded.rows
            val at = row * guarded.columns + column
            val light = (guarded.lights[0][at] shr 16 and 0xFF) / 255f
            val before = (free.lights[0][at] shr 16 and 0xFF) / 255f
            assertTrue(light <= before)
            val du = (u - (box.left + box.right) / 2f) / ((box.right - box.left) / 2f)
            val dv = (v - (box.top + box.bottom) / 2f) / ((box.bottom - box.top) / 2f)
            if (du * du + dv * dv < 0.1f) {
                // Square roots are stored. Right behind the figures:
                assertTrue("$light at $u $v", light * light <= 0.52f)
                if (before * before > 0.7f) held = true
            } else if (du * du + dv * dv > 9f) {
                assertEquals(before, light, 0f)
            }
            // Faint light is left alone everywhere
            if (before * before < 0.2f) assertEquals(before, light, 0f)
        }
        assertTrue(held)
        assertFalse(guarded.lights[0].contentEquals(free.lights[0]))
        assertNotNull(guarded.plan)
    }
}
