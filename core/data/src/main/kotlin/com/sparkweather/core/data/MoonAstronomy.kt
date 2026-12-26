package com.sparkweather.core.data

import com.sparkweather.core.model.MOON_TICKS_PER_DAY
import com.sparkweather.core.model.MoonDay
import com.sparkweather.core.model.MoonGeometry
import com.sparkweather.core.model.MoonPhaseEvent
import com.sparkweather.core.model.MoonPhaseKind
import org.shredzone.commons.suncalc.MoonIllumination
import org.shredzone.commons.suncalc.MoonPhase
import org.shredzone.commons.suncalc.MoonPosition
import org.shredzone.commons.suncalc.MoonTimes
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Offline Moon calculations for one place. Everything here is blocking and belongs on a background
 * thread; results are plain values that can be cached for as long as the place stays the same.
 */
class MoonAstronomy(
    private val latitude: Double,
    private val longitude: Double,
    val zone: ZoneId
) {
    fun day(date: LocalDate): MoonDay {
        val hoursPerTick = 24 / MOON_TICKS_PER_DAY
        val nextDate = date.plusDays(1)
        val start = date.atStartOfDay(zone)
        val end = nextDate.atStartOfDay(zone)
        val ticks = LongArray(MOON_TICKS_PER_DAY + 1) { i ->
            when (i) {
                0 -> start.toEpochSecond()
                MOON_TICKS_PER_DAY -> end.toEpochSecond()
                // A tick inside a daylight-saving gap moves forward by the length of the gap
                else -> ZonedDateTime.of(date.atTime(i * hoursPerTick, 0), zone).toEpochSecond()
            }
        }
        val times = MoonTimes.compute()
            .at(latitude, longitude)
            .on(start)
            .limit(Duration.between(start, end))
            .execute()

        val ephemeris = Array(ticks.size) { LunarEphemeris(ticks[it]) }
        return MoonDay(
            epochDay = date.toEpochDay(),
            tickEpochSec = ticks,
            illumination = FloatArray(ticks.size) { illumination(ticks[it]).toFloat() },
            distanceKm = FloatArray(ticks.size) { ephemeris[it].distanceKm.toFloat() },
            geometry = Array(ticks.size) { ephemeris[it].geometry() },
            // The search window includes its end, which already belongs to the next day
            riseEpochSec = times.rise?.toEpochSecond()?.takeIf { it < ticks.last() },
            setEpochSec = times.set?.toEpochSecond()?.takeIf { it < ticks.last() },
            isUpAllDay = times.isAlwaysUp,
            isDownAllDay = times.isAlwaysDown
        )
    }

    /** Lit fraction of the disc, 0..1. */
    fun illumination(epochSec: Long): Double =
        MoonIllumination.compute().on(Instant.ofEpochSecond(epochSec)).execute().fraction

    /** How high the Moon stands over the horizon of this place; negative below it. */
    fun altitudeDeg(epochSec: Long): Double =
        MoonPosition.compute().on(Instant.ofEpochSecond(epochSec)).at(latitude, longitude).execute().altitude

    fun geometry(epochSec: Long): MoonGeometry = LunarEphemeris(epochSec).geometry()

    /** How far celestial north leans from straight up at the Moon, seen from this place; see [LunarEphemeris]. */
    fun parallacticAngleRad(epochSec: Long): Double =
        LunarEphemeris(epochSec).parallacticAngleRad(latitude, longitude)

    /** Counter-clockwise lean of lunar north from straight up in the sky of this place, radians. */
    fun skyTiltRad(epochSec: Long): Double = LunarEphemeris(epochSec).let {
        it.axisAngleRad - it.parallacticAngleRad(latitude, longitude)
    }

    /** All principal phases between the two instants, in order. */
    fun phaseEvents(fromEpochSec: Long, toEpochSec: Long): List<MoonPhaseEvent> =
        PHASES.flatMap { (kind, phase) ->
            generateSequence(nextPhase(kind, phase, fromEpochSec)) { previous ->
                nextPhase(kind, phase, previous.epochSec + 20 * 86_400L)
            }.takeWhile { it.epochSec <= toEpochSec }
        }.sortedBy { it.epochSec }

    private fun nextPhase(kind: MoonPhaseKind, phase: MoonPhase.Phase, fromEpochSec: Long) =
        MoonPhaseEvent(
            kind,
            MoonPhase.compute()
                .on(Instant.ofEpochSecond(fromEpochSec))
                .phase(phase)
                .execute()
                .time
                .toEpochSecond()
        )

    private companion object {
        val PHASES = listOf(
            MoonPhaseKind.NEW to MoonPhase.Phase.NEW_MOON,
            MoonPhaseKind.FIRST_QUARTER to MoonPhase.Phase.FIRST_QUARTER,
            MoonPhaseKind.FULL to MoonPhase.Phase.FULL_MOON,
            MoonPhaseKind.LAST_QUARTER to MoonPhase.Phase.LAST_QUARTER
        )
    }
}

/**
 * Principal phases around the dial's range, answering "what is the Moon called now" and "when is
 * the next one". A principal phase names the whole local day it falls on, as printed calendars do.
 */
