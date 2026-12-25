package com.sunsetweather.core.shaders

import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A menu and its button share every frame: what the button hides is what the menu shows. */
class MenuCoverageTest {
    private val button = Rect(100f, 100f, 226f, 226f)
    private val menu = Rect(-400f, 100f, 226f, 700f)

    private fun GlassMenuMorph.eachFrame(seconds: Float, check: (GlassMenuFrame) -> Unit) {
        val frame = GlassMenuFrame()
        repeat((seconds * 60).toInt()) {
            advance(1 / 60f)
            shape(frame, button, 63f, menu, 84f, hasGlassButton = false, cell = 2f, density = 2.625f)
            check(frame)
        }
    }

    @Test
    fun `a glass button is left to the menu from the first frame to the last`() {
        val morph = GlassMenuMorph()
        assertEquals(1f, morph.coverage(hasGlassButton = true))
        morph.open()
        morph.eachFrame(0.2f) { assertEquals(1f, morph.coverage(true)) }
        morph.close()
        morph.eachFrame(1.2f) { assertEquals(1f, morph.coverage(true)) }
    }

    @Test
    fun `a value without glass fades as the menu appears, both ways and when turned round`() {
        val morph = GlassMenuMorph()
        assertEquals(0f, morph.coverage(hasGlassButton = false))
        morph.open()
        morph.eachFrame(0.12f) { assertEquals(it.visibility, morph.coverage(false)) }
        morph.close()
        morph.eachFrame(0.05f) { assertEquals(it.visibility, morph.coverage(false)) }
        morph.open()
        morph.eachFrame(1.5f) { assertEquals(it.visibility, morph.coverage(false)) }
        assertEquals(1f, morph.coverage(false))
        morph.close()
        morph.eachFrame(1.5f) { assertEquals(it.visibility, morph.coverage(false)) }
        assertTrue(morph.isSettled)
        assertEquals(0f, morph.coverage(false))
    }

    @Test
    fun `with Reduce Motion even a glass button fades`() {
        val morph = GlassMenuMorph().apply { isCalm = true }
        assertEquals(0f, morph.coverage(hasGlassButton = true))
        morph.open()
        morph.eachFrame(0.05f) { assertEquals(it.visibility, morph.coverage(true)) }
        morph.eachFrame(0.5f) { assertEquals(it.visibility, morph.coverage(true)) }
        assertEquals(1f, morph.coverage(true))
    }
}
