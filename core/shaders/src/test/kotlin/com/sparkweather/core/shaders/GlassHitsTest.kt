package com.sparkweather.core.shaders

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Rain and snow that come out of the picture as the screen turns to the ground, and reach the glass. */
class GlassHitsTest {
    private class Counted(override val towards: Float) : GlassHits {
        var rain = 0
        var snow = 0
        var isAllOnScreen = true
        var sizes = 0f

        override fun rain(x: Float, y: Float) {
            rain++
            if (x < 0f || x >= W || y < 0f || y >= H) isAllOnScreen = false
        }

        override fun snow(x: Float, y: Float, size: Float) {
            snow++
            sizes += size
            if (x < 0f || x >= W || y < 0f || y >= H || size < 0f || size > 1f) isAllOnScreen = false
        }
    }

    private class Air(val hits: GlassHits?) {
        val simulation = PrecipitationSimulation(WeatherCardBoundsRegistry())
        val batch = PixelQuadBatch()
        var frame = 0L

        fun frame(isSnow: Boolean = false, towards: Float = hits?.towards ?: 0f): FloatArray {
            frame++
            simulation.step(
                frameNanos = frame * 16_666_667L, precip = 0.8f, isSnow = isSnow, windSpeed = 0.4f,
                rightPageFrom = 2f, snowsOnLeft = isSnow, snowsOnRight = false,
                viewportW = W, viewportH = H, pixelSizePx = 5f, density = 2.75f, rootX = 0f, rootY = 0f,
                towards = towards, hits = hits
            )
            batch.begin(null)
            simulation.draw(batch)
            return batch.verts.copyOf(batch.quadCount * 8)
        }

        /** The tallest thing drawn in the last frame, in screen pixels. */
        fun tallest(cells: FloatArray): Float {
            var most = 0f
            for (q in 0 until cells.size / 8) {
                var top = Float.MAX_VALUE
                var bottom = -Float.MAX_VALUE
                for (v in 0 until 4) {
                    top = minOf(top, cells[q * 8 + v * 2 + 1])
                    bottom = maxOf(bottom, cells[q * 8 + v * 2 + 1])
                }
                most = maxOf(most, bottom - top)
            }
            return most
        }
    }

    @Test
    fun uprightNothingReachesTheGlassAndThePictureIsWhatItWas() {
        val before = Air(null)
        val counted = Counted(0f)
        val now = Air(counted)
        repeat(300) { assertArrayEquals(before.frame(), now.frame(), 0f) }
        assertEquals(0, counted.rain)
        repeat(300) { assertArrayEquals(before.frame(isSnow = true), now.frame(isSnow = true), 0f) }
        assertEquals(0, counted.snow)
    }

    @Test
    fun faceDownRainArrivesAllOverTheGlass() {
        val counted = Counted(1f)
        val air = Air(counted)
        var cells = FloatArray(0)
        repeat(300) { cells = air.frame() }
        // Five seconds of rain that takes about one to cross the picture
        assertTrue("${counted.rain}", counted.rain > 200)
        assertTrue(counted.isAllOnScreen)
        // Seen end on, every drop is a point
        assertTrue(cells.isNotEmpty())
        assertEquals(5f, air.tallest(cells), 0.01f)
    }

    @Test
    fun streaksGetShorterAsThePhoneTipsOver() {
        var before = Float.MAX_VALUE
        for (towards in listOf(0f, 0.5f, 0.8f, 0.95f, 1f)) {
            val air = Air(Counted(towards))
            var cells = FloatArray(0)
            repeat(120) { cells = air.frame() }
            val tallest = air.tallest(cells)
            assertTrue("$towards: $tallest after $before", tallest <= before)
            before = tallest
        }
    }

    @Test
    fun rainNeverJumpsAsThePhoneTipsOverAndBack() {
        val air = Air(Counted(0f))
        repeat(60) { air.frame() }
        var before = air.frame().size
        // Down in three seconds and up again
        for (i in 0 until 360) {
            val towards = 1f - abs(1f - i / 180f)
            val now = air.frame(towards = towards).size
            // Never many drops gone or come at once
            assertTrue("frame $i: $before, then $now", abs(now - before) < 8 * 40)
            assertTrue("frame $i: nothing in the air", now > 0)
            before = now
        }
    }