class MoonPhaseTable(private val events: List<MoonPhaseEvent>, private val zone: ZoneId) {
    private val eventDays = events.map { localEpochDay(it.epochSec) }

    fun phaseAt(epochSec: Long): com.sparkweather.core.model.MoonPhase? {
        val today = eventDays.indexOf(localEpochDay(epochSec))
        if (today >= 0) return events[today].kind.phase
        return events.lastOrNull { it.epochSec <= epochSec }?.kind?.phaseUntilNext
    }

    fun nameAt(epochSec: Long): String? {
        val today = eventDays.indexOf(localEpochDay(epochSec))
        if (today >= 0) return events[today].kind.label
        return events.lastOrNull { it.epochSec <= epochSec }?.kind?.labelUntilNext
    }

    fun next(kind: MoonPhaseKind, epochSec: Long): MoonPhaseEvent? =
        events.firstOrNull { it.kind == kind && it.epochSec > epochSec }

    /** Whole calendar days until the next full Moon; 0 when it is still to come today. */
    fun daysToFullMoon(epochSec: Long): Int? = next(MoonPhaseKind.FULL, epochSec)
        ?.let { (localEpochDay(it.epochSec) - localEpochDay(epochSec)).toInt() }

    private fun localEpochDay(epochSec: Long): Long =
        Instant.ofEpochSecond(epochSec).atZone(zone).toLocalDate().toEpochDay()
}

/**
 * Geocentric position of the Moon and Sun, truncated from Meeus, "Astronomical Algorithms" ch. 25
 * and 47, plus the optical libration of ch. 53. commons-suncalc exposes neither libration nor the
 * tilt of the terminator, and its distance series is shorter. Good to about 0.02 degrees and 40 km.
 */
internal class LunarEphemeris(private val epochSec: Long) {
    // Dynamical time runs about 69 s ahead of UTC in this decade
    private val t = ((epochSec + 69) / 86_400.0 + 2_440_587.5 - 2_451_545.0) / 36_525.0
    private val obliquity = rad(23.439291 - 0.0130042 * t)

    private val d = rad(297.8501921 + 445_267.1114034 * t - 0.0018819 * t * t)
    private val m = rad(357.5291092 + 35_999.0502909 * t - 0.0001536 * t * t)
    private val mp = rad(134.9633964 + 477_198.8675055 * t + 0.0087414 * t * t)
    private val f = rad(93.2720950 + 483_202.0175233 * t - 0.0036539 * t * t)
    private val node = rad(125.0445479 - 1934.1362891 * t + 0.0020754 * t * t)

    val longitude: Double = rad(218.3164477 + 481_267.88123421 * t - 0.0015786 * t * t) + rad(
        6.288774 * sin(mp) + 1.274027 * sin(2 * d - mp) + 0.658314 * sin(2 * d) +
            0.213618 * sin(2 * mp) - 0.185116 * sin(m) - 0.114332 * sin(2 * f) +
            0.058793 * sin(2 * d - 2 * mp) + 0.057066 * sin(2 * d - m - mp) +
            0.053322 * sin(2 * d + mp) + 0.045758 * sin(2 * d - m) - 0.040923 * sin(m - mp) -
            0.034720 * sin(d) - 0.030383 * sin(m + mp) + 0.015327 * sin(2 * d - 2 * f) -
            0.012528 * sin(mp + 2 * f) + 0.010980 * sin(mp - 2 * f) + 0.010675 * sin(4 * d - mp) +
            0.010034 * sin(3 * mp) + 0.008548 * sin(4 * d - 2 * mp) - 0.007888 * sin(2 * d + m - mp) -
            0.006766 * sin(2 * d + m) - 0.005163 * sin(d - mp) + 0.004987 * sin(d + m)
    )

    val latitude: Double = rad(
        5.128122 * sin(f) + 0.280602 * sin(mp + f) + 0.277693 * sin(mp - f) +
            0.173237 * sin(2 * d - f) + 0.055413 * sin(2 * d - mp + f) +
            0.046271 * sin(2 * d - mp - f) + 0.032573 * sin(2 * d + f) +
            0.017198 * sin(2 * mp + f) + 0.009266 * sin(2 * d + mp - f) +
            0.008822 * sin(2 * mp - f) + 0.008216 * sin(2 * d - m - f)
    )

    val distanceKm: Double = 385_000.56 - 20_905.355 * cos(mp) - 3_699.111 * cos(2 * d - mp) -
        2_955.968 * cos(2 * d) - 569.925 * cos(2 * mp) + 48.888 * cos(m) - 3.149 * cos(2 * f) +
        246.158 * cos(2 * d - 2 * mp) - 152.138 * cos(2 * d - m - mp) - 170.733 * cos(2 * d + mp) -
        204.586 * cos(2 * d - m) - 129.620 * cos(m - mp) + 108.743 * cos(d) +
        104.755 * cos(m + mp) + 10.321 * cos(2 * d - 2 * f) + 79.661 * cos(mp - 2 * f) -
        34.782 * cos(4 * d - mp) - 23.210 * cos(3 * mp) - 21.636 * cos(4 * d - 2 * mp) +
        24.208 * cos(2 * d + m - mp) + 30.824 * cos(2 * d + m) - 8.379 * cos(d - mp) -
        16.675 * cos(d + m) - 12.831 * cos(2 * d - m + mp) - 10.445 * cos(2 * d + 2 * mp) -
        11.650 * cos(4 * d) + 14.403 * cos(2 * d - 3 * mp)

