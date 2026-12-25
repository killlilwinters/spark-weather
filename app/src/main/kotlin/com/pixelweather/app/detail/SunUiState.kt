package com.pixelweather.app.detail

import androidx.compose.runtime.Immutable
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

/**
 * Everything the Sunrise/Sunset screen draws. Times are epoch seconds and are null when the event
 * does not happen that day, as in polar summer and winter.
 */
@Immutable
internal data class SunUiState(
    val date: LocalDate,
    /** Solar altitude in degrees at equal steps from local midnight to the next, both included. */
    val elevationDeg: List<Float>,
    val dayStartEpochSec: Long,
    val dayEndEpochSec: Long,
    /** Civil dawn and dusk, sun 6° below the horizon. */
    val firstLightEpochSec: Long?,
    val sunriseEpochSec: Long?,
    val solarNoonEpochSec: Long?,
    val sunsetEpochSec: Long?,
    val lastLightEpochSec: Long?,
    val daylightSec: Long,
    /** One entry per month, for the 15th. */
    val months: List<SunMonth>,
    val longestDay: LocalDate,
    val longestDaylightSec: Long
)

/** Local minutes after midnight; null where the sun does not rise or set. */
@Immutable
internal data class SunMonth(val month: Int, val sunriseMinute: Int?, val sunsetMinute: Int?)

/**
 * Interim source for [SunUiState], using NOAA's solar position equations (about a minute of error).
 * Replace with a mapping from core:model's sun classes once they land; the screen reads only
 * [SunUiState].
 */
internal object NoaaSun {
    private const val SUNRISE_ALTITUDE = -0.833
    private const val CIVIL_ALTITUDE = -6.0
    private const val CURVE_STEPS = 96

    fun state(latitude: Double, longitude: Double, zone: ZoneId, date: LocalDate): SunUiState {
        val start = date.atStartOfDay(zone).toEpochSecond()
        val end = date.plusDays(1).atStartOfDay(zone).toEpochSecond()
        val curve = List(CURVE_STEPS + 1) {
            altitude(latitude, longitude, start + (end - start) * it / CURVE_STEPS).toFloat()
        }
        val day = events(latitude, longitude, zone, date, SUNRISE_ALTITUDE)
        val civil = events(latitude, longitude, zone, date, CIVIL_ALTITUDE)

        val months = (1..12).map { month ->
            val mid = LocalDate.of(date.year, month, 15)
            val events = events(latitude, longitude, zone, mid, SUNRISE_ALTITUDE)
            fun minute(epoch: Long?) = epoch?.let {
                java.time.Instant.ofEpochSecond(it).atZone(zone).toLocalTime().toSecondOfDay() / 60
            }
            SunMonth(month, minute(events.rise), minute(events.set))
        }

        // The longest day is at the June solstice in the north and the December one in the south
        val solsticeMonth = if (latitude >= 0) 6 else 12
        val longest = (18..24)
            .map { LocalDate.of(date.year, solsticeMonth, it) }
            .maxBy { events(latitude, longitude, zone, it, SUNRISE_ALTITUDE).daylightSec }

        return SunUiState(
            date = date,
            elevationDeg = curve,
            dayStartEpochSec = start,
            dayEndEpochSec = end,
            firstLightEpochSec = civil.rise,
            sunriseEpochSec = day.rise,
            solarNoonEpochSec = day.noon,
            sunsetEpochSec = day.set,
            lastLightEpochSec = civil.set,
            daylightSec = day.daylightSec,
            months = months,
            longestDay = longest,
            longestDaylightSec = events(latitude, longitude, zone, longest, SUNRISE_ALTITUDE).daylightSec
        )
    }

    private class Events(val rise: Long?, val noon: Long, val set: Long?, val daylightSec: Long)

    private fun events(lat: Double, lon: Double, zone: ZoneId, date: LocalDate, altitude: Double): Events {
        val localNoon = date.atTime(12, 0).atZone(zone).toEpochSecond()
        val solar = solarTerms(localNoon)
        val utcMidnight = date.atStartOfDay(ZoneOffset.UTC).toEpochSecond()
        var noon = utcMidnight + ((720.0 - 4.0 * lon - solar.equationOfTimeMin) * 60.0).toLong()
        // Keep solar noon on the requested local date for zones far from their longitude
        while (noon - localNoon > 12 * 3600) noon -= 86_400
        while (localNoon - noon > 12 * 3600) noon += 86_400

        val latRad = Math.toRadians(lat)
        val cosHour = (sin(Math.toRadians(altitude)) - sin(latRad) * sin(solar.declination)) /
            (cos(latRad) * cos(solar.declination))
        if (abs(cosHour) > 1.0) {
            return Events(null, noon, null, if (cosHour < -1.0) 86_400L else 0L)
        }
        val half = (Math.toDegrees(acos(cosHour)) * 240.0).toLong()
        return Events(noon - half, noon, noon + half, half * 2)
    }

    private class Solar(val declination: Double, val equationOfTimeMin: Double)

    private fun solarTerms(epochSec: Long): Solar {
        val century = (epochSec / 86_400.0 + 2440587.5 - 2451545.0) / 36525.0
        val meanLong = Math.toRadians(wrap(280.46646 + century * (36000.76983 + century * 0.0003032)))
        val anomaly = Math.toRadians(357.52911 + century * (35999.05029 - 0.0001537 * century))
        val eccentricity = 0.016708634 - century * (0.000042037 + 0.0000001267 * century)
        val centre = sin(anomaly) * (1.914602 - century * (0.004817 + 0.000014 * century)) +
            sin(2 * anomaly) * (0.019993 - 0.000101 * century) + sin(3 * anomaly) * 0.000289
        val omega = Math.toRadians(125.04 - 1934.136 * century)
        val apparent = meanLong + Math.toRadians(centre - 0.00569 - 0.00478 * sin(omega))
        val obliquity = Math.toRadians(
            23.0 + (26.0 + (21.448 - century * (46.815 + century * (0.00059 - century * 0.001813))) / 60.0) / 60.0 +
                0.00256 * cos(omega)
        )
        val declination = asin(sin(obliquity) * sin(apparent))
        val y = tan(obliquity / 2) * tan(obliquity / 2)
        val equation = 4.0 * Math.toDegrees(
            y * sin(2 * meanLong) - 2 * eccentricity * sin(anomaly) +
                4 * eccentricity * y * sin(anomaly) * cos(2 * meanLong) -
                0.5 * y * y * sin(4 * meanLong) - 1.25 * eccentricity * eccentricity * sin(2 * anomaly)
        )
        return Solar(declination, equation)
    }

    private fun altitude(lat: Double, lon: Double, epochSec: Long): Double {
        val solar = solarTerms(epochSec)
        val utcMinutes = Math.floorMod(epochSec, 86_400L) / 60.0
        val trueSolar = wrapMinutes(utcMinutes + solar.equationOfTimeMin + 4.0 * lon)
        val hourAngle = Math.toRadians(trueSolar / 4.0 - 180.0)
        val latRad = Math.toRadians(lat)
        val sine = sin(latRad) * sin(solar.declination) + cos(latRad) * cos(solar.declination) * cos(hourAngle)
        return asin(sine.coerceIn(-1.0, 1.0)) * 180.0 / PI
    }

    private fun wrap(deg: Double): Double = deg - floor(deg / 360.0) * 360.0

    private fun wrapMinutes(minutes: Double): Double = minutes - floor(minutes / 1440.0) * 1440.0
}
