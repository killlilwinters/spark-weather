package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the cells of a drop say: where the scene behind it shows, and where the light is. */
class GlassDropRasterTest {
    private val sim = GlassDropSimulation(3).apply { resize(W, H) }
    private val raster = GlassDropRaster().apply { resize((W / CELL).toInt() + 1, (H / CELL).toInt() + 1) }

    private fun draw() = raster.draw(sim, CELL, 0f, 0f, hasLight = false, pullX = 0f, pullY = 0f)

    private fun at(xDp: Float, yDp: Float) = raster.map[(yDp / CELL).toInt() * raster.columns + (xDp / CELL).toInt()]

    private fun Int.shiftX() = (this and 0xFF) - 128
    private fun Int.shiftY() = (this shr 8 and 0xFF) - 128
    private fun Int.through() = this shr 16 and 0xFF
    private fun Int.kind() = this ushr 24
    private fun Int.isWater() = kind() in 1..127
    private fun Int.isIce() = kind() >= 128

    @Test
    fun aDryGlassIsEmpty() {
        draw()
        assertTrue(raster.map.all { it == 0 })
        assertTrue(raster.bottom < raster.top)
    }

    @Test
    fun aDropShowsTheSceneUpsideDownAndBackToFront() {
        sim.place(200f, 300f, 10f)
        draw()
        // Away from its middle a cell shows what lies on the other side of the middle
        var cells = 0
        var turned = 0
        var furthest = 0f
        for (row in raster.top..raster.bottom) {
            for (column in 0 until raster.columns) {
                val cell = raster.map[row * raster.columns + column]
                if (!cell.isWater() || cell.kind() == GlassDropRaster.GLINT) continue
                val x = (column + 0.5f) * CELL - 200f
                val y = (row + 0.5f) * CELL - 300f
                val out = kotlin.math.hypot(x, y)
                if (out < 4f || out > 8f) continue
                cells++
                val shownX = x + cell.shiftX() * GlassDropRaster.SHIFT_STEP_DP
                val shownY = y + cell.shiftY() * GlassDropRaster.SHIFT_STEP_DP
                if (shownX * x + shownY * y < 0f) turned++
                furthest = maxOf(furthest, kotlin.math.hypot(shownX, shownY))
            }
        }
        assertTrue("$cells", cells > 40)
        assertTrue("$turned of $cells", turned > cells * 0.85f)
        // And more of the scene than the drop covers
        assertTrue("$furthest", furthest > 10f)
        // In the very middle it looks straight through
        val middle = at(200f, 300f)
        assertTrue(kotlin.math.abs(middle.shiftX()) <= 8 && kotlin.math.abs(middle.shiftY()) <= 8)
    }

    @Test
    fun aDropHasOneGlintADarkSideAndABrightOne() {
        sim.place(200f, 300f, 10f)
        draw()
        var glint = 0
        var darkTowardsLight = 0
        var lightAway = 0
        for (row in raster.top..raster.bottom) {
            for (column in 0 until raster.columns) {
                val cell = raster.map[row * raster.columns + column]
                if (!cell.isWater()) continue
                val x = (column + 0.5f) * CELL - 200f
                val y = (row + 0.5f) * CELL - 300f
                // The light comes from the upper left
                val away = x * 0.6f + y * 0.8f
                if (cell.kind() == GlassDropRaster.GLINT) {
                    glint++
                    assertTrue("the glint is on the side of the light", away < 0f)
                } else {
                    if (cell.through() < 160 && away < 0f) darkTowardsLight++
                    if (cell.kind() > 40 && away > 0f) lightAway++
                }
            }
        }
        assertTrue("$glint", glint in 1..9)
        assertTrue("$darkTowardsLight", darkTowardsLight >= 3)
        assertTrue("$lightAway", lightAway >= 3)
    }

    @Test
    fun onlyTheRowsOfADropAreTouchedAndTheyAreClearedAgain() {
        sim.place(200f, 300f, 8f)
        draw()
        assertTrue(raster.top * CELL > 300f - 8f * 2.5f)
        assertTrue(raster.bottom * CELL < 300f + 8f * 2.5f)
        for (row in 0 until raster.rows) {
            if (row in raster.top..raster.bottom) continue
            for (column in 0 until raster.columns) assertEquals(0, raster.map[row * raster.columns + column])
        }
        sim.clear()
        draw()
        assertTrue(raster.map.all { it == 0 })
    }

    @Test
    fun aDropHalfOffTheGlassIsDrawnAsFarAsTheGlassGoes() {
        sim.place(1f, 1f, 9f)
        sim.place(W - 1f, H - 1f, 9f)
        draw()
        assertTrue(at(2f, 2f).isWater())
        assertTrue(at(W - 2f, H - 2f).isWater())
    }

    @Test
    fun aSnowflakeHasSixArmsOfIce() {
        sim.snowHit(200f, 300f, 1f)
        sim.step(0.3f, 0f, 0f)
        sim.step(0.3f, 0f, 0f)
        draw()
        var ice = 0
        var left = 0
        var right = 0
        val middle = (200f / CELL).toInt()
        for (row in raster.top..raster.bottom) {
            for (column in 0 until raster.columns) {
                if (!raster.map[row * raster.columns + column].isIce()) continue
                ice++
                if (column < middle) left++ else if (column > middle) right++
            }
        }
        assertTrue("$ice", ice >= 20)
        assertEquals("as much ice on the left as on the right", left, right)
        // Thin: far fewer cells than the circle around it
        val arm = sim.flakeArm[0] / CELL
        assertTrue("$ice of ${(3.14f * arm * arm).toInt()}", ice < 3.14f * arm * arm * 0.6f)
    }

    @Test
    fun aSmallBeadIsStillDrawn() {
        sim.place(100f, 100f, 1.2f)
        draw()
        assertTrue(raster.bottom >= raster.top)
        assertTrue(at(100f, 100f) != 0)
    }

    private companion object {
        const val W = 393f
        const val H = 786f

        /** The default Pixel Size on a 440 dpi screen. */
        const val CELL = 5f / 2.75f
    }
}
