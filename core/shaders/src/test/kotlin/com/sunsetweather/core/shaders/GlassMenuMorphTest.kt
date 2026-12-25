package com.sunsetweather.core.shaders

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.min

class GlassMenuMorphTest {
    private val button = Rect(912f, 102f, 1038f, 228f)
    private val menu = Rect(420f, 102f, 1040f, 962f)

    private fun GlassMenuMorph.frame(from: Rect = button, glass: Boolean = true) =
        GlassMenuFrame().also { shape(it, from, 63f, menu, 84f, glass, cell = 2f, density = 2.625f) }

    private fun GlassMenuMorph.run(seconds: Float, step: Float = 1 / 60f) =
        repeat((seconds / step).toInt()) { advance(step) }

    @Test
    fun `opens on the menu and closes on the button exactly`() {
        val morph = GlassMenuMorph()
        morph.open()
        morph.run(1f)
        assertTrue(morph.isSettled)
        with(morph.frame()) {
            assertEquals(menu, droplet)
            assertEquals(84f, dropletRadius, 0f)
            assertEquals(1f, rows, 0f)
            assertEquals(0f, rowBlur + warp + buttonPresence, 0f)
            assertEquals(1f, frost * platter * visibility, 0f)
        }
        morph.close()
        assertFalse(morph.isSettled)
        morph.run(1f)
        assertTrue(morph.isSettled)
        with(morph.frame()) {
            assertEquals(button, this.button)
            assertEquals(0f, rows + platter + frost + neck, 0f)
        }
    }

    @Test
    fun `takes over the light of the pressed button without a dark frame`() {
        val morph = GlassMenuMorph()
        assertEquals("drawn before it opens", 1f, morph.frame().flush, 0f)
        morph.open()
        assertEquals(1f, morph.frame().flush, 0f)
    }

    @Test
    fun `path does not depend on the frame rate`() {
        val slow = GlassMenuMorph().apply { open(); run(0.1f, 0.02f) }
        val fast = GlassMenuMorph().apply { open(); run(0.1f, 0.005f) }
        assertEquals(slow.openness, fast.openness, 0.001f)
    }

    @Test
    fun `reversing half way neither jumps nor stops`() {
        val morph = GlassMenuMorph().apply { open(); run(0.1f) }
        fun state() = morph.frame().run { listOf(droplet.width, droplet.height, dropletRadius, rows * 400, frost * 400) }
        val before = state()
        morph.close()
        val after = state()
        before.zip(after).forEach { (a, b) -> assertEquals(a, b, 0.01f) }
        val opening = morph.openness
        morph.advance(0.004f)
        assertTrue("still carried on by its speed", morph.openness > opening)
        morph.run(0.9f)
        assertTrue(morph.isSettled && morph.isClosing)
    }

    @Test
    fun `corners are never rounder than half the short side`() {
        val row = Rect(60f, 500f, 1020f, 620f)
        listOf(button, row).forEach { from ->
            val morph = GlassMenuMorph()
            morph.open()
            repeat(80) {
                if (it == 40) morph.close()
                morph.advance(1 / 60f)
                with(morph.frame(from)) {
                    assertTrue(dropletRadius <= min(droplet.width, droplet.height) / 2f)
                    assertTrue(buttonRadius <= min(this.button.width, this.button.height) / 2f + 0.01f)
                    assertTrue(abs(droplet.left % 2f) < 0.01f && abs(droplet.width % 2f) < 0.01f)
                }
            }
        }
    }

    @Test
    fun `the neck never snaps`() {
        val morph = GlassMenuMorph()
        morph.open()
        repeat(300) {
            if (it == 100) morph.close()
            morph.advance(1 / 200f)
            with(morph.frame()) {
                if (buttonPresence > 0.15f) {
                    val gap = droplet.outlineDistance(this.button.center, dropletRadius) - this.button.width / 2f
                    // The smooth union closes a gap of up to half its reach; allow a cell for rounding
                    assertTrue("step $it: gap $gap, neck $neck", gap <= neck / 2f + 2f)
                }
            }
        }
    }

    @Test
    fun `with reduced motion the menu fades where it is`() {
        val morph = GlassMenuMorph().apply { isCalm = true; open(); run(0.05f) }
        with(morph.frame()) {
            assertEquals(menu, droplet)
            assertTrue(visibility > 0f && visibility < 1f && warp == 0f)
        }
        morph.run(0.15f)
        assertTrue(morph.isSettled && morph.frame().visibility == 1f)
    }

    /** Uniforms at the times of the reference frames, for rendering the shader off the phone. */
    @Test
    fun `writes frames for side by side strips`() {
        val out = System.getenv("MORPH_FRAMES") ?: return
        val scale = System.getenv("MORPH_RECTS")?.split(",")?.map { it.toFloat() }
        val from = scale?.let { Rect(it[0], it[1], it[2], it[3]) } ?: button
        val to = scale?.let { Rect(it[4], it[5], it[6], it[7]) } ?: menu
        val lines = StringBuilder()
        val morph = GlassMenuMorph()
        fun write(name: String, ms: Int) {
            val f = GlassMenuFrame()
            morph.shape(f, from, 66f, to, 88f, true, 2f, 2.75f)
            lines.append(
                listOf(
                    name, ms, f.button.left, f.button.top, f.button.right, f.button.bottom, f.buttonRadius,
                    f.buttonPresence, f.droplet.left, f.droplet.top, f.droplet.right, f.droplet.bottom,
                    f.dropletRadius, f.neck, f.rowShift.x, f.rowShift.y, f.rows, f.rowBlur, f.warp, f.frost,
                    f.platter, f.flush, f.visibility
                ).joinToString(",")
            ).append('\n')
        }
        morph.open()
        for (ms in 0..600) {
            write("open", ms)
            morph.advance(0.001f)
        }
        morph.run(1f)
        morph.close()
        for (ms in 0..600) {
            write("close", ms)
            morph.advance(0.001f)
        }
        java.io.File(out).writeText(lines.toString())
    }
}
