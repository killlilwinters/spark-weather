package com.sunsetweather.app.map

import com.sunsetweather.core.data.GridWindow
import com.sunsetweather.core.model.WeatherGrid
import com.sunsetweather.core.model.WebMercator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapGeometryTest {
    private val density = 2.75f
    private val losAngeles = MapCamera(WebMercator.x(-118.24), WebMercator.y(34.05), 5.15)

    private fun plate(camera: MapCamera) = PlateGeometry.around(camera, 1080f, 2160f, density, 4, 0.28f)

    @Test
    fun plateCoversTheScreenWithMargin() {
        val p = plate(losAngeles)
        val halfX = 540 / pixelsPerWorld(losAngeles.zoom, density)
        val halfY = 1080 / pixelsPerWorld(losAngeles.zoom, density)
        assertTrue(p.left < losAngeles.x - halfX && p.right > losAngeles.x + halfX)
        assertTrue(p.top < losAngeles.y - halfY && p.bottom > losAngeles.y + halfY)
        assertTrue(p.columns in 270..460 && p.rows in 540..900)
    }

    @Test
    fun platesAtOneZoomShareTheSameGroundCells() {
        // A cell must cover the same ground before and after a new plate, or the map would twitch
        val a = plate(losAngeles)
        val b = plate(losAngeles.copy(x = losAngeles.x + 0.00137, y = losAngeles.y - 0.00071))
        assertEquals(a.cellsPerWorld, b.cellsPerWorld, 0.0)
        for (p in listOf(a, b)) {
            assertEquals(0, Math.floorMod(p.firstCellX, 8L))
            assertEquals(0, Math.floorMod(p.firstCellY, 8L))
        }
        val shift = (b.left - a.left) * a.cellsPerWorld
        assertEquals(shift, Math.rint(shift), 1e-6)
    }

    @Test
    fun plateWorksWestOfTheAntimeridian() {
        val p = plate(MapCamera(-0.01, 0.4, 5.0))
        assertTrue(p.left < -0.01 && p.right > -0.01)
        assertEquals(0, Math.floorMod(p.firstCellX, 8L))
    }

    @Test
    fun gridWindowHoldsTheScreenAndStaysModest() {
        for (tenths in 26..100) {
            val camera = losAngeles.copy(zoom = tenths / 10.0)
            val w = gridWindow(camera, 1080f, 2160f, density)
            val perWorld = WeatherGrid.pointsPerWorld(w.level)
            val halfX = 540 / pixelsPerWorld(camera.zoom, density)
            assertTrue(w.firstColumn.toDouble() / perWorld <= camera.x - halfX)
            assertTrue((w.firstColumn + w.columns - 1).toDouble() / perWorld >= camera.x + halfX)
            assertTrue("zoom $tenths asks for ${w.columns * w.rows}", w.columns * w.rows <= 400)
        }
    }

    @Test
    fun gridWindowIsKeptUntilTheScreenLeavesIt() {
        val held = GridWindow(5, 100, 50, 16, 29)
        assertTrue(held.stillServes(held))
        assertTrue(held.stillServes(held.copy(firstColumn = 101)))
        assertFalse(held.stillServes(held.copy(firstColumn = 102)))
        assertFalse(held.stillServes(held.copy(level = 6)))
        assertFalse(held.stillServes(held.copy(firstRow = 47)))
    }

    @Test
    fun compassNames() {
        assertEquals("N", compass(359f))
        assertEquals("ESE", compass(112.5f))
        assertEquals("NNW", compass(337f))
    }

    @Test
    fun theCardsPointsAreAmongThoseOfTheFullMap() {
        // Or opening the map would download the middle again
        val card = gridWindow(losAngeles, 876f, 876f, density)
        val full = gridWindow(losAngeles, 1080f, 2160f, density)
        assertEquals(full.level, card.level)
        assertTrue(card.firstColumn >= full.firstColumn && card.firstRow >= full.firstRow)
        assertTrue(card.firstColumn + card.columns <= full.firstColumn + full.columns)
        assertTrue(card.firstRow + card.rows <= full.firstRow + full.rows)
        assertTrue(full.columns * full.rows <= 330)
    }

    @Test
    fun withoutSparePointsTheWindowStillHoldsTheScreen() {
        val exact = gridWindow(losAngeles, 1080f, 2160f, density, spare = 0)
        val wide = gridWindow(losAngeles, 1080f, 2160f, density)
        assertEquals(wide.columns - 2, exact.columns)
        assertTrue(exact.stillServes(exact, spare = 0))
        assertTrue(wide.stillServes(exact, spare = 0))
        assertFalse(exact.stillServes(exact.copy(firstColumn = exact.firstColumn + 1), spare = 0))
    }

    @Test
    fun ditherHoldsEveryThresholdOnce() {
        val all = (0 until 64).map { mapBayer(it % 8, it / 8) }.sorted()
        all.forEachIndexed { i, value -> assertEquals(i / 64f, value, 1e-5f) }
    }
}
