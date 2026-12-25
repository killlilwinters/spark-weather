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

    /** Edges of the droplet in frames of the iPhone's closing menu, by ms since it began. */
    @Test
    fun `closing follows the frames of the iPhone`() {
        val from = Rect(697.5f, 117f, 829.5f, 249f)
        val to = Rect(70f, 118f, 818f, 1120f)
        val seen = listOf(
            Triple(58, 190f, 812f), Triple(75, 250f, 808f), Triple(100, 340f, 804f), Triple(117, 400f, 802f),
            Triple(133, 456f, 798f), Triple(150, 506f, 797f), Triple(167, 550f, 795f), Triple(183, 590f, 794f),
            Triple(200, 624f, 792f), Triple(217, 654f, 790f)
        )
        val morph = GlassMenuMorph().apply { open(); run(1.5f); close() }
        var ms = 0
        seen.forEach { (at, left, right) ->
            while (ms < at) {
                morph.advance(0.001f)
                ms++
            }
            val frame = GlassMenuFrame().also { morph.shape(it, from, 66f, to, 96f, true, 1f, 3f) }
            assertEquals("left at $at ms", left, frame.droplet.left, 14f)
            assertEquals("right at $at ms", right, frame.droplet.right, 14f)
            if (at in 58..117) assertEquals("no button yet at $at ms", 0f, frame.buttonPresence, 0.05f)
            // It comes back from above and from the droplet's side, never from beyond its place
            if (at >= 150) assertTrue("button at $at ms", frame.button.right <= from.right + 1f)
        }
    }

    @Test
    fun `the glyph has left before the droplet is clear of the button`() {
        val morph = GlassMenuMorph().apply { open() }
        assertTrue(morph.frame().glyph > 0.9f)
        morph.advance(0.005f)
        assertTrue(morph.frame().glyph in 0.6f..0.95f)
        morph.advance(0.033f)
        with(morph.frame()) {
            assertEquals(0f, glyph, 0f)
            assertTrue("the light of the press is still in the tip", flush > 0.5f && buttonPresence > 0.4f)
        }
        morph.advance(0.030f)
        assertEquals(0f, morph.frame().flush, 0.05f)
    }

    @Test
    fun `a menu without a glass button gets no tip`() {
        val morph = GlassMenuMorph().apply { open(); run(1f); close() }
        repeat(30) {
            morph.advance(1 / 60f)
            assertEquals(0f, morph.frame(glass = false).let { it.buttonPresence + it.button.width + it.neck }, 0f)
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

    @Test
    fun `the calm fade takes 100 to 150 ms at any frame rate`() {
        listOf(0.0167f, 0.025f, 0.033f, 0.045f).forEach { frame ->
            val morph = GlassMenuMorph().apply { isCalm = true; open() }
            var seconds = 0f
            while (!morph.isSettled) {
                morph.advance(morph.stepFor(frame, isFirst = seconds == 0f))
                seconds += frame
            }
            assertTrue("$seconds s with frames of $frame s", seconds in 0.1f..0.15f)
        }
    }

    /** Uniforms at the times of the reference frames, for rendering the shader off the phone. */
    @Test
    fun `writes frames for side by side strips`() {
        val out = System.getenv("MORPH_FRAMES") ?: return
        val scale = System.getenv("MORPH_RECTS")?.split(",")?.map { it.toFloat() }
        val from = scale?.let { Rect(it[0], it[1], it[2], it[3]) } ?: button
        val to = scale?.let { Rect(it[4], it[5], it[6], it[7]) } ?: menu
        val density = System.getenv("MORPH_DENSITY")?.toFloat() ?: 2.75f
        val cell = System.getenv("MORPH_CELL")?.toFloat() ?: 2f
        val lines = StringBuilder()
        val morph = GlassMenuMorph()
        fun write(name: String, ms: Int) {
            val f = GlassMenuFrame()
            morph.shape(f, from, from.height / 2f, to, 32f * density, true, cell, density)
            lines.append(
                listOf(
                    name, ms, f.button.left, f.button.top, f.button.right, f.button.bottom, f.buttonRadius,
                    f.buttonPresence, f.droplet.left, f.droplet.top, f.droplet.right, f.droplet.bottom,
                    f.dropletRadius, f.neck, f.rowShift.x, f.rowShift.y, f.rows, f.rowBlur, f.warp, f.frost,
                    f.platter, f.flush, f.visibility, f.glyph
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
