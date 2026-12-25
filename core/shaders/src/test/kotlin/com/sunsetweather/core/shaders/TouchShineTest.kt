package com.sunsetweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchShineTest {
    private val touched = mapOf(
        "buttons, capsules and panels" to PIXEL_LIQUID_GLASS_AGSL,
        "segmented pill and slider" to PIXEL_SEGMENTED_LENS_AGSL,
        "toggle" to TOGGLE_GLOW_AGSL,
        "switch" to GLASS_SWITCH_AGSL,
        "menu and droplet" to GLASS_MENU_AGSL
    )

    @Test
    fun allTouchedGlassSharesOneLight() {
        for ((name, agsl) in touched) {
            assertEquals(name, 1, agsl.split("uniform float uShinePeak;").size - 1)
            assertTrue(name, "touchShine" in agsl.substringAfter("half4 main("))
        }
    }

    @Test
    fun withoutHdrNothingIsAdded() {
        // Every use sits behind this test, and an unset uniform is 0
        for ((name, agsl) in touched) {
            val body = agsl.replace(TOUCH_SHINE_AGSL, "")
            val uses = Regex("""(col|o) = touchShine""").findAll(body).count()
            assertEquals(name, uses, Regex("""if \(uShinePeak > 1\.0\)""").findAll(body).count())
        }
        assertEquals(1f, HdrLight().touchHeadroom, 0f)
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
