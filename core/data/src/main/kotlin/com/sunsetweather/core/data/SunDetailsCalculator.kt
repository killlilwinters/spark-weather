package com.sunsetweather.core.data

import com.sunsetweather.core.model.MonthSunTimes
import com.sunsetweather.core.model.SavedLocation
import com.sunsetweather.core.model.SunDayState
import com.sunsetweather.core.model.SunDetails
import com.sunsetweather.core.model.SunElevationPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.shredzone.commons.suncalc.SunPosition
import org.shredzone.commons.suncalc.SunTimes
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.floor
import kotlin.math.roundToInt

/** Sun details for the Sunrise/Sunset sheet, computed offline. */
class SunDetailsCalculator(private val clock: () -> Long = System::currentTimeMillis) {

    /** Details for today in the location's timezone. */
    suspend fun load(location: SavedLocation): SunDetails = withContext(Dispatchers.Default) {
        val zone = zoneOrUtc(location.timezoneId)
        val today = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()
        compute(location.latitude, location.longitude, zone, today) { ensureActive() }
    }

    /** Blocking; takes a noticeable fraction of a second because it walks the whole year. */
    fun compute(
        latitude: Double,
        longitude: Double,
        zone: ZoneId,
        date: LocalDate,
        checkCancelled: () -> Unit = {}
    ): SunDetails {
        val day = solarDay(latitude, longitude, zone, date)
        val twilight = crossings(latitude, longitude, day.noon, SunTimes.Twilight.CIVIL)

        val curve = ArrayList<SunElevationPoint>(151)
        var t = date.atStartOfDay(zone)
        val end = date.plusDays(1).atStartOfDay(zone)
        while (!t.isAfter(end)) {
            curve += SunElevationPoint(t.toEpochSecond(), elevation(latitude, longitude, t).toFloat())
            t = t.plusSeconds(CURVE_STEP_SEC)
        }

        var longestSec = -1L
        var longestDate = date
        val months = (1..12).map { month ->
            checkCancelled()
            val first = LocalDate.of(date.year, month, 1)
            val rises = ArrayList<Long>(31)
            val sets = ArrayList<Long>(31)
            var daylight = 0L
            var polarDays = 0
            var polarNights = 0
            for (i in 0 until first.lengthOfMonth()) {
                val d = first.plusDays(i.toLong())
                val s = solarDay(latitude, longitude, zone, d)
                s.rise?.let { rises += wallMinutes(d, it) }
                s.set?.let { sets += wallMinutes(d, it) }
                daylight += s.daylightSec
                if (s.state == SunDayState.POLAR_DAY) polarDays++
                if (s.state == SunDayState.POLAR_NIGHT) polarNights++
                if (s.daylightSec > longestSec) {
                    longestSec = s.daylightSec
                    longestDate = d
                }
            }
            MonthSunTimes(
                month = month,
                avgSunriseMinute = averageMinuteOfDay(rises),
                avgSunsetMinute = averageMinuteOfDay(sets),
                avgDaylightSec = daylight / first.lengthOfMonth(),
                polarDayCount = polarDays,
                polarNightCount = polarNights
            )
        }

        return SunDetails(
            date = date.toString(),
            timezoneId = zone.id,
            state = day.state,
            twilightState = stateOf(latitude, longitude, day.noon, twilight, SunTimes.Twilight.CIVIL.angle),
            firstLightEpochSec = twilight.first?.toEpochSecond(),
            sunriseEpochSec = day.rise?.toEpochSecond(),
            solarNoonEpochSec = day.noon.toEpochSecond(),
            sunsetEpochSec = day.set?.toEpochSecond(),
            lastLightEpochSec = twilight.second?.toEpochSecond(),
            daylightSec = day.daylightSec,
            curve = curve,
            months = months,
            longestDaylightSec = longestSec,
            longestDaylightDate = longestDate.toString()
        )
    }

    private class SolarDay(
        val noon: ZonedDateTime,
        val rise: ZonedDateTime?,
        val set: ZonedDateTime?,
        val state: SunDayState,
        val daylightSec: Long
    )

    private fun solarDay(latitude: Double, longitude: Double, zone: ZoneId, date: LocalDate): SolarDay {
        val start = date.atStartOfDay(zone)
        val noon = SunTimes.compute().at(latitude, longitude).on(start).limit(Duration.ofDays(1))
            .execute().noon ?: start.plusHours(12)
        val (rise, set) = crossings(latitude, longitude, noon, SunTimes.Twilight.VISUAL)
        val state = stateOf(latitude, longitude, noon, rise to set, HORIZON_DEG)
        val daylight = when {
            rise != null && set != null -> Duration.between(rise, set).seconds
            rise != null -> Duration.between(rise, noon.plusHours(12)).seconds
            set != null -> Duration.between(noon.minusHours(12), set).seconds
            state == SunDayState.POLAR_DAY -> DAY_SEC
            else -> 0L
        }
        return SolarDay(noon, rise, set, state, daylight.coerceIn(0L, DAY_SEC))
    }

    /** Rise in the 12 hours before [noon] and set in the 12 hours after it. */
    private fun crossings(
        latitude: Double,
        longitude: Double,
        noon: ZonedDateTime,
        twilight: SunTimes.Twilight
    ): Pair<ZonedDateTime?, ZonedDateTime?> {
        fun from(start: ZonedDateTime) = SunTimes.compute().at(latitude, longitude).twilight(twilight)
            .on(start).limit(Duration.ofHours(12)).execute()
        return from(noon.minusHours(12)).rise to from(noon).set
    }

    private fun stateOf(
        latitude: Double,
        longitude: Double,
        noon: ZonedDateTime,
        events: Pair<ZonedDateTime?, ZonedDateTime?>,
        thresholdDeg: Double
    ): SunDayState = when {
        events.first != null || events.second != null -> SunDayState.NORMAL
        elevation(latitude, longitude, noon) > thresholdDeg -> SunDayState.POLAR_DAY
        else -> SunDayState.POLAR_NIGHT
    }

    private fun elevation(latitude: Double, longitude: Double, at: ZonedDateTime): Double =
        SunPosition.compute().at(latitude, longitude).on(at).execute().altitude

    private fun wallMinutes(date: LocalDate, event: ZonedDateTime): Long =
        Duration.between(date.atStartOfDay(), event.toLocalDateTime()).toMinutes()

    private fun averageMinuteOfDay(minutes: List<Long>): Int? =
        if (minutes.isEmpty()) null else floor(minutes.average()).roundToInt().mod(1440)

    private companion object {
        const val CURVE_STEP_SEC = 600L
        const val DAY_SEC = 86_400L
        const val HORIZON_DEG = -0.833
    }
}
