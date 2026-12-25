package com.sparkweather.core.data

import com.sparkweather.core.model.MOON_TICKS_PER_DAY
import com.sparkweather.core.model.MoonPhaseKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

class MoonAstronomyTest {
    private val kyivZone = ZoneId.of("Europe/Kyiv")
    private val kyiv = MoonAstronomy(50.4501, 30.5234, kyivZone)
    private val losAngeles = MoonAstronomy(34.0522, -118.2437, ZoneId.of("America/Los_Angeles"))
    private val london = MoonAstronomy(51.5074, -0.1278, ZoneId.of("Europe/London"))
    private val sydney = MoonAstronomy(-33.8688, 151.2093, ZoneId.of("Australia/Sydney"))
    private val events = kyiv.phaseEvents(epoch("2026-11-01T00:00:00Z"), epoch("2027-03-01T00:00:00Z"))
    private val phases = MoonPhaseTable(events, kyivZone)

    @Test
    fun knownNewAndFullMoons() {
        // Published times, UTC
        val expected = listOf(
            MoonPhaseKind.NEW to "2026-12-09T00:52:00Z",
            MoonPhaseKind.FULL to "2026-12-24T01:28:00Z",
            MoonPhaseKind.NEW to "2027-01-07T20:24:00Z",
            MoonPhaseKind.FULL to "2027-01-22T12:17:00Z"
        )
        for ((kind, time) in expected) {
            val nearest = events.filter { it.kind == kind }.minOf { abs(it.epochSec - epoch(time)) }
            assertTrue("$kind at $time is off by $nearest s", nearest < 15 * 60)
        }
        assertEquals(events.sortedBy { it.epochSec }, events)
    }

    @Test
    fun matchesTheIphoneOn25December() {
        val day = kyiv.day(LocalDate.of(2026, 12, 25))
        val at1am = 0.5f
        assertEquals(99, percent(day.illuminationAt(at1am)))
        assertEquals(357_017f, day.distanceKmAt(at1am), 50f)
        assertEquals("Waning Gibbous", phases.nameAt(day.epochSecAt(at1am)))
        assertEquals(28, phases.daysToFullMoon(day.epochSecAt(at1am)))
    }

    @Test
    fun matchesPublishedRiseAndSetTimes() {
        // api.met.no, Los Angeles
        val christmas = losAngeles.day(LocalDate.of(2026, 12, 25))
        assertEquals(epoch("2026-12-25T16:39:00Z").toDouble(), christmas.setEpochSec!!.toDouble(), 180.0)
        assertEquals(epoch("2026-12-26T03:01:00Z").toDouble(), christmas.riseEpochSec!!.toDouble(), 180.0)
        val fourDaysOn = losAngeles.day(LocalDate.of(2026, 12, 29))
        assertEquals(epoch("2026-12-29T18:56:00Z").toDouble(), fourDaysOn.setEpochSec!!.toDouble(), 180.0)
        assertEquals(epoch("2026-12-30T07:35:00Z").toDouble(), fourDaysOn.riseEpochSec!!.toDouble(), 180.0)
    }

    @Test
    fun matchesTheIphoneAcrossTheDial() {
        // date and hour, illumination in percent, distance in km as read off the recording
        val frames = listOf(
            Triple("2026-12-26T00:00", 95, 359_048f),
            Triple("2026-12-27T20:00", 81, 367_045f),
            Triple("2026-12-29T22:00", 60, 379_281f),
            Triple("2027-01-01T10:00", 35, 391_853f),
            Triple("2027-01-03T00:00", 21, 399_556f)
        )
        for ((time, illumination, distance) in frames) {
            val local = LocalDateTime.parse(time)
            val day = kyiv.day(local.toLocalDate())
            val tick = local.hour / 2f
            assertEquals(time, illumination.toFloat(), day.illuminationAt(tick) * 100, 2.5f)
            assertEquals(time, distance, day.distanceKmAt(tick), 1_500f)
        }
    }

    @Test
    fun principalPhaseNamesItsWholeLocalDay() {
        assertEquals("Full Moon", phases.nameAt(epoch("2026-12-23T22:30:00Z")))
        assertEquals("Full Moon", phases.nameAt(epoch("2026-12-24T21:30:00Z")))
        assertEquals("Waxing Gibbous", phases.nameAt(epoch("2026-12-23T12:00:00Z")))
        assertEquals("Waning Crescent", phases.nameAt(epoch("2027-01-01T08:00:00Z")))
        assertEquals("Waxing Crescent", phases.nameAt(epoch("2027-01-10T08:00:00Z")))
    }

