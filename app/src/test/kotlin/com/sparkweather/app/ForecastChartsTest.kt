package com.sparkweather.app

import com.sparkweather.app.detail.mixArgb
import com.sparkweather.core.model.DailyForecastItem
import com.sparkweather.core.model.DayHours
import com.sparkweather.core.model.HourlyForecastItem
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.SunEvent
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastChartsTest {
    private val rain = ForecastChartStyle.RAIN
    private val snow = ForecastChartStyle.SNOW

    private fun CellRaster.at(x: Int, y: Int) = pixels[y * width + x]
    private fun CellRaster.column(x: Int, colour: Int) = (0 until height).count { at(x, it) == colour }

    private fun hour(epochSec: Long, time: String = "x") =
        HourlyForecastItem(time, 0, 0, "None", 1, 2, 0f, HourlyIconKind.CLOUDY, epochSec = epochSec)

    private fun day(low: Int, high: Int) =
        DailyForecastItem("Mon", 0, 0, 0f, low, high, 1, 2, HourlyIconKind.CLOUDY)

    @Test
    fun theLineUnderTheTemperatureSaysWhatMattersMore() {
        val en = TestAppStrings.english()
        assertEquals("Feels Like: -3°", HeaderText.second(0, -3, "Cloudy", useFahrenheit = false, strings = en))
        assertEquals("Feels Like: 33°", HeaderText.second(30, 33, "Clear", useFahrenheit = false, strings = en))
        assertEquals("Cloudy", HeaderText.second(0, -2, "Cloudy", useFahrenheit = false, strings = en))
        // Three degrees Celsius, whatever unit is shown
        assertEquals("Cloudy", HeaderText.second(0, -2, "Cloudy", useFahrenheit = true, strings = en))
    }

    @Test
    fun sunriseAndSunsetStandAfterTheirHour() {
        val hours = List(4) { hour(3600L * (it + 10)) }
        val events = listOf(SunEvent(3600L * 11 + 60, true), SunEvent(3600L * 30, false), SunEvent(3600L * 13, false))
        val strip = stripOf(hours, events, nowSec = 3600L * 10 + 600)
        assertEquals("HHSHHS", strip.joinToString("") { if (it is StripItem.Hour) "H" else "S" })
    }

    @Test
    fun aSunriseThatHasPassedIsLeftOut() {
        val events = listOf(SunEvent(3600L * 10 + 60, true))
        assertEquals(1, stripOf(listOf(hour(3600L * 10)), events, nowSec = 3600L * 10 + 120).size)
        assertEquals(2, stripOf(listOf(hour(3600L * 10)), events, nowSec = 3600L * 10).size)
        assertEquals("no times known", 1, stripOf(listOf(hour(0)), listOf(SunEvent(60, true)), nowSec = 0).size)
    }

    @Test
    fun clockTimesAreInTheCitysZone() {
        val noon = 1_798_200_000L // 12:00 UTC
        assertEquals("12:00PM", clockLabel(noon, ZoneId.of("UTC"), is24Hour = false))
        assertEquals("9:00PM", clockLabel(noon, ZoneId.of("Asia/Tokyo"), is24Hour = false))
        assertEquals("12:00AM", clockLabel(noon + 12 * 3600, ZoneId.of("UTC"), is24Hour = false))
        assertEquals("5:30PM", clockLabel(noon, ZoneId.of("Asia/Kolkata"), is24Hour = false))
    }

    @Test
    fun intensityFillsAThirdForEachDegree() {
        assertEquals(0f, ForecastChartMath.intensity(0f), 0f)
        assertEquals(1f / 3f, ForecastChartMath.intensity(2.5f), 1e-4f)
        assertEquals(2f / 3f, ForecastChartMath.intensity(7.6f), 1e-4f)
        assertEquals(1f, ForecastChartMath.intensity(25f), 1e-4f)
        assertEquals(1f, ForecastChartMath.intensity(300f), 1e-4f)
        val steps = List(200) { ForecastChartMath.intensity(it * 0.2f) }
        assertEquals(steps.sorted(), steps)
    }

    @Test
    fun aCalmDayDoesNotFillTheWindChart() {
        assertEquals(8f, ForecastChartMath.windScale(emptyList()), 0f)
        assertEquals(8f, ForecastChartMath.windScale(listOf(2f, 3f)), 0f)
        assertEquals(21f, ForecastChartMath.windScale(listOf(2f, 21f)), 0f)
    }

    @Test
    fun valuesBetweenHoursAreInterpolated() {
        val values = listOf(2f, 4f, 0f)
        assertEquals(2f, ForecastChartMath.at(values, -1f), 0f)
        assertEquals(3f, ForecastChartMath.at(values, 0.5f), 0f)
        assertEquals(1f, ForecastChartMath.at(values, 1.75f), 0f)
        assertEquals(0f, ForecastChartMath.at(values, 9f), 0f)
        assertEquals(0f, ForecastChartMath.at(emptyList(), 1f), 0f)
    }

    @Test
    fun slotsFillFromTheBottomByIntensity() {
        val raster = CellRaster(300, 68, 1f)
        raster.precipSlots(listOf(0f, 2.5f, 25f, 25f, 0.01f), listOf(false, false, false, true, false))
        fun middle(i: Int) = raster.cells(ForecastChartStyle.slotLeft(i)) + 18
        assertEquals("dry", 0, raster.column(middle(0), rain))
        assertEquals("light", 19, raster.column(middle(1), rain))
        assertTrue("heavy, but for its guides", raster.column(middle(2), rain) >= 56)
        assertTrue("snow is white", raster.column(middle(3), snow) >= 56)
        assertEquals("a trace is still seen", 3, raster.column(middle(4), rain))
    }

    @Test
    fun theBarOfThisHourIsOutlined() {
        val hours = DayHours(precipMm = List(12) { if (it == 3) 50f else 0f }, isSnow = List(12) { false }, isDay = List(12) { it in 4..8 })
        val plain = CellRaster(106, 24, 1f).apply { dayBars(hours, -1) }
        assertEquals(0, plain.pixels.count { it == snow })
        assertEquals("full", 24, plain.column(plain.cells(ForecastChartStyle.BAR_PITCH * 3) + 3, rain))
        assertEquals(ForecastChartStyle.DAYLIGHT, plain.at(plain.cells(ForecastChartStyle.BAR_PITCH * 5) + 3, 12))
        val now = CellRaster(106, 24, 1f).apply { dayBars(hours, 11) }
        val left = now.cells(ForecastChartStyle.BAR_PITCH * 11)
        assertEquals(snow, now.at(left, 12))
        assertNotEquals(snow, now.at(left + 3, 12))
    }

    @Test
    fun chartsWithoutHoursStayEmptyAndDoNotFail() {
        CellRaster(106, 24, 1f).apply { dayWind(DayHours(), 8f, 0.5f) }.also { r ->
            assertTrue(r.pixels.none { it == snow })
        }
        CellRaster(106, 24, 1f).apply { dayBars(DayHours(), 0) }
        CellRaster(300, 37, 1f).apply { windStrip(emptyList(), emptyList(), 0f) }.also { r ->
            assertTrue(r.pixels.all { it == 0 })
        }
    }

    @Test
    fun theWindLineIsUnbrokenAfterNow() {
        val raster = CellRaster(300, 37, 1f).apply { windStrip(listOf(1f, 8f, 1f, 6f, 2f), listOf(3f, 12f, 3f, 9f, 5f), 1f) }
        val now = raster.cells(ForecastChartStyle.columnCentre(1f))
        for (x in now + 6 until 300) {
            assertTrue("x=$x", (0 until 37).count { raster.at(x, it) ushr 24 == 255 } >= 4)
        }
        assertTrue("dashed before", (0 until now - 6).any { x -> (0 until 37).none { raster.at(x, it) ushr 24 == 255 } })
        assertEquals("dot", snow, raster.at(now, (0 until 37).first { raster.at(now, it) == snow }))
    }

    @Test
    fun aDaysBarLiesOnTheScaleOfAllDays() {
        val scale = TemperatureScale.of(listOf(day(0, 5), day(-5, 2)), nowC = 1)
        assertEquals(0f, scale.share(-5), 0f)
        assertEquals(1f, scale.share(5), 0f)
        assertEquals(0.6f, scale.share(1), 1e-4f)
        // Colder now than any forecast low: the scale makes room
        assertEquals(0f, TemperatureScale.of(listOf(day(0, 5)), nowC = -3).share(-3), 0f)
        assertEquals(0f, TemperatureScale.of(listOf(day(4, 4)), nowC = 4).share(4), 0f)
    }

    @Test
    fun theDotOfNowStandsInAGap() {
        val track = 0x33FFFFFF
        val raster = CellRaster(100, 6, 1f).apply {
            temperatureBar(0.2f, 0.8f, 0.5f, track) { mixArgb(0xFF00FF00.toInt(), 0xFFFFFF00.toInt(), it) }
        }
        assertEquals(track, raster.at(10, 3))
        assertEquals(snow, raster.at(50, 3))
        assertEquals("gap", 0, raster.at(45, 3))
        assertEquals("gap", 0, raster.at(54, 3))
        assertEquals(255, raster.at(40, 3) ushr 24)
        // At either end the dot stays inside
        for (now in listOf(0f, 1f)) {
            val edge = CellRaster(100, 6, 1f).apply { temperatureBar(0f, 1f, now, track) { track } }
            assertEquals(6, (0 until 100).count { edge.at(it, 3) == snow })
        }
    }

    @Test
    fun aRangeOfOneDegreeIsStillSeen() {
        val raster = CellRaster(100, 6, 1f).apply { temperatureBar(1f, 1f, null, 0) { rain } }
        assertEquals(12, (0 until 100).count { raster.at(it, 3) == rain })
    }
}
