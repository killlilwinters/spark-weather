package com.sparkweather.app.map

import com.sparkweather.app.TestAppStrings
import com.sparkweather.app.compassShortRes
import com.sparkweather.core.data.GridWindow
import com.sparkweather.core.model.GridVariable
import com.sparkweather.core.model.WeatherGrid
import com.sparkweather.core.model.WebMercator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapGeometryTest {
    private val density = 2.75f
    private val kyiv = MapCamera(WebMercator.x(30.52), WebMercator.y(50.45), 5.15)

    private fun plate(camera: MapCamera) = PlateGeometry.around(camera, 1080f, 2160f, density, 4, 0.28f)

    @Test
    fun plateCoversTheScreenWithMargin() {
        val p = plate(kyiv)
        val halfX = 540 / pixelsPerWorld(kyiv.zoom, density)
        val halfY = 1080 / pixelsPerWorld(kyiv.zoom, density)
        assertTrue(p.left < kyiv.x - halfX && p.right > kyiv.x + halfX)
        assertTrue(p.top < kyiv.y - halfY && p.bottom > kyiv.y + halfY)
        assertTrue(p.columns in 270..460 && p.rows in 540..900)
    }

    @Test
    fun platesAtOneZoomShareTheSameGroundCells() {
        // A cell must cover the same ground before and after a new plate, or the map would twitch
        val a = plate(kyiv)
        val b = plate(kyiv.copy(x = kyiv.x + 0.00137, y = kyiv.y - 0.00071))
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
            val camera = kyiv.copy(zoom = tenths / 10.0)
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
    fun aForecastWithGapsNeverWipesOutOneWithout() {
        val rain = GridVariable.PRECIPITATION_MM
        fun grid(level: Int, column: Int, columns: Int, known: (Int) -> Boolean) = WeatherGrid(
            level, column, 100, columns, 10, startStep = 0, steps = 1, fetchedAtMs = 0,
            data = mapOf(rain to FloatArray(columns * 10) { if (known(it % columns)) 1f else Float.NaN })
        )
        val shown = grid(5, 200, 10) { true }
        // Moved aside at the same level, it still has all that was known
        assertTrue(grid(5, 205, 10) { it < 5 }.mayReplace(shown, rain, isFinal = false))
        // Closer in, its points are others: it waits until all are there, or no more will come
        fun closer(known: (Int) -> Boolean) =
            WeatherGrid(6, 404, 202, 10, 10, 0, 1, 0, mapOf(rain to FloatArray(100) { if (known(it % 10)) 1f else Float.NaN }))
        assertFalse(closer { it < 9 }.mayReplace(shown, rain, isFinal = false))
        assertTrue(closer { true }.mayReplace(shown, rain, isFinal = false))
        assertFalse(closer { it < 9 }.mayReplace(shown, rain, isFinal = true))
        // Unless what is shown lies elsewhere
        assertTrue(closer { it < 2 }.mayReplace(grid(5, 20, 10) { true }, rain, isFinal = false))
    }

    @Test
    fun compassNames() {
        val en = TestAppStrings.english()
        assertEquals("N", en.get(compassShortRes(359f)))
        assertEquals("ESE", en.get(compassShortRes(112.5f)))
        assertEquals("NNW", en.get(compassShortRes(337f)))
    }

    @Test
    fun theCardsPointsAreAmongThoseOfTheFullMap() {
        // Or opening the map would download the middle again
        val card = gridWindow(kyiv, 876f, 876f, density)
        val full = gridWindow(kyiv, 1080f, 2160f, density)
        assertEquals(full.level, card.level)
        assertTrue(card.firstColumn >= full.firstColumn && card.firstRow >= full.firstRow)
        assertTrue(card.firstColumn + card.columns <= full.firstColumn + full.columns)
        assertTrue(card.firstRow + card.rows <= full.firstRow + full.rows)
        assertTrue(full.columns * full.rows <= 330)
    }

    @Test
    fun withoutSparePointsTheWindowStillHoldsTheScreen() {
        val exact = gridWindow(kyiv, 1080f, 2160f, density, spare = 0)
        val wide = gridWindow(kyiv, 1080f, 2160f, density)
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
