package com.sunsetweather.core.data

import com.sunsetweather.core.model.DetailDay
import com.sunsetweather.core.model.HourPoint
import com.sunsetweather.core.model.SavedLocation
import com.sunsetweather.core.model.WeatherDetailData
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

internal const val FIRST_DAY_OFFSET = -1
internal const val LAST_DAY_OFFSET = 9

@Serializable
internal data class DetailForecastDto(
    val timezone: String? = null,
    @SerialName("utc_offset_seconds") val utcOffsetSeconds: Int = 0,
    val hourly: DetailHourlyDto,
    val daily: DetailDailyDto
)

@Serializable
internal data class DetailHourlyDto(
    val time: List<Long> = emptyList(),
    @SerialName("temperature_2m") val temperature: List<Float?> = emptyList(),
    @SerialName("apparent_temperature") val apparent: List<Float?> = emptyList(),
    @SerialName("weather_code") val weatherCode: List<Int?> = emptyList(),
    @SerialName("is_day") val isDay: List<Int?> = emptyList(),
    @SerialName("precipitation_probability") val precipChance: List<Int?> = emptyList(),
    val precipitation: List<Float?> = emptyList(),
    val rain: List<Float?> = emptyList(),
    val showers: List<Float?> = emptyList(),
    val snowfall: List<Float?> = emptyList(),
    @SerialName("wind_speed_10m") val windSpeed: List<Float?> = emptyList(),
    @SerialName("wind_gusts_10m") val windGusts: List<Float?> = emptyList(),
    @SerialName("wind_direction_10m") val windDir: List<Float?> = emptyList(),
    @SerialName("uv_index") val uvIndex: List<Float?> = emptyList(),
    @SerialName("relative_humidity_2m") val humidity: List<Float?> = emptyList(),
    @SerialName("dew_point_2m") val dewPoint: List<Float?> = emptyList(),
    val visibility: List<Float?> = emptyList(),
    @SerialName("pressure_msl") val pressure: List<Float?> = emptyList()
)

@Serializable
internal data class DetailDailyDto(
    val time: List<Long> = emptyList(),
    @SerialName("temperature_2m_max") val tempMax: List<Float?> = emptyList(),
    @SerialName("temperature_2m_min") val tempMin: List<Float?> = emptyList(),
    @SerialName("precipitation_sum") val precipSum: List<Float?> = emptyList(),
    @SerialName("precipitation_probability_max") val precipChanceMax: List<Int?> = emptyList()
)

@Serializable
internal data class HourlyAqiDto(val hourly: Hourly = Hourly()) {
    @Serializable
    data class Hourly(
        val time: List<Long> = emptyList(),
        @SerialName("european_aqi") val europeanAqi: List<Float?> = emptyList()
    )

    fun byEpochSec(): Map<Long, Int> = buildMap {
        hourly.time.forEachIndexed { i, time ->
            hourly.europeanAqi.getOrNull(i)?.let { put(time, it.roundToInt()) }
        }
    }
}

/**
 * One day more on each side than is shown: the API cuts its range with a single UTC offset, so the
 * edge days of a range that crosses a DST change would otherwise miss an hour.
 */
internal fun detailForecastUrl(location: SavedLocation): HttpUrl =
    "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
        .addQueryParameter("latitude", location.latitude.toString())
        .addQueryParameter("longitude", location.longitude.toString())
        .addQueryParameter(
            "hourly",
            "temperature_2m,apparent_temperature,weather_code,is_day,precipitation_probability," +
                "precipitation,rain,showers,snowfall,wind_speed_10m,wind_gusts_10m,wind_direction_10m," +
                "uv_index,relative_humidity_2m,dew_point_2m,visibility,pressure_msl"
        )
        .addQueryParameter(
            "daily",
            "temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max"
        )
        .addQueryParameter("wind_speed_unit", "ms")
        .addQueryParameter("past_days", "2")
        .addQueryParameter("forecast_days", "11")
        .addQueryParameter("timeformat", "unixtime")
        .addQueryParameter("timezone", "auto")
        .build()

internal fun hourlyAqiUrl(location: SavedLocation): HttpUrl =
    "https://air-quality-api.open-meteo.com/v1/air-quality".toHttpUrl().newBuilder()
        .addQueryParameter("latitude", location.latitude.toString())
        .addQueryParameter("longitude", location.longitude.toString())
        .addQueryParameter("hourly", "european_aqi")
        .addQueryParameter("past_days", "2")
        .addQueryParameter("forecast_days", "7")
        .addQueryParameter("timeformat", "unixtime")
        .addQueryParameter("timezone", "auto")
        .build()

