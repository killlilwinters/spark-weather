package com.sunsetweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class TouchShineTest {
    private val touched = mapOf(
        "buttons, capsules and panels" to PIXEL_LIQUID_GLASS_AGSL,
        "segmented pill and slider" to PIXEL_SEGMENTED_LENS_AGSL,
        "switch" to GLASS_SWITCH_AGSL,
        "menu and droplet" to GLASS_MENU_AGSL
    )

    @Test
    fun allTouchedGlassSharesOneLight() {
        for ((name, agsl) in touched) {
            assertEquals(name, 1, agsl.split("uniform float uShinePeak;").size - 1)
            val body = agsl.substringAfter("half4 main(")
            assertTrue(name, "touchBoost(" in body || "touchShineOver(" in body)
        }
    }

    @Test
    fun onlyBodiesLightUpWithoutHdr() {
        // A lens hardly lights up on the iPhone, so what it does there sits behind this test
        for (name in listOf("segmented pill and slider", "switch")) {
            val body = touched.getValue(name).replace(TOUCH_SHINE_AGSL, "")
            val uses = Regex("""= touch(ShineOver|Boost|Fill)""").findAll(body).count()
            assertEquals(name, uses, Regex("""if \(uShinePeak > 1\.0\)""").findAll(body).count())
        }
        assertTrue("= touchFill(" in PIXEL_LIQUID_GLASS_AGSL.replace(TOUCH_SHINE_AGSL, ""))
        assertEquals(1f, HdrLight().touchHeadroom, 0f)
    }

    @Test
    fun theTracksRimNeverShowsInsideTheLens() {
        val lens = PIXEL_SEGMENTED_LENS_AGSL.replace(TOUCH_SHINE_AGSL, "")
        // Seen through the lifted lens, the track loses its rim and the finger's glow
        assertTrue("uLift * tu * tu), 1.0 - uLift)" in lens)
        val track = lens.substringAfter("half4 track(").substringBefore("half4 main(")
        assertTrue("uTrackHalf.y, edge)" in track)
        assertTrue("float g = edge * " in track)
        // and no touch draws a border on it, which would run on across the lens
        assertTrue("touchShineOver(" !in track)
        assertTrue("rim" !in TOGGLE_GLOW_AGSL)
    }

    @Test
    fun litGlassLeavesItsTextReadable() {
        // White against the brightest the glass gets, for the ceilings in use
        fun contrast(fill: Float) = 1.05f / (fill + 0.05f)
        assertTrue(contrast(GlassGlow.ICON_FILL) >= 1.9f)
        for (maxLuma in listOf(0.32f, 0.39f, 0.46f, 0.5f)) assertTrue(contrast(GlassGlow.textFill(maxLuma)) >= 3f)
        // and the light is still an addition to what the glass may have at rest
        for (maxLuma in listOf(0.32f, 0.39f, 0.46f, 0.5f)) {
            assertTrue(GlassGlow.textFill(maxLuma) > ((maxLuma + 0.055f) / 1.055f).pow(2.4f))
        }
    }

    @Test
    fun theLightFadesLikeTheRecording() {
        // Frames after the finger lifted, 1/60 s each, from RPReplay_Final1798153694
        val seen = mapOf(1 to .83f, 3 to .62f, 5 to .44f, 8 to .25f, 11 to .14f)
        var ours = 1f
        for (frame in 1..60) {
            ours = GlassGlow.faded(ours, 1f / 60f)
            seen[frame]?.let { assertEquals("frame $frame", it, ours, 0.05f) }
        }
        assertEquals(0f, ours, 0f)
    }

    @Test
    fun aSlowFrameDoesNotSwallowTheLight() {
        assertTrue(GlassGlow.faded(1f, 0.6f) > 0.8f)
    }

    @Test
    fun aTouchNeverAsksForMoreRoomThanTheSky() {
        assertTrue(LightLevel.TOUCH_HEADROOM > 1f)
        // Otherwise touching a button under the moon would change the headroom of the display
        assertTrue(LightLevel.TOUCH_HEADROOM <= LightLevel.NIGHT_HEADROOM)
        assertTrue(LightLevel.TOUCH_HEADROOM <= LightLevel.BRIGHT_HEADROOM)
    }

    @Test
    fun theWindowLearnsOfEveryPieceOfLitGlass() {
        val light = HdrLight()
        assertTrue(!light.isGlassLit)
        light.litGlass += 2
        light.litGlass--
        assertTrue(light.isGlassLit)
        light.litGlass--
        assertTrue(!light.isGlassLit)
    }
}
