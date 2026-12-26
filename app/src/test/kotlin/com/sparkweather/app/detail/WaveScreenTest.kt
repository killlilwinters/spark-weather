package com.sparkweather.app.detail

import com.sparkweather.app.TestAppStrings
import com.sparkweather.core.model.DistanceUnit
import com.sparkweather.core.model.WaveForecast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class WaveScreenTest {
    private fun forecast(date: LocalDate): WaveForecast {
        val first = date.minusDays(1).atStartOfDay(ZoneOffset.UTC).toEpochSecond()
        return WaveForecast(0L, first, List(168) { it.toFloat() })
    }

    @Test fun fiveLocalDatesStartAtTheCoastNotAtUtcMidnight() {
        val today = LocalDate.of(2026, 12, 30)
        val data = forecast(today).detailDays("tokyo", ZoneId.of("Asia/Tokyo"), today)
        assertEquals(5, data.days.size)
        assertEquals(15f, data.days.first().hours.first().waveHeightM)
        assertEquals("2027-01-03", data.days.last().date)
        assertEquals(134f, data.days.last().hours.last().waveHeightM)
    }

    @Test fun fractionalZonesClipTheMidnightBarAndAlignTicksScrubbingAndNow() {
        val date = LocalDate.of(2026, 6, 1)
        val waves = forecast(date)
        for (name in listOf("Asia/Kolkata", "Asia/Kathmandu", "Australia/Adelaide")) {
            val zone = ZoneId.of(name)
            val start = date.atStartOfDay(zone).toEpochSecond()
            val day = waves.detailDays("coast", zone, date).days.first()
            val axis = WaveTimeline(day, zone)
            assertEquals(25, day.hours.size)
            assertEquals(start, day.hours.first().epochSec)
            assertEquals(waves.heightAt(start), day.hours.first().waveHeightM)
            assertEquals(0f, axis.now(start)!!, 0f)
            assertNull(axis.now(start + 86400))
            val ticks = axis.ticks(zone) { it.toString() }
            for (i in 0..3) assertEquals(axis.now(start + i * 21600L), ticks[i].at)
            for (minute in 0 until 1440) {
                val instant = start + minute * 60L
                val position = axis.now(instant)!!
                val bar = axis.bars.indexAt(position)
                assertEquals(waves.heightAt(instant), day.hours[bar].waveHeightM)
                assertEquals(bar, axis.bars.indexAt(axis.bars.centreAt(position)))
            }
            val periods = day.wavePeriods(zone)
            assertEquals(waves.heightAt(start + 4 * 3600 - 1), periods[0].high)
            assertEquals(periods[0].high, periods[1].low)
        }
    }

    @Test fun everyBarOfAFractionalDayKeepsAColumn() {
        val date = LocalDate.of(2026, 6, 1)
        val waves = forecast(date)
        val day = waves.detailDays("adelaide", ZoneId.of("Australia/Adelaide"), date).days.first()
        val bars = WaveTimeline(day, ZoneId.of("Australia/Adelaide")).bars
        val count = bars.values.size
        // The plot beside its axis, on phones 320 to 480 dp wide, from the finest to the coarsest cells
        for (plotDp in 220..400 step 5) for (cellPx in listOf(2f, 5f, 8f)) for (density in listOf(2f, 2.75f, 3.5f)) {
            val width = (plotDp * density / cellPx).toInt()
            var last = -1
            for (i in 0 until count) {
                val columns = barColumns(bars.edge(i) * width / count, bars.edge(i + 1) * width / count, width)
                assertFalse("$i of $width", columns.isEmpty())
                assertTrue("$i of $width", columns.first > last && columns.last < width)
                last = columns.last
            }
        }
    }

    @Test fun wholeHoursKeepTheBarsTheyHad() {
        assertEquals(1..3, barColumns(0f, 4f, 96))
        assertEquals(26..31, barColumns(24f, 32f, 192))
        assertEquals(1..1, barColumns(0f, 2f, 48))
        assertEquals(47..47, barColumns(47.6f, 48f, 48))
        assertEquals(47..47, barColumns(48f, 48f, 48))
    }

    @Test fun theAxisIsRoundInTheUnitItIsShownIn() {
        fun ticks(distance: DistanceUnit, highM: Float): List<String> {
            val units = UnitFormat(TestAppStrings.english(), distance = distance)
            return waveAxis(units, highM).ticks(units::shownWave).map { it.label }
        }
        assertEquals(listOf("0 m", "0.5 m", "1 m", "1.5 m", "2 m"), ticks(DistanceUnit.KM, 1.6f))
        assertEquals(listOf("0 ft", "2 ft", "4 ft", "6 ft"), ticks(DistanceUnit.MI, 1.6f))
        assertEquals("0.2 m", ticks(DistanceUnit.KM, 0f).last())
    }

    @Test fun repeatedAndSkippedHoursStayOnTheirLocalDay() {
        val zone = ZoneId.of("Europe/Sofia")
        for ((date, size) in listOf(LocalDate.of(2026, 3, 29) to 23, LocalDate.of(2026, 10, 25) to 25)) {
            val day = forecast(date).detailDays("varna", zone, date).days.first()
            assertEquals(size, day.hours.size)
            assertEquals(size, day.hours.distinctBy { it.epochSec }.size)
            val periods = day.wavePeriods(zone)
            assertEquals(6, periods.size)
            assertEquals((size - 20) * 3600L, periods.first().endSec - periods.first().startSec)
            assertEquals(day.hours.last().waveHeightM, periods.last().high)
        }
    }

    @Test fun periodsShowExtremesNotJustTheFirstReading() {
        val date = LocalDate.of(2026, 5, 1)
        val start = date.atStartOfDay(ZoneOffset.UTC).toEpochSecond()
        val waves = WaveForecast(0L, start, listOf(0.7f, null, 1.4f, 0f, null, null, null, null, 0.3f))
        val periods = waves.detailDays("test", ZoneOffset.UTC, date).days.first().wavePeriods(ZoneOffset.UTC)
        assertEquals(0f, periods.first().low)
        assertEquals(1.4f, periods.first().high)
        assertNull(periods[1].low)
        assertNull(periods[1].high)
        assertEquals(0.3f, periods[2].low)
        assertEquals(0.3f, periods[2].high)
    }

    @Test fun missingDaysAreNotSelectableAndMissingHoursStayEmpty() {
        val date = LocalDate.of(2026, 5, 1)
        val source = forecast(date)
        val waves = source.copy(metres = source.metres.mapIndexed { i, m -> if (i == 25 || i in 48..71) null else m })
        val data = waves.detailDays("test", ZoneOffset.UTC, date)
        assertEquals(listOf(0, 2, 3, 4), data.days.map { it.dayOffset })
        assertNull(data.days.first().hours[1].waveHeightM)
    }
}
