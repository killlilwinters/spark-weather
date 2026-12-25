package com.pixelweather.core.model

import kotlinx.serialization.Serializable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class DetailMetric {
    CONDITIONS, UV, WIND, PRECIPITATION, HUMIDITY, VISIBILITY, PRESSURE, AIR_QUALITY, AVERAGES, SUN, MOON
}

/** [dayOffset] is relative to today in the location's timezone: 0 = today, -1 = yesterday. */
data class DetailRequest(val metric: DetailMetric, val dayOffset: Int = 0)

/** One forecast hour. Fields are null when the source has no value; never substitute a guess. */
@Serializable
data class HourPoint(
    val epochSec: Long,
    val tempC: Float? = null,
    val feelsLikeC: Float? = null,
    val icon: HourlyIconKind? = null,
    val isDay: Boolean = true,
    val precipChancePct: Int? = null,
    val precipMm: Float? = null,
    val rainMm: Float? = null,
    val snowCm: Float? = null,
    val windMs: Float? = null,
    val gustMs: Float? = null,
    val windDirDeg: Float? = null,
    val uvIndex: Float? = null,
    val humidityPct: Int? = null,
    val dewPointC: Float? = null,
    val visibilityKm: Float? = null,
    val pressureHpa: Float? = null,
    val europeanAqi: Int? = null
)

/** [date] is ISO yyyy-MM-dd, local to the location. [hours] can have 23 or 25 entries on DST days. */
@Serializable
data class DetailDay(
    val date: String,
    val dayOffset: Int,
    val hours: List<HourPoint>,
    val lowC: Float? = null,
    val highC: Float? = null,
    val precipMm: Float? = null,
    val precipChancePct: Int? = null
)

/** Hourly data from yesterday (dayOffset -1) through the last forecast day, in order. */
@Serializable
data class WeatherDetailData(
    val locationId: String,
    val timezoneId: String,
    val fetchedAtEpochMs: Long,
    val days: List<DetailDay>
) {
    fun day(offset: Int): DetailDay? = days.firstOrNull { it.dayOffset == offset }
}

@Serializable
data class MonthNormal(val month: Int, val avgLowC: Float, val avgHighC: Float, val avgPrecipMm: Float)

/** Climate normals for one location and calendar day, from reanalysis history. */
@Serializable
data class ClimateNormals(
    val locationId: String,
    val date: String,
    val firstYear: Int,
    val lastYear: Int,
    val avgHighC: Float,
    val avgLowC: Float,
    /** 10th to 90th percentile per local hour, 24 entries each; empty if only daily history is used. */
    val hourlyP10C: List<Float> = emptyList(),
    val hourlyP90C: List<Float> = emptyList(),
    val normalLowC: Float,
    val normalHighC: Float,
    /** Running totals over the 30 days ending today, oldest first. */
    val last30DaysMm: List<Float>,
    val average30DaysMm: List<Float>,
    val months: List<MonthNormal>
)

/** Everything the detail sheets load on demand. Implemented by core:data. */
interface WeatherDetailSource {
    suspend fun loadDetail(location: SavedLocation): Result<WeatherDetailData>
    suspend fun loadClimate(location: SavedLocation): Result<ClimateNormals>
}

/** Synthetic data for building the sheets before the real source lands. Must not reach users. */
object DevelopmentDetailSource : WeatherDetailSource {
    override suspend fun loadDetail(location: SavedLocation): Result<WeatherDetailData> {
        val zone = java.time.ZoneId.of(location.timezoneId)
        val today = java.time.LocalDate.now(zone)
        val days = (-1..9).map { offset ->
            val date = today.plusDays(offset.toLong())
            val hours = (0 until 24).map { h ->
                val s = sin((h - 9) / 24.0 * 2 * PI).toFloat()
                val rain = (cos((h + offset * 5) / 24.0 * 4 * PI).toFloat() - 0.4f).coerceAtLeast(0f) * 3f
                HourPoint(
                    epochSec = date.atStartOfDay(zone).toEpochSecond() + h * 3600L,
                    tempC = 2f + offset * 0.4f + 3f * s,
                    feelsLikeC = -1f + offset * 0.4f + 3f * s,
                    icon = if (rain > 0f) HourlyIconKind.LIGHT_RAIN else HourlyIconKind.CLOUDY,
                    isDay = h in 8..15,
                    precipChancePct = (rain * 40).toInt().coerceIn(0, 100),
                    precipMm = rain,
                    rainMm = rain,
                    snowCm = 0f,
                    windMs = 4f + s,
                    gustMs = 8f + 2f * s,
                    windDirDeg = (110f + h * 4) % 360f,
                    uvIndex = (s * 2f).coerceAtLeast(0f),
                    humidityPct = (90 - 8 * s).toInt(),
                    dewPointC = -1f + s,
                    visibilityKm = 15f + 5f * s,
                    pressureHpa = 1020f - h * 0.2f + offset,
                    europeanAqi = (30 + 10 * s).toInt()
                )
            }
            DetailDay(
                date.toString(), offset, hours,
                lowC = hours.minOf { it.tempC!! }, highC = hours.maxOf { it.tempC!! },
                precipMm = hours.sumOf { it.precipMm!!.toDouble() }.toFloat(),
                precipChancePct = hours.maxOf { it.precipChancePct!! }
            )
        }
        return Result.success(WeatherDetailData(location.id, location.timezoneId, System.currentTimeMillis(), days))
    }

    override suspend fun loadClimate(location: SavedLocation): Result<ClimateNormals> = Result.success(
        ClimateNormals(
            locationId = location.id,
            date = java.time.LocalDate.now(java.time.ZoneId.of(location.timezoneId)).toString(),
            firstYear = 1970, lastYear = 2025, avgHighC = -1f, avgLowC = -6f,
            hourlyP10C = List(24) { -13f + sin((it - 9) / 24.0 * 2 * PI).toFloat() },
            hourlyP90C = List(24) { 2f + sin((it - 9) / 24.0 * 2 * PI).toFloat() },
            normalLowC = -14f, normalHighC = 3f,
            last30DaysMm = List(30) { (it / 6) * 8f },
            average30DaysMm = List(30) { it * 49f / 29f },
            months = (1..12).map {
                val s = -cos((it - 1) / 12.0 * 2 * PI).toFloat()
                MonthNormal(it, 5f + 11f * s, 12f + 14f * s, 50f + 12f * s)
            }
        )
    )
}
