package com.sparkweather.app.widget

import com.sparkweather.app.TestAppStrings
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.core.model.DistanceUnit
import com.sparkweather.core.model.HourlyIconKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TileContentTest {
    private val strings = TestAppStrings.english()
    private val units = UnitFormat(strings)

    private fun hours(vararg mm: Float, isSnow: Boolean = false) =
        mm.mapIndexed { i, it -> HourReading("${i + 1}PM", 10, HourlyIconKind.CLOUDY, it, isSnow) }

    private fun sentence(hours: List<HourReading>) = fallSentence(hours, strings) { "${it + 1}PM" }

    @Test
    fun rainIsAnnouncedByTheHourAndNeverMoreExactly() {
        assertEquals("Rain until 3PM", sentence(hours(1f, 2f, 0f, 0f)))
        assertEquals("Snow from 3PM", sentence(hours(0f, 0f, 1f, 1f, isSnow = true)))
        assertNull("dry", sentence(hours(0f, 0f, 0f, 0f, 0f)))
        assertNull("far off", sentence(hours(0f, 0f, 0f, 0f, 0f, 2f)))
        assertNull("no end in sight", sentence(hours(*FloatArray(24) { 1f })))
    }

    @Test
    fun aHeightAndItsRangeHaveTheSameDecimals() {
        assertEquals("0.80 m" to "0.72–3.18 m", units.waveHeightAndRange(0.8f, 0.72f, 3.18f))
        assertEquals("1.00 m" to "1.00 m", units.waveHeightAndRange(1f, 1f, 1f))
        assertEquals("0 m" to "0–0.04 m", units.waveHeightAndRange(0f, 0f, 0.04f))
        val feet = UnitFormat(strings, distance = DistanceUnit.MI).waveHeightAndRange(0.8f, 0.3048f, 3.18f)
        assertEquals("2.6 ft" to "1.0–10.4 ft", feet)
    }

    @Test
    fun aPollutantFillsItsBarByTheBandsOfTheIndex() {
        val bands = floatArrayOf(10f, 20f, 25f, 50f, 75f)
        assertEquals(listOf(0f, 0.1f, 0.2f, 0.4f, 0.6f, 1f, 1f), listOf(0f, 5f, 10f, 20f, 25f, 75f, 900f).map { Pollutant.shareOf(bands, it) })
    }

    @Test
    fun whatIsNotKnownIsNeverInvented() {
        val known = InventedWeather.clear
        val snapshot = known.copy(
            airQuality = null,
            current = known.current.copy(uvIndex = null, humidityPct = null, visibilityKm = null, pressureHpa = null, windSpeedMs = null, feelsLikeC = null)
        )
        val weather = InventedWeather.content(snapshot, normals = null)
        val reader = TileReader(weather.reading, units, weather.nowMs, false, null)
        listOf(TileMetric.UV, TileMetric.HUMIDITY, TileMetric.VISIBILITY, TileMetric.PRESSURE, TileMetric.WIND, TileMetric.FEELS_LIKE, TileMetric.AIR_QUALITY).forEach {
            assertTrue("$it: ${reader.read(it).value}", "--" in reader.read(it).value)
        }
    }

    @Test
    fun hillsVanishOneByOneAsTheAirGetsThicker() {
        val columns = 120
        val rows = 60
        val sky = IntArray(columns * rows) { 0xFF3070B0.toInt() }
        // How much of the picture differs from bare haze
        fun contrast(km: Float): Double {
            val land = HillsInHaze(km, dp = 0.5f, seed = 4, isDay = true).paint(sky, columns, rows)
            val seen = land.filter { it != 0 }
            val haze = seen.groupingBy { it }.eachCount().keys.maxBy { WidgetGround.luminance(it) }
            return seen.sumOf { (WidgetGround.luminance(haze) - WidgetGround.luminance(it)).toDouble() } / (columns * rows)
        }
        val seen = listOf(0.2f, 1f, 4f, 16f, 60f).map(::contrast)
        assertEquals("$seen", seen.sorted(), seen)
        assertTrue("$seen", seen.first() < seen.last() / 3)
        val again = HillsInHaze(16f, 0.5f, 4, true)
        assertTrue(again.paint(sky, columns, rows).contentEquals(HillsInHaze(16f, 0.5f, 4, true).paint(sky, columns, rows)))
    }
}
