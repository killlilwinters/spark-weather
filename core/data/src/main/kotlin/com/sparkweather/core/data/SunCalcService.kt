package com.sparkweather.core.data

import com.sparkweather.core.model.AstronomyInfo
import com.sparkweather.core.model.SunEvent
import org.shredzone.commons.suncalc.MoonIllumination
import org.shredzone.commons.suncalc.SunPosition
import org.shredzone.commons.suncalc.SunTimes
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

class SunCalcService {
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    /** Sunrises and sunsets of today and tomorrow at the place, in order; none in polar day or night. */
    fun sunEvents(
        latitude: Double,
        longitude: Double,
        timezoneId: String,
        at: Instant = Instant.now()
    ): List<SunEvent> {
        val zone = runCatching { ZoneId.of(timezoneId) }.getOrElse { ZoneId.systemDefault() }
        val today = at.atZone(zone).toLocalDate()
        return (0L..1L).flatMap { offset ->
            val date = today.plusDays(offset)
            val times = SunTimes.compute().at(latitude, longitude).on(date).timezone(zone).execute()
            // The library looks on to the next days when the sun does not rise or set on this one
            listOfNotNull(
                times.rise?.takeIf { it.withZoneSameInstant(zone).toLocalDate() == date }
                    ?.let { SunEvent(it.toEpochSecond(), isSunrise = true) },
                times.set?.takeIf { it.withZoneSameInstant(zone).toLocalDate() == date }
                    ?.let { SunEvent(it.toEpochSecond(), isSunrise = false) }
            )
        }.sortedBy { it.epochSec }
    }

    fun compute(
        latitude: Double,
        longitude: Double,
        timezoneId: String,
        at: Instant = Instant.now()
    ): AstronomyInfo {
        val zone = runCatching { ZoneId.of(timezoneId) }.getOrElse { ZoneId.systemDefault() }
        val now = at.atZone(zone)

        val sunPos = SunPosition.compute()
            .at(latitude, longitude)
            .on(now)
            .execute()

        val sunTimes = SunTimes.compute()
            .at(latitude, longitude)
            .on(now.toLocalDate())
            .timezone(zone)
            .execute()

        val moonIllum = MoonIllumination.compute()
            .on(now)
            .execute()

        // The Moon sheet's own calculations, so the card and the sheet always agree
        val moon = MoonAstronomy(latitude, longitude, zone)
        val moonDay = moon.day(now.toLocalDate())
        val nowSec = now.toEpochSecond()
        val phases = MoonPhaseTable(moon.phaseEvents(nowSec - 10 * 86_400L, nowSec + 31 * 86_400L), zone)

        // Normalize commons-suncalc phase [-180..+180] (0=Full, ±180=New) to [0..1] (0=New, 0.5=Full)
        val phaseNorm = (((moonIllum.phase + 180.0) % 360.0 + 360.0) % 360.0 / 360.0).toFloat()
        val illumPct = (moonIllum.fraction * 100.0).roundToInt().coerceIn(0, 100)
        val rise = sunTimes.rise?.withZoneSameInstant(zone)
        val set = sunTimes.set?.withZoneSameInstant(zone)
        // Two days on is enough: the Moon skips a rise or a set on one day at a time, except near the poles
        val nextMoonEvent = (0L..2L)
            .map { moon.day(now.toLocalDate().plusDays(it)) }
            .flatMap { listOf(it.riseEpochSec to false, it.setEpochSec to true) }
            .filter { (at, _) -> at != null && at > nowSec }
            .minByOrNull { (at, _) -> at ?: Long.MAX_VALUE }
        fun clock(epochSec: Long?) =
            epochSec?.let { Instant.ofEpochSecond(it).atZone(zone).format(timeFmt) } ?: "--:--"

        return AstronomyInfo(
            solarElevationDeg = sunPos.altitude.toFloat(),
            solarAzimuthDeg = sunPos.azimuth.toFloat(),
            sunriseTime = rise?.format(timeFmt) ?: "--:--",
            sunsetTime = set?.format(timeFmt) ?: "--:--",
            sunriseEpochSec = rise?.toEpochSecond() ?: (now.toEpochSecond() - 10_800L),
            sunsetEpochSec = set?.toEpochSecond() ?: (now.toEpochSecond() + 10_800L),
            nowEpochSec = now.toEpochSecond(),
            moonPhase = phaseNorm,
            moonIlluminationPct = illumPct,
            moonPhaseName = phases.nameAt(nowSec).orEmpty(),
            nextFullMoonDays = phases.daysToFullMoon(nowSec) ?: 0,
            moonriseTime = clock(moonDay.riseEpochSec),
            moonsetTime = clock(moonDay.setEpochSec),
            nextMoonEventEpochSec = nextMoonEvent?.first,
            nextMoonEventIsSet = nextMoonEvent?.second ?: true,
            moonTiltRad = moon.skyTiltRad(nowSec).toFloat()
        )
    }
}