    @Test
    fun faceDownSnowArrivesInAllSizes() {
        val counted = Counted(1f)
        val air = Air(counted)
        repeat(1200) { air.frame(isSnow = true) }
        assertTrue("${counted.snow}", counted.snow > 30)
        assertTrue(counted.isAllOnScreen)
        val size = counted.sizes / counted.snow
        assertTrue("$size", size > 0.1f && size < 0.9f)
    }

    @Test
    fun farRainStopsFallingDownThePictureAndComesNearerInstead() {
        val flow = SkyFlow()
        for (i in 0..50) flow.advance(i * 0.04f, 0.5f, 0.8f)
        val down = flow.rainDown
        val snow = flow.snowDown
        assertEquals("upright nothing comes nearer", 0f, flow.rainNearer, 0f)
        for (i in 51..100) flow.advance(i * 0.04f, 0.5f, 0.8f, towards = 1f)
        assertEquals(down, flow.rainDown, 0f)
        assertEquals(snow, flow.snowDown, 0f)
        assertTrue(flow.rainNearer > 1f)
        val nearer = flow.rainNearer
        // Upright again it falls on from where it was
        for (i in 101..150) flow.advance(i * 0.04f, 0.5f, 0.8f)
        assertEquals(nearer, flow.rainNearer, 0f)
        assertTrue(flow.rainDown > down)
    }

    // ------------------------------------------------------------------ What becomes of a hit

    private fun down(z: Float) = ScreenGravity.Down().also {
        it.x = 0f
        it.y = kotlin.math.sqrt(1f - z * z)
        it.z = z
    }

    /** A second of frames in rain of [falls], with [arrivals] drops reaching the glass in each. */
    private fun GlassDrops.second(z: Float, falls: Float, arrivals: Int, from: Long) {
        val rng = FastRandom(11)
        for (i in 0 until 60) {
            frame(from + i * 16_666_667L, down(z), GLASS, 2.75f, falls)
            repeat(arrivals) { rain(rng.next() * W, rng.next() * H) }
            simulation.takeHits()
        }
    }

    private fun GlassDrops.dropCount() = simulation.live.count { it }

    @Test
    fun uprightAndTippedBackNoDropLands() {
        for (z in listOf(0f, 0.1f, -0.5f, -1f)) {
            val drops = GlassDrops(null)
            drops.second(z, falls = 1f, arrivals = 3, from = 1L)
            assertEquals("$z", 0f, drops.towards, 0f)
            assertEquals("$z", 0, drops.dropCount())
            assertTrue("$z", !drops.simulation.hasWater)
        }
    }

    @Test
    fun faceDownHeavyRainLeavesMoreDropsThanLight() {
        val light = GlassDrops(null).also { it.second(1f, falls = 0.1f, arrivals = 2, from = 1L) }
        val heavy = GlassDrops(null).also { it.second(1f, falls = 1f, arrivals = 2, from = 1L) }
        assertEquals(1f, light.towards, 0f)
        // Drops, not the beads of their splashes
        assertTrue("${light.simulation.fullDrops}", light.simulation.fullDrops in 1..3)
        assertTrue("${heavy.simulation.fullDrops}", heavy.simulation.fullDrops in 7..18)
    }

    @Test
    fun dropsLandByChanceAndNotLikeAClock() {
        val drops = GlassDrops(null)
        val rng = FastRandom(5)
        val landed = ArrayList<Int>()
        // Half a minute of steady rain, on a glass that is wiped so that it never fills
        for (i in 0 until 1_800) {
            drops.frame(1L + i * 16_666_667L, down(1f), GLASS, 2.75f, 0.5f)
            repeat(3) { drops.rain(rng.next() * W, rng.next() * H) }
            if (drops.simulation.hitCount > 0) landed += i
            if (i % 60 == 59) drops.simulation.clear()
        }
        val gaps = landed.zipWithNext { a, b -> (b - a).toDouble() }
        val mean = gaps.average()
        val spread = kotlin.math.sqrt(gaps.sumOf { (it - mean) * (it - mean) } / gaps.size)
        assertTrue("$mean", mean in 15.0..28.0)
        // Of a clock it is 0, of pure chance 1
        assertTrue("${spread / mean}", spread / mean > 0.6)
    }