    @Test
    fun countdownRestartsAfterTheFullMoon() {
        assertEquals(0, phases.daysToFullMoon(epoch("2027-01-22T08:00:00Z")))
        // Next is 2027-02-20 23:23 UTC, already the 21st in Kyiv
        assertEquals(30, phases.daysToFullMoon(epoch("2027-01-22T14:00:00Z")))
        assertNull(phases.daysToFullMoon(epoch("2027-12-01T00:00:00Z")))
    }

    @Test
    fun dayWithoutMoonriseOrMoonset() {
        // Moonrise slips past midnight: 23:35 on the 29th, then 00:36 on the 31st
        val noRise = losAngeles.day(LocalDate.of(2026, 12, 30))
        assertNull(noRise.riseEpochSec)
        assertNotNull(noRise.setEpochSec)
        assertFalse(noRise.isUpAllDay)

        val month = (0L until 31L).map { losAngeles.day(LocalDate.of(2027, 1, 1).plusDays(it)) }
        assertTrue(month.any { it.setEpochSec == null })
        for (day in month) {
            day.riseEpochSec?.let { assertTrue(it in day.tickEpochSec.first() until day.tickEpochSec.last()) }
            day.setEpochSec?.let { assertTrue(it in day.tickEpochSec.first() until day.tickEpochSec.last()) }
        }
    }

    @Test
    fun polarMoonStaysUpOrDownForDays() {
        val longyearbyen = MoonAstronomy(78.22, 15.65, ZoneId.of("Arctic/Longyearbyen"))
        val days = (0L until 28L).map { longyearbyen.day(LocalDate.of(2026, 12, 10).plusDays(it)) }
        assertTrue(days.any { it.isUpAllDay && it.riseEpochSec == null && it.setEpochSec == null })
        assertTrue(days.any { it.isDownAllDay && it.riseEpochSec == null && it.setEpochSec == null })
    }

    @Test
    fun daylightSavingDaysKeepTicksInOrder() {
        for (zoneId in listOf("Europe/Kyiv", "America/New_York", "Australia/Lord_Howe", "Africa/Cairo")) {
            val place = MoonAstronomy(10.0, 20.0, ZoneId.of(zoneId))
            var previousEnd: Long? = null
            for (offset in 0L until 365L) {
                val day = place.day(LocalDate.of(2026, 1, 1).plusDays(offset))
                assertEquals(MOON_TICKS_PER_DAY + 1, day.tickEpochSec.size)
                for (i in 1..MOON_TICKS_PER_DAY) {
                    assertTrue("$zoneId +$offset", day.tickEpochSec[i] > day.tickEpochSec[i - 1])
                }
                previousEnd?.let { assertEquals(it, day.tickEpochSec.first()) }
                previousEnd = day.tickEpochSec.last()
            }
        }
        val springForward = kyiv.day(LocalDate.of(2026, 3, 29))
        assertEquals(23 * 3600L, springForward.tickEpochSec.last() - springForward.tickEpochSec.first())
    }

    @Test
    fun librationMatchesMeeusExample() {
        // "Astronomical Algorithms", example 53.a: 1992 April 12, 0h TD
        val ephemeris = LunarEphemeris(epoch("1992-04-12T00:00:00Z") - 69)
        assertEquals(-1.206, Math.toDegrees(ephemeris.subEarth.lon), 0.03)
        assertEquals(4.194, Math.toDegrees(ephemeris.subEarth.lat), 0.03)
        assertEquals(67.89, Math.toDegrees(ephemeris.subSolar.lon), 0.05)
        assertEquals(1.46, Math.toDegrees(ephemeris.subSolar.lat), 0.05)
        assertEquals(368_409.7, ephemeris.distanceKm, 60.0)
    }

    @Test
    fun axisAndBrightLimbMatchMeeusExamples() {
        // "Astronomical Algorithms", examples 53.a and 48.a: P = 15.08 and chi = 285.0 degrees
        val ephemeris = LunarEphemeris(epoch("1992-04-12T00:00:00Z") - 69)
        assertEquals(15.08, Math.toDegrees(ephemeris.axisAngleRad), 0.05)
        val light = ephemeris.geometry()
        val limb = Math.toDegrees(atan2(-light.lightX, light.lightY) + ephemeris.axisAngleRad)
        assertEquals(285.0, (limb + 360) % 360, 0.1)
    }

    @Test
    fun axisTurnsAcrossTheDialAsOnTheIphone() {
        // Degrees the Moon turned from where it stood at now (25 December, 15:52 UTC), measured on
        // the recording. The iPhone keeps the sky's lean at now, so the place does not matter.
        val now = losAngeles.geometry(epoch("2026-12-25T15:52:00Z")).axisAngleRad
        val frames = listOf(
            "2026-10-31T22:00:00Z" to -0.1,
            "2026-11-21T18:00:00Z" to -31.2,
            "2026-12-02T12:00:00Z" to 12.0,
            "2026-12-16T04:00:00Z" to -30.7,
            "2026-12-23T16:00:00Z" to -12.5,
            "2026-12-30T00:00:00Z" to 12.1,
            "2027-01-03T14:00:00Z" to 3.9,
            "2027-01-15T08:00:00Z" to -31.6
        )
        for ((time, turned) in frames) {
            val axis = losAngeles.geometry(epoch(time)).axisAngleRad
            assertEquals(time, turned, Math.toDegrees((axis - now).toDouble()), 0.6)
        }
    }

