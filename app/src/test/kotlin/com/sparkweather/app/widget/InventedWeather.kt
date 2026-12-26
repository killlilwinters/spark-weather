package com.sparkweather.app.widget

import com.sparkweather.app.TestAppStrings
import com.sparkweather.core.data.SunCalcService
import com.sparkweather.core.data.WmoCodeMapper
import com.sparkweather.core.model.AirQualityInfo
import com.sparkweather.core.model.ClimateNormals
import com.sparkweather.core.model.DailyForecastItem
import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.HourlyForecastItem
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.MonthNormal
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WaveForecast
import com.sparkweather.core.model.WeatherSnapshot
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Weather made up for pictures and tests, in the shape the app stores it. */
internal object InventedWeather {
    val losAngeles = DefaultLocations.losAngeles.copy(id = "la", isCurrentLocation = false)
    val rio = SavedLocation("rio", "Rio de Janeiro", "", "Brazil", -22.91, -43.17, "America/Sao_Paulo")
    val tokyo = SavedLocation("tokyo", "Tokyo", "", "Japan", 35.68, 139.69, "Asia/Tokyo")
    val denver = SavedLocation("denver", "Denver", "Colorado", "United States", 39.74, -104.99, "America/Denver")

    /**
     * @param codes WMO code for each hour from now on; the last one goes on.
     * @param mm water in each of those hours; the last one goes on.
     */
    fun snapshot(
        place: SavedLocation,
        local: LocalDateTime,
        tempC: Int,
        codes: List<Int>,
        mm: List<Float> = listOf(0f),
        highC: Int = tempC + 3,
        lowC: Int = tempC - 7,
        waves: Boolean = true,
        days: List<Int> = listOf(2, 0, 1, 3, 61, 80, 2, 0, 0)
    ): WeatherSnapshot {
        val zone = ZoneId.of(place.timezoneId)
        val now = local.atZone(zone)
        val nowSec = now.toEpochSecond()
        val sun = SunCalcService()
        val astronomy = sun.compute(place.latitude, place.longitude, place.timezoneId, now.toInstant())
        fun <T> List<T>.at(i: Int) = getOrElse(i) { last() }
        val firstHour = now.withMinute(0).withSecond(0).toEpochSecond()
        val hours = List(48) { i ->
            val at = firstHour + i * 3600L
            val hour = java.time.Instant.ofEpochSecond(at).atZone(zone)
            val elevation = sun.compute(place.latitude, place.longitude, place.timezoneId, hour.toInstant()).solarElevationDeg
            val mapped = WmoCodeMapper.map(codes.at(i), elevation > 0f, elevation, mm.at(i))
            val clock = hour.hour % 12
            HourlyForecastItem(
                time = "${if (clock == 0) 12 else clock}${if (hour.hour < 12) "AM" else "PM"}",
                tempC = (tempC + 3.5 * (cos((hour.hour - 15) * PI / 12) - cos((now.hour - 15) * PI / 12))).roundToInt(),
                precipChancePct = if (mm.at(i) > 0f) 80 else 5,
                intensityLabel = "None",
                windMs = (4 + 3 * sin(i * 0.35)).roundToInt(),
                gustMs = 9,
                windDirDeg = 240f,
                icon = mapped.icon,
                epochSec = at,
                precipMm = mm.at(i),
                isSnow = mapped.condition.isSnow,
                wmoCode = codes.at(i),
                humidityPct = (64 - 18 * cos((hour.hour - 4) * PI / 12)).roundToInt(),
                pressureHpa = 1019f + 4f * sin(i * 0.16f),
                uvIndex = (elevation / 12f).coerceAtLeast(0f)
            )
        }
        val isDay = astronomy.solarElevationDeg > 0f
        val mapped = WmoCodeMapper.map(codes[0], isDay, astronomy.solarElevationDeg, mm[0])
        val base = DefaultLocations.fallbackSnapshot(place, mapped.condition)
        return base.copy(
            fetchedAtEpochMs = nowSec * 1000,
            isLive = true,
            astronomy = astronomy,
            sunEvents = sun.sunEvents(place.latitude, place.longitude, place.timezoneId, now.toInstant()),
            current = base.current.copy(
                tempC = tempC, tempExactC = tempC.toFloat(), feelsLikeC = tempC + 2, highC = highC, lowC = lowC,
                wmoCode = codes[0], isDay = isDay, conditionLabel = mapped.label, condition = mapped.condition,
                cloudCoverFraction = when (codes[0]) { 0 -> 0.05f; 1 -> 0.2f; 2 -> 0.45f; 45 -> 0.6f; else -> 0.92f },
                precipMmHr = mm[0], precipIntensityNorm = WmoCodeMapper.precipIntensityNorm(mm[0], mapped.condition.isSnow),
                precip24hMm = 4.2f, windSpeedMs = 4.4f, windGustMs = 9.1f, windDirDeg = 240f,
                uvIndex = (astronomy.solarElevationDeg / 12f).coerceAtLeast(0f), uvMaxToday = 7f, humidityPct = 64, dewPointC = tempC - 7,
                visibilityKm = 16f, pressureHpa = 1019, pressureTrend = "Rising"
            ),
            airQuality = AirQualityInfo(32, 41, "Fair", 8.1f, 14f, 12f, 60f),
            hourly = hours,
            daily = List(10) { i ->
                val code = if (i == 0) codes[0] else days.at(i - 1)
                DailyForecastItem(
                    day = "x", precipChancePct = 20, precipMm = if (code > 50) 6 else 0, intensityFraction = 0f,
                    lowC = lowC + (2.5 * sin(i * 1.3)).roundToInt() + if (i == 0) 0 else i / 3,
                    highC = highC + (3 * sin(i * 0.9)).roundToInt() + if (i == 0) 0 else i / 4,
                    windMinMs = 2, windMaxMs = 8,
                    icon = WmoCodeMapper.map(code, true).icon.let { if (it == HourlyIconKind.CLEAR_NIGHT) HourlyIconKind.SUN else it },
                    precipExactMm = if (code > 50) 6.4f else 0f, uvMax = 7f
                )
            },
            waves = if (waves) {
                WaveForecast(nowSec * 1000, firstHour, List(120) { (1.15 + 0.5 * sin(it * 0.24) + 0.18 * sin(it * 0.71)).toFloat() })
            } else {
                WaveForecast(nowSec * 1000, firstHour, emptyList())
            }
        )
    }