internal fun zoneOrUtc(timezoneId: String): ZoneId =
    runCatching { ZoneId.of(timezoneId) }.getOrDefault(ZoneOffset.UTC)

/** Groups the hours by local date, so DST days get their real 23 or 25 entries. */
internal fun buildDetailData(
    location: SavedLocation,
    dto: DetailForecastDto,
    aqi: Map<Long, Int>,
    nowMs: Long
): WeatherDetailData {
    val zone = zoneOrUtc(dto.timezone ?: location.timezoneId)
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val h = dto.hourly

    fun hour(i: Int): HourPoint {
        val time = h.time[i]
        val isDay = h.isDay.getOrNull(i) != 0
        val precip = h.precipitation.getOrNull(i)
        val rain = h.rain.getOrNull(i)
        val showers = h.showers.getOrNull(i)
        return HourPoint(
            epochSec = time,
            tempC = h.temperature.getOrNull(i),
            feelsLikeC = h.apparent.getOrNull(i),
            icon = h.weatherCode.getOrNull(i)?.let { WmoCodeMapper.map(it, isDay, precipMmHr = precip ?: 0f).icon },
            isDay = isDay,
            precipChancePct = h.precipChance.getOrNull(i),
            precipMm = precip,
            rainMm = if (rain == null && showers == null) null else (rain ?: 0f) + (showers ?: 0f),
            snowCm = h.snowfall.getOrNull(i),
            windMs = h.windSpeed.getOrNull(i),
            gustMs = h.windGusts.getOrNull(i),
            windDirDeg = h.windDir.getOrNull(i),
            uvIndex = h.uvIndex.getOrNull(i),
            humidityPct = h.humidity.getOrNull(i)?.roundToInt(),
            dewPointC = h.dewPoint.getOrNull(i),
            visibilityKm = h.visibility.getOrNull(i)?.let { it / 1000f },
            pressureHpa = h.pressure.getOrNull(i),
            europeanAqi = aqi[time]
        )
    }

    val hoursByDate = h.time.indices.groupBy { Instant.ofEpochSecond(h.time[it]).atZone(zone).toLocalDate() }
    // Daily stamps are local midnight expressed with the response's single offset.
    val dailyIndex = dto.daily.time.withIndex().associate { (i, time) ->
        LocalDate.ofEpochDay(Math.floorDiv(time + dto.utcOffsetSeconds, 86_400L)) to i
    }

    val days = (FIRST_DAY_OFFSET..LAST_DAY_OFFSET).mapNotNull { offset ->
        val date = today.plusDays(offset.toLong())
        val indices = hoursByDate[date] ?: return@mapNotNull null
        val d = dailyIndex[date]
        DetailDay(
            date = date.toString(),
            dayOffset = offset,
            hours = indices.map(::hour),
            lowC = d?.let { dto.daily.tempMin.getOrNull(it) },
            highC = d?.let { dto.daily.tempMax.getOrNull(it) },
            precipMm = d?.let { dto.daily.precipSum.getOrNull(it) },
            precipChancePct = d?.let { dto.daily.precipChanceMax.getOrNull(it) }
        )
    }
    if (days.none { it.dayOffset == 0 && it.hours.any { hour -> hour.tempC != null } }) {
        throw IOException("Forecast has no data for today ($today)")
    }
    return WeatherDetailData(location.id, zone.id, nowMs, days)
}

/**
 * Re-labels cached days against the current date and drops those older than yesterday. Null when the
 * cache no longer reaches today.
 */
internal fun WeatherDetailData.rebasedTo(locationId: String, nowMs: Long): WeatherDetailData? {
    val today = Instant.ofEpochMilli(nowMs).atZone(zoneOrUtc(timezoneId)).toLocalDate()
    val rebased = days.map {
        it.copy(dayOffset = ChronoUnit.DAYS.between(today, LocalDate.parse(it.date)).toInt())
    }.filter { it.dayOffset >= FIRST_DAY_OFFSET }
    if (rebased.none { it.dayOffset == 0 }) return null
    return copy(locationId = locationId, days = rebased)
}