    @Test
    fun skyLeanFollowsTheMoonAcrossTheSky() {
        fun lean(place: MoonAstronomy, time: Long) = Math.toDegrees(place.parallacticAngleRad(time))
        for ((place, isNorthern) in listOf(london to true, losAngeles to true, sydney to false)) {
            for (offset in 0L until 28L) {
                val day = place.day(LocalDate.of(2026, 12, 10).plusDays(offset))
                val rise = day.riseEpochSec ?: continue
                val set = day.setEpochSec ?: continue
                // Rising it leans one way, setting the other; in the south the disc stands on its head
                if (isNorthern) {
                    assertTrue(lean(place, rise) in -90.0..-20.0)
                    assertTrue(lean(place, set) in 20.0..90.0)
                } else {
                    assertTrue(lean(place, rise) in -160.0..-90.0)
                    assertTrue(lean(place, set) in 90.0..160.0)
                }
            }
        }
    }

    @Test
    fun skyLeanNeverJumps() {
        val start = epoch("2026-12-20T12:00:00Z")
        for (place in listOf(london, losAngeles, sydney)) {
            var previous = place.skyTiltRad(start)
            // Ten days in steps of ten minutes, over local and UTC midnights
            for (step in 1..1440) {
                val now = place.skyTiltRad(start + step * 600L)
                // Compared as directions, because in the south the angle itself wraps at PI
                assertTrue(cos(now - previous) > cos(Math.toRadians(20.0)))
                previous = now
            }
        }
    }

    @Test
    fun skyLeanIsDefinedAtTheZenithAndThePoles() {
        // The Moon passes straight over a place whose latitude is its declination
        val start = epoch("2026-12-24T00:00:00Z")
        val angles = (-28..28).flatMap { latitude ->
            val place = MoonAstronomy(latitude.toDouble(), 0.0, ZoneId.of("UTC"))
            (0..288).map { place.skyTiltRad(start + it * 300L) }
        } + listOf(90.0, -90.0).map { MoonAstronomy(it, 0.0, ZoneId.of("UTC")).skyTiltRad(start) }
        assertTrue(angles.all { it.isFinite() })
        // Passing south of the zenith it stands upright, passing north of it on its head
        // (a full Moon does so around midnight)
        val transit = (-120..120).map { start + it * 60L }.minByOrNull { abs(greenwich(50.0, it)) }!!
        assertEquals(0.0, greenwich(40.0, transit), 2.0)
        assertEquals(180.0, abs(greenwich(20.0, transit)), 3.0)
    }

    private fun greenwich(latitude: Double, time: Long) =
        Math.toDegrees(MoonAstronomy(latitude, 0.0, ZoneId.of("UTC")).parallacticAngleRad(time))

    @Test
    fun terminatorAgreesWithIlluminationAndNeverJumps() {
        var previous = kyiv.geometry(epoch("2026-12-01T00:00:00Z"))
        for (step in 1..720) {
            val time = epoch("2026-12-01T00:00:00Z") + step * 3600L
            val now = kyiv.geometry(time)
            assertEquals(kyiv.illumination(time).toFloat(), 0.5f + 0.5f * now.lightZ, 0.004f)
            val dx = now.lightX - previous.lightX
            val dy = now.lightY - previous.lightY
            val dz = now.lightZ - previous.lightZ
            assertTrue(sqrt(dx * dx + dy * dy + dz * dz) < 0.02f)
            previous = now
        }
        // Waxing Moon is lit on the right as seen from the north
        assertTrue(kyiv.geometry(epoch("2026-12-17T06:00:00Z")).lightX > 0.95f)
    }

    @Test
    fun cacheFillsOutwardsFromTheCentre() = runBlocking {
        val cache = MoonDayCache(kyiv, 20_800L..20_810L)
        val order = mutableListOf<Long>()
        cache.fill(centre = { 20_803L }, onDayReady = { order += it })
        assertEquals(listOf(20_803L, 20_804L, 20_802L), order.take(3))
        assertEquals((20_800L..20_810L).toList(), order.sorted())
        assertEquals(20_805L, cache[20_805L]?.epochDay)
        assertNull(cache[20_811L])
    }

    private fun percent(fraction: Float) = Math.round(fraction * 100)

    private fun epoch(iso: String) = Instant.parse(iso).epochSecond
}