    @Test
    fun onlyHeavyRainIsADownpour() {
        // Light rain is as it was, whatever a downpour does
        for (falls in listOf(0f, 0.22f, 0.5f)) assertEquals(0f, GlassDrops.downpourOf(falls), 0f)
        assertTrue(GlassDrops.downpourOf(0.85f) > 0.7f)
        assertEquals(1f, GlassDrops.downpourOf(1f), 0f)
    }

    @Test
    fun aDownpourPattersFasterThanSteadyRainAndStillNeverBuzzes() {
        fun feltPerSecond(falls: Float): Float {
            val drops = GlassDrops(null)
            val gate = DropTickGate()
            val rng = FastRandom(9)
            var felt = 0
            for (i in 0 until 3_600) {
                drops.frame(1L + i * 16_666_667L, down(0.9f), GLASS, 2.75f, falls)
                repeat(1) { drops.rain(rng.next() * W, rng.next() * H) }
                val sim = drops.simulation
                val most = (0 until sim.hitCount).maxOfOrNull { sim.hitStrength[it] } ?: continue
                if (gate.allows(i * 1_000L / 60, most, GlassDrops.downpourOf(falls))) felt++
            }
            return felt / 60f
        }
        val steady = feltPerSecond(0.5f)
        val heavy = feltPerSecond(1f)
        println("felt a second: light ${feltPerSecond(0.22f)}, steady $steady, downpour $heavy")
        assertTrue("$steady", steady in 1f..3f)
        assertTrue("$heavy", heavy in 4.5f..8f)
    }

    @Test
    fun rainComesInWavesThatNeverJumpAndEvenOut() {
        val gusts = Gusts(FastRandom(3))
        val dt = 1f / 60f
        val seen = List(60 * 600) { gusts.advance(dt) }
        assertTrue("${seen.average()}", seen.average() in 0.9..1.1)
        assertTrue(seen.min() < 0.6f && seen.max() > 1.4f)
        assertTrue(seen.zipWithNext { a, b -> abs(b - a) }.max() < 0.03f)
    }

    @Test
    fun aFullGlassTakesNoMoreDrops() {
        val drops = GlassDrops(null)
        var from = 1L
        // A level phone in a downpour for two minutes: nothing runs off
        repeat(120) {
            drops.second(1f, falls = 1f, arrivals = 3, from = from)
            from += 1_000_000_000L
            assertTrue("${drops.simulation.fullDrops}", drops.simulation.fullDrops <= 66)
        }
        assertTrue("${drops.simulation.fullDrops}", drops.simulation.fullDrops >= 15)
    }

    @Test
    fun aDryCityLeavesNoDropsWhateverArrives() {
        val drops = GlassDrops(null)
        drops.second(1f, falls = 0f, arrivals = 3, from = 1L)
        assertEquals(0, drops.dropCount())
    }

    @Test
    fun withoutASensorNothingLands() {
        val drops = GlassDrops(null)
        for (i in 0 until 60) {
            drops.frame(1L + i * 16_666_667L, null, GLASS, 2.75f, 1f)
            drops.rain(100f, 100f)
        }
        assertEquals(0f, drops.towards, 0f)
        assertTrue(!drops.simulation.hasWater)
    }

    @Test
    fun theFrameLoopEndsOnceItIsDryAndTheGlassIsToo() {
        val drops = GlassDrops(null)
        // A dry city asks for no second frame
        assertTrue(!drops.frame(1L, down(1f), GLASS, 2.75f, 0f))
        assertTrue(drops.frame(2L, down(1f), GLASS, 2.75f, 0.5f))
        var goesOn = true
        var frames = 0
        while (goesOn) {
            goesOn = drops.frame(2L + (frames + 1) * 16_666_667L, down(1f), GLASS, 2.75f, 0f)
            frames++
            assertTrue("still going after 10 s", frames < 600)
        }
        // Not at once after rain: what is in the air still arrives
        assertTrue("$frames", frames > 60)
        drops.rest()
        assertEquals(0f, drops.towards, 0f)
    }

    private companion object {
        const val W = 1080f
        const val H = 2160f
        val GLASS = IntSize(1080, 2160)
    }
}
