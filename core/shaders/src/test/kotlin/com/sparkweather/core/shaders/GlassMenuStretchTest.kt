package com.sparkweather.core.shaders

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Against the filmed menu of the iPhone, in points: x 123..373, y 59..394, its button at the top right. */
class GlassMenuStretchTest {
    private val menu = Rect(123f, 59f, 373f, 394f)
    private val button = Rect(331f, 57f, 375f, 101f)

    private fun touch(calm: Boolean = false) = GlassMenuTouch().apply {
        place = GlassMenuPlace(button, menu, IntRect.Zero)
        isCalm = calm
    }

    private fun GlassMenuTouch.settle(seconds: Float = 3f) = repeat((seconds * 120).toInt()) { advance(1f / 120f, 1f) }

    private fun heldAt(x: Float, y: Float) = touch().apply { moveTo(Offset(x, y)); settle() }.stretched()

    private fun assertEdges(now: Rect, left: Float, right: Float, top: Float, bottom: Float, within: Float) {
        assertEquals("left", left, now.left - menu.left, within)
        assertEquals("right", right, now.right - menu.right, within)
        assertEquals("top", top, now.top - menu.top, within)
        assertEquals("bottom", bottom, now.bottom - menu.bottom, within)
    }

    @Test
    fun `pulled down it moves, gets taller and narrower, and keeps its right edge`() =
        assertEdges(heldAt(217f, 795f), left = 17.2f, right = 0f, top = 26.5f, bottom = 49.3f, within = 3f)

    @Test
    fun `pulled left it moves, gets wider and lower, and keeps its top`() =
        assertEdges(heldAt(52f, 250f), left = -9.4f, right = -4.9f, top = 0f, bottom = -4f, within = 3f)

    @Test
    fun `pushed up towards the button it gets shorter and wider`() =
        assertEdges(heldAt(231f, 56f), left = -6.5f, right = 0f, top = -2.5f, bottom = -6f, within = 3f)

    @Test
    fun `a finger resting well inside changes nothing`() = assertEquals(menu, heldAt(230f, 226f))

    @Test
    fun `the further out the finger, the more it gives, up to an end`() {
        val bottoms = (300..1100 step 20).map { heldAt(248f, it.toFloat()).bottom }
        assertTrue(bottoms.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(bottoms.last(), bottoms[bottoms.size - 5], 0.01f)
        assertTrue(bottoms.last() - menu.bottom < GlassMenuStretch.Room * menu.height)
    }

    @Test
    fun `a menu above its button is the mirror image`() {
        val above = Rect(331f, 352f, 375f, 396f)
        val down = GlassMenuStretch.stretched(menu, button, Offset(0f, 0.05f))
        val up = GlassMenuStretch.stretched(menu, above, Offset(0f, -0.05f))
        assertEquals(down.bottom - menu.bottom, menu.top - up.top, 0.01f)
        assertEquals(down.width, up.width, 0.01f)
        assertEquals(down.right, up.right, 0.01f)
    }

    @Test
    fun `let go it swings past rest and comes back to exactly nothing`() {
        val touch = touch().apply { moveTo(Offset(217f, 795f)); settle() }
        val pulled = touch.pull.y
        touch.release()
        var least = 0f
        repeat(360) {
            touch.advance(1f / 120f, 1f)
            least = minOf(least, touch.pull.y)
        }
        assertEquals(-0.2f, least / pulled, 0.05f)
        assertEquals(Offset.Zero, touch.pull)
        assertEquals(menu, touch.stretched())
        assertFalse(touch.isMoving)
    }

    @Test
    fun `the path does not depend on the frame rate`() {
        fun after(rate: Int) = touch().apply {
            moveTo(Offset(217f, 700f))
            repeat(rate / 5) { advance(1f / rate, 1f) }
        }.pull.y
        assertEquals(after(120), after(60), 0.001f)
    }

    @Test
    fun `a quick slide inside gives a little, a slow one hardly`() {
        fun most(dpPerSecond: Float): Float {
            val touch = touch()
            var most = 0f
            var y = 130f
            while (y < 320f) {
                touch.moveTo(Offset(248f, y))
                touch.advance(1f / 120f, 1f)
                most = maxOf(most, touch.pull.y)
                y += dpPerSecond / 120f
            }
            return most
        }
        assertTrue(most(1200f) > 0.003f)
        assertTrue(most(60f) < 0.001f)
    }

    @Test
    fun `a finger is found on the row it is seen on`() {
        val touch = touch().apply { moveTo(Offset(217f, 420f)); settle() }
        val now = touch.stretched()
        val seen = Offset(now.left + now.width * 0.3f, now.top + now.height * 0.8f)
        val there = touch.atRest(seen)
        assertEquals(menu.left + menu.width * 0.3f, there.x, 0.01f)
        assertEquals(menu.top + menu.height * 0.8f, there.y, 0.01f)
    }

    @Test
    fun `under Reduce Motion it stays as it is and the light jumps`() {
        val touch = touch(calm = true).apply { glow = 1f; moveTo(Offset(217f, 795f)); settle() }
        assertEquals(menu, touch.stretched())
        touch.lightUp(Rect(9f, 10f, 241f, 50f))
        touch.lightUp(Rect(9f, 210f, 241f, 250f))
        assertEquals(230f, touch.light!!.center.y, 0f)
    }

    @Test
    fun `the light glides between rows and passes over the gap`() {
        val touch = touch().apply { moveTo(Offset(248f, 90f)); lightUp(Rect(9f, 10f, 241f, 50f)); glow = 1f; settle() }
        touch.moveTo(Offset(248f, 250f))
        touch.lightUp(Rect(9f, 210f, 241f, 250f))
        val path = (0 until 60).map { touch.advance(1f / 120f, 1f); touch.light!!.center.y }
        assertTrue(path.zipWithNext().all { (a, b) -> b >= a && abs(b - a) < 25f })
        assertEquals(230f, path.last(), 1f)
        assertTrue(path.any { it in 100f..160f })
    }

    @Test
    fun `a pulled menu has room for its longest and still lies on the same grid`() {
        val bounds = androidx.compose.ui.unit.IntSize(1080, 2340)
        val at = Rect(700f, 200f, 800f, 300f)
        val rows = Rect(100f, 200f, 800f, 1200f)
        val calm = GlassMenuPlace.of(at, rows, bounds, 3f, 2.75f)
        val pulled = GlassMenuPlace.of(at, rows, bounds, 3f, 2.75f, isPulled = true)
        assertEquals(calm.menu, pulled.menu)
        assertEquals(calm.stage.top, pulled.stage.top)
        assertTrue(pulled.stage.bottom >= rows.bottom + 0.19f * rows.height)
    }
}
