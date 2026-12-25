package com.sparkweather.app.map

import com.sparkweather.app.TestAppStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MapPlaybackTest {
    private val berlin = ZoneId.of("Europe/Berlin")
    private fun at(hour: Int, minute: Int) =
        ZonedDateTime.of(2026, 12, 25, hour, minute, 0, 0, berlin).toEpochSecond().toDouble()

    @Test
    fun bothSpansStartNowAQuarterOfTheWayIn() {
        for (span in MapSpan.entries) {
            assertEquals(0.25f, span.fraction(0f), 1e-5f)
            assertEquals(0f, span.fraction(-span.pastHours), 1e-5f)
            assertEquals(1f, span.fraction(span.aheadHours), 1e-5f)
            assertEquals(0.37f, span.fraction(span.hourAt(0.37f)), 1e-5f)
        }
    }

    @Test
    fun aLoopHoldsOnNowThenRunsTwoHoursASecond() {
        val playback = MapPlayback()
        playback.advance(0.45f, MapSpan.TWELVE_HOURS)
        assertEquals(0f, playback.hourOffset, 1e-5f)
        playback.advance(1f, MapSpan.TWELVE_HOURS)
        assertEquals(2f, playback.hourOffset, 1e-4f)
        playback.advance(4.9f, MapSpan.TWELVE_HOURS)
        assertEquals(11.8f, playback.hourOffset, 1e-3f)
        playback.advance(0.2f, MapSpan.TWELVE_HOURS)
        assertEquals(0f, playback.hourOffset, 0f)
        playback.advance(0.2f, MapSpan.TWELVE_HOURS)
        assertEquals("holds again", 0f, playback.hourOffset, 0f)
    }

    @Test
    fun playingOnFromThePastPassesNow() {
        val playback = MapPlayback()
        playback.seek(-3f)
        playback.advance(2f, MapSpan.TWELVE_HOURS)
        assertEquals(1f, playback.hourOffset, 1e-4f)
    }

    @Test
    fun cardLabelsCountWholeHours() {
        val en = TestAppStrings.english()
        assertEquals("Now", cardTimeLabel(0f, en))
        assertEquals("Now", cardTimeLabel(0.98f, en))
        assertEquals("In 1 hour", cardTimeLabel(1f, en))
        assertEquals("In 2 hours", cardTimeLabel(2.4f, en))
        assertEquals("In 11 hours", cardTimeLabel(11.99f, en))
    }

    @Test
    fun everySecondHourIsNamedCountedFromNow() {
        val ticks = timelineTicks(at(14, 10), berlin, MapSpan.TWELVE_HOURS)
        assertEquals(16, ticks.size)
        assertEquals(listOf("12PM", "4PM", "6PM", "8PM", "10PM", "12AM", "2AM"), ticks.mapNotNull { it.label })
        // Two o'clock has passed ten minutes ago: Now stands for it
        assertNull(ticks.minByOrNull { kotlin.math.abs(it.offset) }?.label)
        assertEquals(-1f / 6f, ticks.minOf { kotlin.math.abs(it.offset) } * -1f, 1e-3f)
    }

    @Test
    fun nowTakesTheNameOfTheNearestHour() {
        val ticks = timelineTicks(at(14, 50), berlin, MapSpan.TWELVE_HOURS)
        assertTrue("3PM" !in ticks.mapNotNull { it.label })
        assertTrue("5PM" in ticks.mapNotNull { it.label })
    }

    @Test
    fun theHourIsMarkedInQuarters() {
        val ticks = timelineTicks(at(14, 0), berlin, MapSpan.ONE_HOUR)
        assertEquals(listOf("1:45", "2:15", "2:30", "2:45", "3:00"), ticks.mapNotNull { it.label })
        assertEquals(0.25f, ticks.first { it.label == "2:15" }.offset, 1e-4f)
    }
}