    private val rightAscension: Double = atan2(
        sin(longitude) * cos(obliquity) - tan(latitude) * sin(obliquity),
        cos(longitude)
    )

    private val declination: Double = asin(
        sin(latitude) * cos(obliquity) + cos(latitude) * sin(obliquity) * sin(longitude)
    )

    /**
     * Position angle of lunar north, counter-clockwise from celestial north: P of ch. 53 without
     * the physical libration. Stays within 25 degrees either way.
     */
    val axisAngleRad: Double = run {
        // The lunar pole keeps EQUATOR_TILT from the ecliptic pole, 90 degrees ahead of the node
        val poleLon = node + PI / 2.0
        val poleLat = PI / 2.0 - EQUATOR_TILT
        val xe = cos(poleLat) * cos(poleLon)
        val ye = cos(poleLat) * sin(poleLon)
        val ze = sin(poleLat)
        val poleRa = atan2(ye * cos(obliquity) - ze * sin(obliquity), xe)
        val poleDec = asin(ye * sin(obliquity) + ze * cos(obliquity))
        val dRa = poleRa - rightAscension
        atan2(
            cos(poleDec) * sin(dRa),
            sin(poleDec) * cos(declination) - cos(poleDec) * sin(declination) * cos(dRa)
        )
    }

    /** Selenographic longitude and latitude of the point facing Earth, radians. */
    val subEarth: SelenographicPoint = selenographic(longitude, latitude)

    /** Selenographic point with the Sun overhead, radians. */
    val subSolar: SelenographicPoint = run {
        val sunLon = rad(280.46646 + 36_000.76983 * t) +
            rad(1.914602 * sin(m) + 0.019993 * sin(2 * m))
        val sunDistanceKm = 149_598_000.0 * (1.000001 - 0.016709 * cos(m))
        val ratio = distanceKm / sunDistanceKm
        selenographic(
            sunLon + PI + ratio * cos(latitude) * sin(sunLon - longitude),
            ratio * latitude
        )
    }

    /**
     * Parallactic angle of the Moon (Meeus 14.1), radians: 0 when it stands due south, negative
     * while it climbs in the east, near PI when it stands due north. Multiplied through by the
     * cosine of the latitude, so that it holds at the poles too.
     */
    fun parallacticAngleRad(latitudeDeg: Double, longitudeDeg: Double): Double {
        // Sidereal time (Meeus 12.4) counts universal time, not the dynamical time of the orbit
        val days = epochSec / 86_400.0 + 2_440_587.5 - 2_451_545.0
        val hourAngle = rad((280.46061837 + 360.98564736629 * days) % 360.0 + longitudeDeg) - rightAscension
        val phi = rad(latitudeDeg)
        return atan2(
            sin(hourAngle) * cos(phi),
            sin(phi) * cos(declination) - cos(phi) * sin(declination) * cos(hourAngle)
        )
    }

    fun geometry(): MoonGeometry {
        val dLon = subSolar.lon - subEarth.lon
        val cosSun = cos(subSolar.lat)
        val sinSun = sin(subSolar.lat)
        val cosEarth = cos(subEarth.lat)
        val sinEarth = sin(subEarth.lat)
        return MoonGeometry(
            lightX = (cosSun * sin(dLon)).toFloat(),
            lightY = (sinSun * cosEarth - cosSun * sinEarth * cos(dLon)).toFloat(),
            lightZ = (sinSun * sinEarth + cosSun * cosEarth * cos(dLon)).toFloat(),
            librationLon = subEarth.lon.toFloat(),
            librationLat = subEarth.lat.toFloat(),
            axisAngleRad = axisAngleRad.toFloat()
        )
    }

    private fun selenographic(lon: Double, lat: Double): SelenographicPoint {
        val w = lon - node
        val a = atan2(
            sin(w) * cos(lat) * cos(EQUATOR_TILT) - sin(lat) * sin(EQUATOR_TILT),
            cos(w) * cos(lat)
        )
        val b = asin(-sin(w) * cos(lat) * sin(EQUATOR_TILT) - sin(lat) * cos(EQUATOR_TILT))
        val l = (a - f) % (2 * PI)
        return SelenographicPoint(
            lon = if (l > PI) l - 2 * PI else if (l < -PI) l + 2 * PI else l,
            lat = b
        )
    }

    class SelenographicPoint(val lon: Double, val lat: Double)

    private companion object {
        /** Inclination of the lunar equator to the ecliptic. */
        val EQUATOR_TILT = rad(1.54242)

        fun rad(deg: Double): Double = deg * PI / 180.0
    }
}