    fun content(
        snapshot: WeatherSnapshot,
        strings: com.sparkweather.app.AppStrings = TestAppStrings.english(),
        is24Hour: Boolean = false,
        note: String? = null,
        light: com.sparkweather.core.shaders.SeaLight? = null,
        normals: ClimateNormals? = this.normals
    ) =
        WidgetSubject.Weather(
            city = snapshot.location.name,
            reading = widgetReading(
                snapshot, snapshot.fetchedAtEpochMs, snapshot.astronomy, snapshot.sunEvents,
                ZoneId.of(snapshot.location.timezoneId), strings, is24Hour
            ),
            note = note,
            nowMs = snapshot.fetchedAtEpochMs,
            is24Hour = is24Hour,
            isCurrentLocation = snapshot.location.isCurrentLocation,
            normals = normals,
            seaLight = light ?: com.sparkweather.core.shaders.SeaLight.of(snapshot.toSceneState(), moonElevationDeg = 24f, moonLit = 1f)
        )

    /** The same weather over waves around [metres]. */
    fun sea(snapshot: WeatherSnapshot, metres: Float) = snapshot.copy(
        waves = snapshot.waves!!.copy(metres = List(120) { metres * (1f + 0.25f * sin(it * 0.24f)) })
    )

    /** Mild winters and warm summers. */
    val normals = ClimateNormals(
        "la", "2026-06-18", 1991, 2020, avgHighC = 24.2f, avgLowC = 15.8f, normalLowC = 13f, normalHighC = 27f,
        last30DaysMm = emptyList(), average30DaysMm = emptyList(),
        months = List(12) { MonthNormal(it + 1, 13.5f - 5f * cos((it - 0.7f) * PI.toFloat() / 6f), 23.5f - 5.5f * cos((it - 0.9f) * PI.toFloat() / 6f), 20f) }
    )

    val day = LocalDateTime.of(2026, 6, 18, 13, 20)
    val clear = snapshot(losAngeles, day, 24, listOf(1, 1, 0, 0, 2))
    val night = snapshot(losAngeles, day.withHour(22), 17, listOf(0), highC = 25, lowC = 15)
    val dusk = snapshot(rio, LocalDateTime.of(2026, 6, 18, 16, 52), 26, listOf(1), highC = 29, lowC = 21)
    val rain = snapshot(tokyo, day.withHour(15), 19, listOf(63, 63, 65, 61, 3), listOf(2.1f, 4.4f, 8.2f, 3f, 0.6f, 0f), highC = 21, lowC = 16)
    val snow = snapshot(denver, LocalDateTime.of(2027, 1, 14, 9, 30), -11, listOf(73), listOf(0.9f, 1.4f, 2f, 1.1f, 0.4f, 0f), highC = -6, lowC = -18, waves = false)
    val storm = snapshot(rio, day.withHour(20), 23, listOf(95, 95, 80, 3), listOf(9f, 12f, 3f, 0f), highC = 27, lowC = 21)
    val cloudy = snapshot(tokyo, day.withHour(11), 21, listOf(3), highC = 23, lowC = 17)
}
