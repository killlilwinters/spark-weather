package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MapWeatherEffectsTest {
    private val now = 1_798_200_000.0

    private fun clockAt(epochSec: Double) = SnowClock().apply { moveTo(epochSec) }

    /** Spot as x + 6 y and brightness of every flake in a square of blocks. */
    private fun flakes(clock: SnowClock, blocks: Int = 24): List<Pair<Int, Float>> {
        val out = FloatArray(3)
        return buildList {
            for (by in -blocks / 2 until blocks / 2) for (bx in -blocks / 2 until blocks / 2) for (slot in 0 until MapSnow.SLOTS) {
                MapSnow.flake(bx, by, slot, clock, out)
                add(out[0].toInt() + out[1].toInt() * MapSnow.BLOCK to out[2])
            }
        }
    }

    @Test
    fun theShuffleIsExactSoShaderAndCardAgree() {
        // Whole numbers all the way, and every one of 0..288 comes out once
        val seen = (0..288).map { MapSnow.shuffle(it.toFloat()) }
        assertEquals((0..288).map { it.toFloat() }, seen.sorted())
        // The largest number it is ever given still squares without rounding
        assertEquals(((34L * 577 + 1) * 577 % 289).toFloat(), MapSnow.shuffle(577f), 0f)
        assertEquals(3f, MapSnow.wrap(292f, 289f), 0f)
        assertEquals(0f, MapSnow.wrap(289f, 289f), 0f)
    }

    @Test
    fun flakesKeepToTheirBlockAndNeverTouchTheNext() {
        val out = FloatArray(3)
        for (t in 0..400) {
            val clock = clockAt(now + t * 0.37)
            for (b in -40..40) for (slot in 0 until MapSnow.SLOTS) {
                MapSnow.flake(b, 3 * b - 7, slot, clock, out)
                assertTrue(out[0] in 0f..(MapSnow.SPOTS - 1f) && out[0] % 1f == 0f)
                assertTrue(out[1] in 0f..(MapSnow.SPOTS - 1f) && out[1] % 1f == 0f)
                assertTrue(out[2] in 0f..1f)
            }
        }
    }

    @Test
    fun thePatternRepeatsSoAWrappedAnchorLosesNothing() {
        val clock = clockAt(now)
        val a = FloatArray(3)
        val b = FloatArray(3)
        for (x in -5..5) for (slot in 0 until MapSnow.SLOTS) {
            MapSnow.flake(x, 2 * x, slot, clock, a)
            MapSnow.flake(x + MapSnow.WRAP, 2 * x - 3 * MapSnow.WRAP, slot, clock, b)
            assertEquals(a.toList(), b.toList())
        }
        assertEquals(MapSnow.BLOCK * MapSnow.WRAP, MAP_ANCHOR_WRAP)
    }

    @Test
    fun aFlakeOnlyChangesPlaceWhileItIsDark() {
        var moves = 0
        var before = flakes(clockAt(now))
        for (t in 1..600) {
            val after = flakes(clockAt(now + t * 0.05))
            for (i in before.indices) {
                if (before[i].first != after[i].first) {
                    moves++
                    assertEquals(0f, before[i].second, 0f)
                    assertEquals("not yet a tone", 0, MapSnow.tone(after[i].second, 1f))
                }
            }
            before = after
        }
        assertTrue("flakes do move to other cells", moves > 1000)
    }

    @Test
    fun flakesFadeInStepsNeverBlinkAndNeverInUnison() {
        var before = flakes(clockAt(now)).map { MapSnow.tone(it.second, 1f) }
        for (t in 1..400) {
            val after = flakes(clockAt(now + t * 0.09)).map { MapSnow.tone(it.second, 1f) }
            var changed = 0
            for (i in before.indices) {
                assertTrue("one tone at a time", abs(before[i] - after[i]) <= 1)
                if (before[i] != after[i]) changed++
            }
            assertTrue("$changed of ${before.size} change at once", changed < before.size / 4)
            before = after
        }
    }

    @Test
    fun aboutOneFlakeShowsInEveryBlockAsBefore() {
        val blocks = 24 * 24
        for (t in 0..60) {
            val light = flakes(clockAt(now + t * 1.7)).sumOf { MapSnow.tone(it.second, 1f).toDouble() / MapSnow.TONES }
            assertTrue("${light / blocks} per block", light / blocks in 0.95..1.45)
        }
    }

    @Test
    fun stoppedEveryBlockShowsOneFlakeAndKeepsIt() {
        val still = flakes(SnowClock())
        assertEquals(24 * 24, still.count { it.second == 1f })
        assertEquals(24 * 24, still.count { it.second == 0f })
        val stopped = clockAt(now).apply { stop() }
        assertEquals(still, flakes(stopped))
    }

    @Test
    fun theClockNeverRunsOutOfNumbers() {
        // Far in the future the lives still wrap to what the shuffle takes
        val clock = clockAt(4e9)
        clock.life.forEach { assertTrue(it in 0f..288f && it % 1f == 0f) }
        clock.age.forEach { assertTrue(it >= 0f && it < 1f) }
        // And a life later the flake is in the same part of its life
        val later = clockAt(4e9 + MapSnow.LIFETIMES_SEC[2])
        assertEquals(clock.age[2], later.age[2], 1e-3f)
        assertEquals((clock.life[2] + 1f) % 289f, later.life[2], 0f)
    }

    @Test
    fun flakesComeWithTheSnowInStepsInsteadOfPopping() {
        assertEquals(0f, MapSnow.presence(1f, 0f), 0f)
        assertEquals(0f, MapSnow.presence(0f, 1f), 0f)
        assertEquals(1f, MapSnow.presence(1f, 1f), 0f)
        assertEquals("rain keeps no flakes", 0, MapSnow.tone(1f, MapSnow.presence(1f, MapSnow.SHARE_FROM)))
        var last = 0
        for (i in 0..200) {
            val tone = MapSnow.tone(1f, MapSnow.presence(i / 200f, 0.3f + 0.7f * i / 200f))
            assertTrue(tone - last in 0..1)
            last = tone
        }
        assertEquals(MapSnow.TONES, last)
    }

    @Test
    fun lightningOnlyLightsPrecipitationAndThickMoreThanThin() {
        for (order in listOf(0f, 0.5f, 0.98f)) {
            assertEquals("bare ground stays dark", 0, MapFlash.tone(1f, 0f, order))
            assertEquals("no light, no tone", 0, MapFlash.tone(0f, 1f, order))
        }
        assertEquals(MapFlash.TONES, MapFlash.tone(3f, 1f, 0f))
        assertTrue(MapFlash.scatter(0.05f) < MapFlash.scatter(0.4f))
        assertEquals(1f, MapFlash.scatter(0.9f), 0f)
        assertEquals(MapFlash.THIN_CLOUD, MapFlash.scatter(0f), 0f)
        var last = 0
        for (i in 0..100) {
            val tone = MapFlash.tone(i / 100f, 1f, 0.4f)
            assertTrue(tone >= last)
            last = tone
        }
    }

    @Test
    fun aFlashIsBrightestInTheMiddleAndEndsAtItsRadius() {
        assertEquals(1f, MapFlash.falloff(0f), 0f)
        assertEquals(0f, MapFlash.falloff(1f), 0f)
        assertEquals(0f, MapFlash.falloff(4f), 0f)
        assertTrue(MapFlash.falloff(0.25f) > MapFlash.falloff(0.5f))
    }

    @Test
    fun litCellsGoTowardsACoolWhiteInSteps() {
        val rain = 0xFF2C80C4.toInt()
        assertEquals(rain, MapFlash.lit(rain, 0))
        var last = rain
        for (tone in 1..MapFlash.TONES) {
            val lit = MapFlash.lit(rain, tone)
            for (shift in listOf(16, 8, 0)) assertTrue((lit ushr shift and 0xFF) >= (last ushr shift and 0xFF))
            last = lit
        }
        assertEquals("opaque", 0xFF, last ushr 24)
        assertTrue("nearly white", (last ushr 16 and 0xFF) > 200 && (last and 0xFF) > 240)
        assertTrue("and cool", (last and 0xFF) > (last ushr 16 and 0xFF))
    }

    @Test
    fun withoutHeadroomAFlashStopsAtWhite() {
        assertEquals(1f, MapFlash.peakGain(1f), 0f)
        assertTrue(MapFlash.peakGain(LightLevel.NIGHT_HEADROOM) > 1.15f)
        // Encoded, so squared and a bit it is the light: within what the display was asked for
        assertTrue(Math.pow(MapFlash.peakGain(LightLevel.NIGHT_HEADROOM).toDouble(), 2.4) <= LightLevel.NIGHT_HEADROOM)
        // Both the spark and the brightest flakes are at white without headroom, and shine with it
        assertEquals(1f, MapSnow.peakGain(1f), 0f)
        assertTrue(MapSnow.peakGain(LightLevel.NIGHT_HEADROOM) > 1.15f)
        assertTrue(MapSnow.peakGain(LightLevel.STORM_HEADROOM) < MapFlash.peakGain(LightLevel.STORM_HEADROOM))
    }

    @Test
    fun aFlakeGlowsOnTheCellsBesideItAndAlwaysLessThanAFlake() {
        val steps = (0..2 * MapSnow.TONES).map(MapSnow::lightOf)
        assertEquals(steps.sorted().distinct(), steps)
        assertEquals(1f, steps.last(), 0f)
        assertEquals(0, MapSnow.fleck(MapSnow.TONES, 2))
        assertEquals(0, MapSnow.fleck(0, 1))
        assertEquals(MapSnow.GLOW, MapSnow.lightOf(MapSnow.fleck(MapSnow.TONES, 1)), 1e-6f)
        assertTrue(MapSnow.fleck(1, 0) > MapSnow.fleck(MapSnow.TONES, 1))
    }

    @Test
    fun aSparkIsASmallStarWhileTheStrokeIsBright() {
        fun cells(radius: Float, light: Float, shown: Float = 1f): Set<Pair<Int, Int>> {
            val arm = MapFlash.sparkArm(radius, light)
            return (-9..9).flatMap { y -> (-9..9).map { it to y } }
                .filter { (x, y) -> MapFlash.isSpark(abs(x), abs(y), arm, shown) }.toSet()
        }
        assertTrue("none between strokes", cells(10f, 0.4f).isEmpty())
        assertTrue("none outside the cloud", cells(10f, 1f, shown = 0.05f).isEmpty())
        val full = cells(10f, 1f)
        assertTrue(3 to 0 in full && 0 to -3 in full && 4 to 0 !in full && 2 to 2 !in full)
        assertTrue(cells(10f, 0.6f).size < full.size)
        assertTrue("even the smallest has its rays", 1 to 0 in cells(1f, 0.6f))
    }

    @Test
    fun effectsHoldNoMoreFlashesThanTheShaderTakes() {
        val effects = MapEffects()
        repeat(MapFlash.MAX + 3) { effects.addFlash(it.toFloat(), 0f, 0.2f, 0.5f) }
        effects.addFlash(0f, 0f, 5f, 0f)
        assertEquals(MapFlash.MAX, effects.flashCount)
        assertEquals("a radius is never nothing", 1f, effects.flashes[2], 0f)
        effects.clearFlashes()
        assertEquals(0, effects.flashCount)
        assertTrue(effects.flashes.all { it == 0f })
    }

    @Test
    fun theShaderKnowsEveryNumberItIsGiven() {
        assertFalse(WEATHER_MAP_AGSL.contains("\${"))
        for (name in listOf(
            "uAnchor", "uSnowOn", "uCoverScale", "uSnowLife", "uSnowAge", "uSnowStill", "uFlashOn", "uFlashPeak", "uSnowPeak"
        )) assertTrue(name, Regex("uniform \\w+ $name;").containsMatchIn(WEATHER_MAP_AGSL))
        assertTrue(WEATHER_MAP_AGSL.contains("uniform float4 uFlash[${MapFlash.MAX}];"))
        // Wrapped for an HDR window it is still one program with one entry point
        val managed = colorManagedAgsl(WEATHER_MAP_AGSL, setOf("uPlate", "uFieldA", "uFieldB", "uRamp", "uGround"))
        assertEquals(1, Regex("half4 main\\(").findAll(managed).count())
        assertTrue(managed.contains("srgbMain"))
    }
}
