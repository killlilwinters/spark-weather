package com.sparkweather.core.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WeatherMapTest {
    private fun grid(
        columns: Int,
        rows: Int,
        hours: Int,
        level: Int = 0,
        values: Map<GridVariable, FloatArray>
    ) = WeatherGrid(level, 2, 3, columns, rows, 1000L, hours, 0L, values)

    @Test
    fun mercatorMatchesKnownTilesAndRoundTrips() {
        // Kyiv is in tile 6/37/21 of the standard scheme
        assertEquals(37, (WebMercator.x(30.52) * 64).toInt())
        assertEquals(21, (WebMercator.y(50.45) * 64).toInt())
        assertEquals(0.5, WebMercator.y(0.0), 1e-12)
        assertEquals(0.0, WebMercator.y(WebMercator.MAX_LATITUDE), 1e-9)
        for (lat in -85..85 step 5) {
            assertEquals(lat.toDouble(), WebMercator.latitude(WebMercator.y(lat.toDouble())), 1e-9)
        }
        for (lon in -180..179 step 7) {
            assertEquals(lon.toDouble(), WebMercator.longitude(WebMercator.x(lon.toDouble())), 1e-9)
        }
    }

    @Test
    fun mercatorWrapsAcrossTheAntimeridian() {
        assertEquals(-179.0, WebMercator.longitude(WebMercator.x(181.0)), 1e-9)
        val fiji = WebMercator.x(178.0)
        val samoa = WebMercator.x(-172.0)
        assertEquals(10.0 / 360.0, WebMercator.nearestCopy(samoa, fiji) - fiji, 1e-12)
    }

    @Test
    fun spatialInterpolationIsBilinearAndNeverGuesses() {
        val values = floatArrayOf(0f, 10f, 20f, 30f, 40f, Float.NaN)
        assertEquals(20f, bilinear(values, 0, 3, 2, 0.5, 0.5), 1e-4f)
        assertEquals(10f, bilinear(values, 0, 3, 2, 1.0, 0.0), 1e-4f)
        assertTrue(bilinear(values, 0, 3, 2, 1.5, 0.5).isNaN())
        assertTrue(bilinear(values, 0, 3, 2, -0.1, 0.5).isNaN())
        assertTrue(bilinear(values, 0, 3, 2, 2.1, 0.5).isNaN())
    }

    @Test
    fun gridSamplesInWorldCoordinates() {
        val g = grid(2, 2, 2, values = mapOf(GridVariable.TEMPERATURE_C to floatArrayOf(0f, 4f, 8f, 12f, 10f, 14f, 18f, 22f)))
        val x = 2.5 / WeatherGrid.POINTS_PER_TILE
        val y = 3.5 / WeatherGrid.POINTS_PER_TILE
        assertEquals(6f, g.sample(GridVariable.TEMPERATURE_C, x, y, 1000 * 3600.0), 1e-4f)
        assertEquals(11f, g.sample(GridVariable.TEMPERATURE_C, x, y, 1000.5 * 3600), 1e-4f)
        assertTrue(g.sample(GridVariable.TEMPERATURE_C, x, y, 1001.5 * 3600).isNaN())
        assertTrue(g.sample(GridVariable.EUROPEAN_AQI, x, y, 1000 * 3600.0).isNaN())
        assertNull(g.slice(GridVariable.WIND_U, 0))
    }

    @Test
    fun windAcrossNorthStaysNortherly() {
        // 350 and 10 degrees: averaging angles would give 180, the exact opposite
        val g = grid(
            2, 1, 1,
            values = mapOf(
                GridVariable.WIND_U to floatArrayOf(windU(5f, 350f), windU(5f, 10f)),
                GridVariable.WIND_V to floatArrayOf(windV(5f, 350f), windV(5f, 10f))
            )
        )
        val u = g.sample(GridVariable.WIND_U, 2.5 / WeatherGrid.POINTS_PER_TILE, 3.0 / WeatherGrid.POINTS_PER_TILE, 1000 * 3600.0)
        val v = g.sample(GridVariable.WIND_V, 2.5 / WeatherGrid.POINTS_PER_TILE, 3.0 / WeatherGrid.POINTS_PER_TILE, 1000 * 3600.0)
        val from = windFromDegrees(u, v)
        assertTrue("from $from", from < 0.01f || from > 359.99f)
        assertEquals(4.92f, windSpeed(u, v), 0.01f)
    }

    @Test
    fun windDirectionRoundTrips() {
        // From the east means blowing west
        assertEquals(-3f, windU(3f, 90f), 1e-4f)
        assertEquals(0f, windV(3f, 90f), 1e-4f)
        for (degrees in 0 until 360 step 15) {
            assertEquals(degrees.toFloat(), windFromDegrees(windU(7f, degrees.toFloat()), windV(7f, degrees.toFloat())), 0.01f)
        }
    }

    @Test
    fun timeInterpolation() {
        assertEquals(TimeSample(0, 1, 0f), TimeSample.at(1000, 3, 1000 * 3600.0))
        assertEquals(TimeSample(1, 2, 0.25f), TimeSample.at(1000, 3, 1001.25 * 3600))
        assertEquals(TimeSample(2, 2, 0f), TimeSample.at(1000, 3, 1002 * 3600.0))
        assertNull(TimeSample.at(1000, 3, 999.9 * 3600))
        assertNull(TimeSample.at(1000, 3, 1002.1 * 3600))

        val series = PointSeries(1000, 3, 0, listOf(GridVariable.TEMPERATURE_C), floatArrayOf(1f, 3f, Float.NaN))
        assertEquals(2f, series.value(GridVariable.TEMPERATURE_C, 1000.5 * 3600), 1e-4f)
        assertTrue(series.value(GridVariable.TEMPERATURE_C, 1001.5 * 3600).isNaN())
        assertTrue(series.value(GridVariable.WIND_U, 1000.5 * 3600).isNaN())
        assertTrue(series.atStep(0, 999).isNaN())
    }

    @Test
    fun hourlyPrecipitationIsCentredOnTheHourItCovers() {
        // 2 mm fell between 1000 and 1001, stamped 1001: half past shows exactly that value
        val series = PointSeries(1000, 3, 0, listOf(GridVariable.PRECIPITATION_MM), floatArrayOf(0f, 2f, 0f))
        val time = WeatherMapLayer.PRECIPITATION.sampleTime(1000.5 * 3600)
        assertEquals(2f, series.value(GridVariable.PRECIPITATION_MM, time), 1e-4f)
        assertEquals(1000.5 * 3600, WeatherMapLayer.WIND.sampleTime(1000.5 * 3600), 0.0)
    }

    @Test
    fun quarterHoursAreSampledOnTheirOwnSteps() {
        val rate = GridVariable.PRECIPITATION_MM
        val series = PointSeries(4000, 3, 0, listOf(rate), floatArrayOf(0f, 4f, 0f), QUARTER_SEC)
        // Stamped 4001: fell in the quarter before it, so its middle is 7.5 minutes earlier
        val middle = 4000.5 * QUARTER_SEC
        assertEquals(4f, series.value(rate, WeatherMapLayer.PRECIPITATION.sampleTime(middle, QUARTER_SEC)), 1e-4f)
        assertTrue(series.value(rate, 4002.5 * QUARTER_SEC).isNaN())
        assertTrue(series.hasValues)
        assertFalse(PointSeries(4000, 1, 0, listOf(rate), floatArrayOf(Float.NaN), QUARTER_SEC).hasValues)
    }

    @Test
    fun snowFractionUsesWaterEquivalent() {
        assertEquals(1f, snowFraction(1f, 0.7f), 1e-4f)
        assertEquals(0.5f, snowFraction(2f, 0.7f), 1e-4f)
        assertEquals(0f, snowFraction(2f, 0f), 0f)
        assertTrue(snowFraction(Float.NaN, 0f).isNaN())
    }

    @Test
    fun refinementKeepsPointsStaysInRangeAndLeavesGapsEmpty() {
        val coarse = floatArrayOf(0f, 0f, 10f, 0f, 0f, 20f, 5f, 1f, 3f)
        val fine = refineGrid(coarse, 3, 3, 4)
        assertEquals(81, fine.size)
        for (r in 0..2) for (c in 0..2) assertEquals(coarse[r * 3 + c], fine[r * 4 * 9 + c * 4], 1e-4f)
        assertTrue(fine.all { it in 0f..20f })

        val flat = refineGrid(FloatArray(9) { 7f }, 3, 3, 4)
        assertTrue(flat.all { abs(it - 7f) < 1e-4f })

        val gap = refineGrid(floatArrayOf(1f, 1f, 1f, 1f, 1f, Float.NaN), 3, 2, 2)
        assertEquals(1f, gap[0], 0f)
        assertTrue(gap[4].isNaN())
    }

    @Test
    fun rampPositionsAndColours() {
        val ramp = MapRamp(listOf(0f to 0xFF000000, 1f to 0xFF640000, 11f to 0xFFC80000))
        assertEquals(0f, ramp.position(-5f), 0f)
        assertEquals(0.5f, ramp.position(1f), 1e-4f)
        assertEquals(0.75f, ramp.position(6f), 1e-4f)
        assertEquals(1f, ramp.position(99f), 0f)
        assertTrue(ramp.position(Float.NaN).isNaN())
        assertArrayEquals(
            intArrayOf(0xFF000000.toInt(), 0xFF320000.toInt(), 0xFF640000.toInt(), 0xFF960000.toInt(), 0xFFC80000.toInt()),
            ramp.steps(5)
        )
    }

    @Test
    fun thunderstormsAreTheWmoCodesFrom95() {
        for (code in listOf(95, 96, 97, 99)) assertTrue("$code", isThunderstormCode(code))
        for (code in listOf(0, 3, 61, 65, 82, 86, 94, 100)) assertTrue("$code", !isThunderstormCode(code))
        assertEquals(1f, thunderOf(95f), 0f)
        assertEquals(0f, thunderOf(63f), 0f)
        assertTrue("no code is not a clear sky", thunderOf(Float.NaN).isNaN())
    }

    @Test
    fun aPointOfTheGridIsReadBetweenItsHours() {
        val g = grid(2, 2, 2, values = mapOf(GridVariable.THUNDER to floatArrayOf(0f, 1f, 0f, 0f, 1f, 1f, Float.NaN, 0f)))
        assertEquals(1f, g.at(GridVariable.THUNDER, 1, 0, 1000 * 3600.0), 0f)
        assertEquals(0.5f, g.at(GridVariable.THUNDER, 0, 0, 1000.5 * 3600), 1e-4f)
        assertTrue(g.at(GridVariable.THUNDER, 0, 1, 1000.5 * 3600).isNaN())
        assertTrue(g.at(GridVariable.THUNDER, 2, 0, 1000 * 3600.0).isNaN())
        assertTrue(g.at(GridVariable.WIND_U, 0, 0, 1000 * 3600.0).isNaN())
        assertTrue(g.at(GridVariable.THUNDER, 0, 0, 990 * 3600.0).isNaN())
        assertTrue(g.exceeds(GridVariable.THUNDER, 0.5f))
        assertTrue(!g.exceeds(GridVariable.THUNDER, 1f))
        assertTrue(!g.exceeds(GridVariable.WIND_U, 0f))
    }
}
