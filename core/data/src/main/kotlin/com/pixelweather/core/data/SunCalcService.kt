package com.pixelweather.core.data

import com.pixelweather.core.model.AstronomyInfo
import org.shredzone.commons.suncalc.MoonIllumination
import org.shredzone.commons.suncalc.MoonPhase
import org.shredzone.commons.suncalc.MoonTimes
import org.shredzone.commons.suncalc.SunPosition
import org.shredzone.commons.suncalc.SunTimes
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

class SunCalcService {
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun compute(latitude: Double, longitude: Double, timezoneId: String): AstronomyInfo {
        val zone = runCatching { ZoneId.of(timezoneId) }.getOrElse { ZoneId.systemDefault() }
        val now = ZonedDateTime.now(zone)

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

        val moonTimes = MoonTimes.compute()
            .at(latitude, longitude)
            .on(now.toLocalDate())
            .timezone(zone)
            .execute()

        val nextFull = MoonPhase.compute()
            .on(now)
            .phase(MoonPhase.Phase.FULL_MOON)
            .execute()
            .time

        // Normalize commons-suncalc phase [-180..+180] (0=Full, ±180=New) to [0..1] (0=New, 0.5=Full)
        val phaseNorm = (((moonIllum.phase + 180.0) % 360.0 + 360.0) % 360.0 / 360.0).toFloat()
        val illumPct = (moonIllum.fraction * 100.0).roundToInt().coerceIn(0, 100)
        val daysToFull = if (nextFull != null) {
            ChronoUnit.DAYS.between(now.toLocalDate(), nextFull.withZoneSameInstant(zone).toLocalDate())
                .toInt()
                .coerceAtLeast(0)
        } else {
            14
        }

        val rise = sunTimes.rise?.withZoneSameInstant(zone)
        val set = sunTimes.set?.withZoneSameInstant(zone)
        val mRise = moonTimes.rise?.withZoneSameInstant(zone)
        val mSet = moonTimes.set?.withZoneSameInstant(zone)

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
            moonPhaseName = phaseName(phaseNorm),
            nextFullMoonDays = daysToFull,
            moonriseTime = mRise?.format(timeFmt) ?: "--:--",
            moonsetTime = mSet?.format(timeFmt) ?: "--:--"
        )
    }

    private fun phaseName(phase: Float): String = when {
        phase < 0.04f || phase >= 0.96f -> "New Moon"
        phase < 0.21f -> "Waxing Crescent"
        phase < 0.29f -> "First Quarter"
        phase < 0.46f -> "Waxing Gibbous"
        phase < 0.54f -> "Full Moon"
        phase < 0.71f -> "Waning Gibbous"
        phase < 0.79f -> "Last Quarter"
        else -> "Waning Crescent"
    }
}
