package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class HdrLightTest {
    private val levels = with(LightLevel) { listOf(STAR, FLARE, FALLING_STAR, MOON, LIGHTNING, SUN) }

    @Test
    fun withoutHeadroomNothingIsBrighterThanWhite() {
        levels.forEach { assertEquals(1f, LightLevel.shown(it, 1f), 0f) }
        assertEquals(0.7f, LightLevel.shown(0.7f, 1f), 0f)
    }

    @Test
    fun whatIsNoLightStaysAsItIs() {
        for (h in listOf(1f, 1.4f, 2f, 5f)) {
            for (i in 0..100) assertEquals(i / 100f, LightLevel.shown(i / 100f, h), 0f)
        }
    }

    @Test
    fun lightRollsOffWithoutClippingOrChangingOrder() {
        for (h in listOf(1.05f, 1.5f, 2f, 2.5f, 5f, 8f)) {
            var last = 1f
            var x = 1f
            while (x < LightLevel.SUN) {
                val shown = LightLevel.shown(x, h)
                assertTrue("$x at $h", shown >= last && shown <= h)
                // Never brighter than the light itself, and no kink where it leaves white
                assertTrue(shown <= x + 1e-4f)
                last = shown
                x += 0.05f
            }
            assertEquals(h, LightLevel.shown(LightLevel.SUN, h), 0.001f)
            // The sun alone gets all the room, so the moon still has shape in it
            assertTrue(LightLevel.shown(LightLevel.MOON, h) < h)
        }
        val slope = (LightLevel.shown(1.001f, 2f) - 1f) / 0.001f
        assertEquals(1f, slope, 0.02f)
    }

    @Test
    fun intensityScalesWhatIsAboveWhiteAndNothingElse() {
        for (h in listOf(2f, 2.5f, 4f)) for (level in levels) {
            val own = LightLevel.shown(level, h)
            assertEquals(own, LightLevel.shown(level, LightLevel.atIntensity(h, 1f), 1f), 0f)
            for (k in listOf(0.1f, 0.5f, 2f, 3f)) {
                val shown = LightLevel.shown(level, LightLevel.atIntensity(h, k), k)
                assertEquals("$level at $h times $k", 1f + (own - 1f) * k, shown, 0.001f)
                assertEquals(0.7f, LightLevel.shown(0.7f, LightLevel.atIntensity(h, k), k), 0f)
                // A display that gives less than asked for is never overrun
                assertTrue(LightLevel.shown(level, h, k) <= h)
            }
            assertEquals(1f, LightLevel.shown(level, LightLevel.atIntensity(h, 0f), 0f), 0f)
        }
        assertEquals(1f, LightLevel.shown(LightLevel.SUN, 2f, 0f), 0f)
        assertEquals(1f, LightThroughGlass.rimPeak(2.5f, 0f), 1e-6f)
        assertTrue(LightThroughGlass.rimPeak(5f, 2f) > LightThroughGlass.rimPeak(5f, 1f))
    }

    @Test
    fun lightFollowsHeadroomSmoothly() {
        for (level in levels) {
            var last = LightLevel.shown(level, 1f)
            for (i in 1..1900) {
                val shown = LightLevel.shown(level, 1f + i / 100f)
                assertTrue(shown >= last && shown - last < 0.0102f)
                last = shown
            }
            assertEquals(level, last, 0.001f)
        }
    }

    @Test
    fun aRiseWaitsToSettleAndRemakesTheLayersOnce() {
        val tracker = HeadroomTracker()
        // The system animates its ratio for a while
        var now = 0L
        var reported = 1f
        while (reported < 2f) {
            reported = minOf(2f, reported + 0.1f)
            assertEquals(1f, tracker.target(reported, 2f, now), 0f)
            now += 16
        }
        assertTrue(tracker.isSettling)
        assertEquals(0, tracker.layerEpoch)
        now += 260
        assertEquals(2f, tracker.target(2f, 2f, now), 0f)
        assertEquals(1, tracker.layerEpoch)
        assertFalse(tracker.isSettling)

        // Less room is followed at once, and coming back to it needs no new layers
        assertEquals(1.4f, tracker.target(1.4f, 2f, now + 16), 0f)
        assertEquals(2f, tracker.target(2f, 2f, now + 32), 0f)
        assertEquals(1, tracker.layerEpoch)
    }

    /** A tracker whose layers hold [room], and the time it took. */
    private fun settledAt(room: Float): Pair<HeadroomTracker, Long> {
        val tracker = HeadroomTracker()
        tracker.target(room, room, 0L)
        assertEquals(room, tracker.target(room, room, 260L), 0f)
        assertEquals(1, tracker.layerEpoch)
        return tracker to 260L
    }

    @Test
    fun lightThatReturnsWhileTheWindowLingersRemakesTheLayers() {
        val (tracker, start) = settledAt(2.25f)
        // The city list is open and the room given back, but the window has not left HDR yet
        tracker.reset()
        // Nothing may shine above white in layers made in between
        assertEquals(1f, tracker.target(2.25f, 2.5f, start + 2000), 0f)
        assertTrue(tracker.isSettling)
        assertEquals(2.25f, tracker.target(2.25f, 2.5f, start + 2260), 0f)
        assertEquals(2, tracker.layerEpoch)
    }

    @Test
    fun layersMadeWithLessRoomAreRemadeForMore() {
        val (tracker, start) = settledAt(2.25f)
        // The sky comes back while only a finger's room is there
        tracker.onLayersMade(1.8f)
        assertEquals(1.8f, tracker.target(2.25f, 2.5f, start + 100), 0f)
        assertEquals(2.25f, tracker.target(2.25f, 2.5f, start + 360), 0f)
        assertEquals(2, tracker.layerEpoch)
        // With all the room there, coming back costs nothing
        tracker.onLayersMade(2.25f)
        assertEquals(2.25f, tracker.target(2.25f, 2.5f, start + 700), 0f)
        assertEquals(2, tracker.layerEpoch)
        // Nonsense from the display is no room, and never more than the layers had
        tracker.onLayersMade(8f)
        assertEquals(2.25f, tracker.layerHeadroom, 0f)
        tracker.onLayersMade(Float.NaN)
        assertEquals(1f, tracker.layerHeadroom, 0f)
    }

    @Test
    fun headroomIsLimitedAndSane() {
        val tracker = HeadroomTracker()
        for (t in 0..100) assertTrue(tracker.target(8f, 2.5f, t * 16L) <= 2.5f)
        assertEquals(2.5f, tracker.layerHeadroom, 0f)
        for (bad in listOf(Float.NaN, Float.POSITIVE_INFINITY, 0f, -1f)) {
            assertEquals(1f, tracker.target(bad, 2.5f, 5000L), 0f)
        }
        tracker.reset()
        assertEquals(1f, tracker.target(2.5f, 2.5f, 6000L), 0f)
    }

    @Test
    fun easingHasNoStepsAndArrives() {
        for ((from, to) in listOf(1f to 2.5f, 2.5f to 1f, 1.3f to 1.9f)) {
            var h = from
            var frames = 0
            while (h != to && frames < 1000) {
                val next = HeadroomTracker.ease(h, to, 16L)
                assertTrue(abs(next - to) < abs(h - to))
                assertTrue(abs(next - h) < 0.18f)
                h = next
                frames++
            }
            assertEquals(to, h, 0f)
            assertTrue("$frames frames", frames < 60 * 4)
        }
    }

    @Test
    fun colourManagementWrapsEveryColourAndNoData() {
        val out = colorManagedAgsl(
            """
            uniform shader uA;
            uniform shader uMap; // ids
            layout(color) uniform half4 uTint;
            half4 main(float2 fragCoord) { return uA.eval(fragCoord) * uMap.eval(fragCoord).r + uTint; }
            """.trimIndent(),
            rawInputs = setOf("uMap")
        )
        assertTrue("half4 srgbMain(float2 fragCoord)" in out)
        assertTrue("read_uA(fragCoord) * uMap.eval(fragCoord).r + srgb_uTint()" in out)
        assertTrue("cmIn(uA.eval(p))" in out)
        assertFalse("read_uMap" in out)
        assertEquals(1, Regex("""half4 main\(""").findAll(out).count())
    }

    @Test
    fun everyColourShaderCanBeWrapped() {
        for (agsl in listOf(
            WEATHER_SKY_AGSL, SDR_SKY_AGSL, LIGHT_THROUGH_GLASS_AGSL, FROST_CEILING_AGSL,
            CARD_GLASS_OVERLAY_AGSL, PIXEL_LIQUID_GLASS_AGSL, PIXEL_SEGMENTED_LENS_AGSL,
            GLASS_MENU_AGSL, GLASS_SWITCH_AGSL, TOGGLE_GLOW_AGSL, PIXEL_MOON_3D_AGSL, WEATHER_MAP_AGSL
        )) {
            val out = colorManagedAgsl(agsl, setOf("uStars"))
            assertEquals(1, Regex("""half4 main\(""").findAll(out).count())
            assertEquals(1, Regex("""half4 srgbMain\(""").findAll(out).count())
            assertFalse("read_uStars" in out)
        }
    }

    @Test
    fun rimsGlintAboveWhiteOnlyInHdr() {
        assertEquals(1f, LightThroughGlass.rimPeak(0.4f), 1e-6f)
        assertEquals(1f, LightThroughGlass.rimPeak(1f), 1e-6f)
        // 1.65 times white in linear light, as on the iPhone
        assertEquals(1.245f, LightThroughGlass.rimPeak(2.5f), 0.002f)
        assertEquals(LightThroughGlass.rimPeak(2.5f), LightThroughGlass.rimPeak(8f), 0f)
    }

    @Test
    fun theSdrSkyNeverBrightensAnything() {
        assertTrue("float3 emit(float3 c, float gain) { return c; }" in SDR_SKY_AGSL)
        assertFalse("l *= gain" in SDR_SKY_AGSL)
        assertTrue("l *= gain" in WEATHER_SKY_AGSL)
    }

    @Test
    fun aShaderOnOneLineIsWrappedToo() {
        val out = colorManagedAgsl("uniform shader uA; half4 main(float2 p) { return uA.eval(p); }")
        assertTrue("half4 read_uA(float2 p) { return cmIn(uA.eval(p)); }" in out)
        assertTrue("half4 srgbMain(float2 p) { return read_uA(p); }" in out)
    }
}
