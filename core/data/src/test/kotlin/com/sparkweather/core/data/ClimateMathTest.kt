package com.sparkweather.core.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ClimateMathTest {
    private fun chunk(from: LocalDate, to: LocalDate, value: (LocalDate) -> Triple<Float?, Float?, Float?>): DailyChunk {
        val values = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.map(value).toList()
        return DailyChunk(from.toEpochDay(), values.map { it.first }, values.map { it.second }, values.map { it.third })
    }

    @Test
    fun percentileInterpolatesBetweenRanks() {
        val values = (10 downTo 0).map { it.toFloat() }
        assertEquals(0f, percentile(values, 0f), 0f)
        assertEquals(1f, percentile(values, 10f), 0f)
        assertEquals(9f, percentile(values, 90f), 0f)
        assertEquals(1.3f, percentile(listOf(1f, 4f), 10f), 0.001f)
        assertEquals(7f, percentile(listOf(7f), 90f), 0f)
    }

    @Test
    fun historyRoundTripsIncludingGaps() {
        val original = DailyChunk(10L, listOf(-12.3f, null), listOf(null, 0f), listOf(45.6f, 0.1f))
        val decoded = DailyChunk.decode(original.encode())
        assertEquals(10L, decoded.firstEpochDay)
        assertEquals(original.high, decoded.high)
        assertEquals(original.low, decoded.low)
        assertEquals(original.precip, decoded.precip)
    }

    @Test
    fun normalsUseTheWindowAndRunningTotals() {
        // Highs equal the day of December (else 100), one millimetre a day.
        val history = DailyHistory(
            listOf(
                chunk(LocalDate.of(2000, 1, 1), LocalDate.of(2001, 12, 31)) {
                    val high = if (it.monthValue == 12) it.dayOfMonth.toFloat() else 100f
                    Triple(high, high - 10f, 1f)
                }
            )
        )
        val normals = dayNormals(history, LocalDate.of(2026, 12, 15))

        assertEquals(2000, normals.firstYear)
        assertEquals(2001, normals.lastYear)
        // 8..22 December only.
        assertEquals(15f, normals.avgHighC, 0.001f)
        assertEquals(5f, normals.avgLowC, 0.001f)
        assertTrue(normals.normalHighC in 20f..22f)
        assertTrue(normals.normalLowC in -2f..0f)
        assertEquals(30, normals.average30DaysMm.size)
        assertEquals(1f, normals.average30DaysMm.first(), 0.001f)
        assertEquals(30f, normals.average30DaysMm.last(), 0.001f)
        // Goes on by a millimetre a day, in both years even though the last one runs into a new year
        assertEquals(List(10) { 31f + it }, normals.averageAheadMm)
        assertEquals(12, normals.months.size)
        assertEquals(31f, normals.months[0].avgPrecipMm, 0.001f)
        assertEquals((29f + 28f) / 2, normals.months[1].avgPrecipMm, 0.001f)
    }

    @Test
    fun missingDaysAreNotCountedAsDry() {
        val history = DailyHistory(
            listOf(
                chunk(LocalDate.of(2000, 1, 1), LocalDate.of(2001, 12, 31)) {
                    Triple(1f, 0f, if (it == LocalDate.of(2001, 12, 1)) null else 2f)
                }
            )
        )
        val normals = dayNormals(history, LocalDate.of(2026, 12, 15))
        // 2001 lacks a day of the window, so only 2000 counts; December 2001 is not complete either.
        assertEquals(60f, normals.average30DaysMm.last(), 0.001f)
        assertEquals(62f, normals.months[11].avgPrecipMm, 0.001f)
    }

    @Test
    fun capturedArchiveDecodes() {
        val daily = testJson.decodeFromString<ArchiveDailyDto>(fixture("archive_kyiv_daily.json")).daily
        assertEquals(36, daily.time.size)
        val history = DailyHistory(
            listOf(DailyChunk(LocalDate.parse(daily.time.first()).toEpochDay(), daily.high, daily.low, daily.precip))
        )
        assertEquals(daily.high[0]!!, history.high(LocalDate.of(2024, 12, 1))!!, 0.001f)
        assertNull(history.high(LocalDate.of(2025, 2, 1)))
    }

    @Test
    fun recentTotalsCountOnlyElapsedHoursOfToday() {
        val dto = testJson.decodeFromString<RecentPrecipDto>(fixture("recent_kyiv.json"))
        val today = LocalDate.of(2026, 12, 25)
        val totals = recentTotals(dto, today, CAPTURED_AT_MS)

        assertEquals(30, totals.size)
        totals.zipWithNext { a, b -> assertTrue(b >= a) }
        val daily = dto.daily.precip
        val todayIndex = daily.lastIndex
        val earlier = daily.subList(todayIndex - 29, todayIndex).sumOf { it!!.toDouble() }
        // 04:44 local: hourly values stamped 01:00 to 04:00.
        val todayStart = dto.daily.time.last()
        val soFar = dto.hourly.time.indices
            .filter { dto.hourly.time[it] > todayStart && dto.hourly.time[it] <= todayStart + 4 * 3600 }
            .sumOf { dto.hourly.precip[it]!!.toDouble() }
        assertEquals(earlier + soFar, totals.last().toDouble(), 0.01)
        assertTrue(soFar < daily.last()!!)
    }

    @Test
    fun runningTotalsAreEmptyWhenADayIsMissing() {
        val today = LocalDate.of(2026, 12, 25)
        assertEquals(30f, runningTotals(today) { 1f }.last(), 0.001f)
        assertEquals(emptyList<Float>(), runningTotals(today) { if (it == today.minusDays(9)) null else 1f })
    }

    @Test
    fun missingYearsAreSplitIntoTwentyYearBlocks() {
        assertEquals(listOf(1970..1989, 1990..2009, 2010..2025), missingYearRanges(1970..2025, emptySet()))
        assertEquals(listOf(2026..2026), missingYearRanges(1970..2026, (1970..2025).toSet()))
        assertEquals(listOf(1990..2009), missingYearRanges(1970..2025, ((1970..1989) + (2010..2025)).toSet()))
    }

    @Test
    fun hourlyBandReadsHoursAtTheCurrentOffset() {
        // Temperature equals the local hour at +02:00 in both years.
        val today = LocalDate.of(2026, 12, 25)
        val years = listOf(2000, 2001).associateWith { year ->
            val (start, end) = bandRange(today, year)
            val first = start.toEpochDay() * 86_400 - 7200
            val count = ((end.toEpochDay() - start.toEpochDay() + 1) * 24).toInt()
            HourlyTempDto(HourlyTempDto.Hourly(List(count) { first + it * 3600L }, List(count) { (it % 24).toFloat() }))
        }
        val block = hourlyBandBlock(today, 2001, 7200, years)
        assertEquals(31, block.days.size)
        val expected = FloatArray(24) { it.toFloat() }
        assertArrayEquals(expected, block.days.getValue("2026-12-25").p10.toFloatArray(), 0f)
        assertArrayEquals(expected, block.days.getValue("2027-01-24").p90.toFloatArray(), 0f)
    }

    @Test
    fun capturedHourlyArchiveMakesBands() {
        val dto = testJson.decodeFromString<HourlyTempDto>(fixture("archive_kyiv_hourly.json"))
        val block = hourlyBandBlock(LocalDate.of(2026, 12, 25), 2024, 7200, mapOf(2024 to dto))
        val band = block.days.getValue("2026-12-25")
        assertEquals(24, band.p10.size)
        band.p10.zip(band.p90).forEach { (low, high) -> assertTrue(low <= high) }
    }
}
