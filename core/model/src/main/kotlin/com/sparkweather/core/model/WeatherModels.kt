package com.sparkweather.core.model

import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
enum class WeatherCondition(
    val displayName: String,
    val defaultTempC: Int,
    val feelsLikeC: Int,
    val highC: Int,
    val lowC: Int,
    val defaultCloudCover: Float,
    val defaultPrecipIntensity: Float,
    val defaultSolarElevationDeg: Float,
    val defaultWindSpeed: Float,
    val defaultTimeLabel: String,
    val isNight: Boolean,
    val isSnow: Boolean = false,
    val isStorm: Boolean = false,
    val isFog: Boolean = false
) {
    HEAVY_RAIN(
        displayName = "Heavy Rain",
        defaultTempC = 14,
        feelsLikeC = 12,
        highC = 15,
        lowC = 10,
        defaultCloudCover = 0.88f,
        defaultPrecipIntensity = 0.92f,
        defaultSolarElevationDeg = 8f,
        defaultWindSpeed = 1.0f,
        defaultTimeLabel = "3:00",
        isNight = false
    ),
    PARTLY_CLOUDY_NIGHT(
        displayName = "Cloudy Night",
        defaultTempC = 0,
        feelsLikeC = -3,
        highC = 2,
        lowC = 0,
        defaultCloudCover = 0.72f,
        defaultPrecipIntensity = 0.0f,
        defaultSolarElevationDeg = -28f,
        defaultWindSpeed = 0.45f,
        defaultTimeLabel = "1:03",
        isNight = true
    ),
    CLEAR_DAY(
        displayName = "Sunny",
        defaultTempC = 17,
        feelsLikeC = 17,
        highC = 19,
        lowC = 9,
        defaultCloudCover = 0.24f,
        defaultPrecipIntensity = 0.0f,
        defaultSolarElevationDeg = 52f,
        defaultWindSpeed = 0.28f,
        defaultTimeLabel = "12:00",
        isNight = false
    ),
    SUNSET(
        displayName = "Sunset",
        defaultTempC = 11,
        feelsLikeC = 10,
        highC = 17,
        lowC = 7,
        defaultCloudCover = 0.36f,
        defaultPrecipIntensity = 0.0f,
        defaultSolarElevationDeg = 5f,
        defaultWindSpeed = 0.3f,
        defaultTimeLabel = "19:52",
        isNight = false
    ),
    THUNDERSTORM(
        displayName = "Thunderstorm",
        defaultTempC = 13,
        feelsLikeC = 11,
        highC = 16,
        lowC = 10,
        defaultCloudCover = 0.96f,
        defaultPrecipIntensity = 1.0f,
        defaultSolarElevationDeg = -10f,
        defaultWindSpeed = 1.35f,
        defaultTimeLabel = "21:14",
        isNight = true,
        isStorm = true
    ),
    SNOW(
        displayName = "Snow",
        defaultTempC = -2,
        feelsLikeC = -6,
        highC = 0,
        lowC = -5,
        defaultCloudCover = 0.85f,
        defaultPrecipIntensity = 0.78f,
        defaultSolarElevationDeg = 12f,
        defaultWindSpeed = 0.42f,
        defaultTimeLabel = "09:15",
        isNight = false,
        isSnow = true
    ),
    FOG(
        displayName = "Morning Mist",
        defaultTempC = 7,
        feelsLikeC = 6,
        highC = 14,
        lowC = 5,
        defaultCloudCover = 0.52f,
        defaultPrecipIntensity = 0.0f,
        defaultSolarElevationDeg = 9f,
        defaultWindSpeed = 0.16f,
        defaultTimeLabel = "07:05",
        isNight = false,
        isFog = true
    ),
    CLEAR_NIGHT(
        displayName = "Clear Night",
        defaultTempC = 8,
        feelsLikeC = 6,
        highC = 14,
        lowC = 5,
        defaultCloudCover = 0.12f,
        defaultPrecipIntensity = 0.0f,
        defaultSolarElevationDeg = -40f,
        defaultWindSpeed = 0.18f,
        defaultTimeLabel = "22:40",
        isNight = true
    );

    fun toSceneState(moonPhase: Float = 0.72f, lightningFlash: Float = 0f): WeatherSceneState =
        WeatherSceneState(
            condition = this,
            solarElevationDeg = defaultSolarElevationDeg,
            cloudCover = defaultCloudCover,
            precipIntensity = defaultPrecipIntensity,
            windSpeed = defaultWindSpeed,
            lightningFlash = lightningFlash,
            moonPhase = moonPhase
        )
}

@Serializable
enum class ForecastTab(val title: String) {
    CONDITIONS("Conditions"),
    PRECIPITATION("Precipitation"),
    WIND("Wind · Gusts")
}

@Serializable
enum class TypographyMode(val label: String, val subtitle: String) {
    CRISP_PIXEL_SANS(
        label = "Crisp Pixel-Sans",
        subtitle = "100% pixel fonts (Pixelify + DotGothic16 + Silkscreen)"
    ),
    HYBRID_PIXEL_SANS(
        label = "Hybrid Pixel + Sans",
        subtitle = "Pixel display hero & headers + Inter body"
    )
}

@Serializable
data class WeatherSceneState(
    val condition: WeatherCondition,
    val solarElevationDeg: Float,
    val cloudCover: Float,
    val precipIntensity: Float,
    val windSpeed: Float,
    val lightningFlash: Float = 0f,
    val moonPhase: Float = 0.72f,
    /** How much of the time from sunrise to sunset has passed: 0.5 at midday, 0 before it and 1 after. */
    val dayProgress: Float = afternoonAt(solarElevationDeg)
) {
    companion object {
        /** For a scene that knows only how high its sun is: an afternoon of a day like in spring. */
        fun afternoonAt(elevationDeg: Float): Float = 1f - 0.5f * (elevationDeg / 60f).coerceIn(0f, 1f)

        /** Without a sunrise or a sunset, as near the poles, it is midday. */
        fun dayProgress(sunrise: Long, sunset: Long, now: Long): Float =
            if (sunset <= sunrise) 0.5f else ((now - sunrise).toFloat() / (sunset - sunrise)).coerceIn(0f, 1f)
    }
}

@Serializable
enum class HourlyIconKind {
    SUN,
    PARTLY_CLOUDY_NIGHT,
    CLOUDY,
    LIGHT_RAIN,
    MOD_RAIN,
    HEAVY_RAIN,
    THUNDERSTORM,
    SNOW,
    FOG,
    CLEAR_NIGHT
}

@Serializable
data class HourlyForecastItem(
    val time: String,
    val tempC: Int,
    val precipChancePct: Int,
    val intensityLabel: String,
    val windMs: Int,
    val gustMs: Int,
    val windDirDeg: Float,
    val icon: HourlyIconKind,
    /** Start of the hour; 0 when not known, as in samples and forecasts stored by older versions. */
    val epochSec: Long = 0L,
    val precipMm: Float = 0f,
    val isSnow: Boolean = false,
    /** Unrounded, for the chart. Null in forecasts stored by older versions. */
    val windExactMs: Float? = null,
    val gustExactMs: Float? = null,
    /**
     * What stands in for the current conditions once those are too old. Null in forecasts stored by
     * older versions, and where the forecast left a gap.
     */
    val wmoCode: Int? = null,
    val tempExactC: Float? = null,
    val humidityPct: Int? = null,
    val pressureHpa: Float? = null,
    val uvIndex: Float? = null
)

/** Sunrise or sunset, to be set among the hours. */
@Serializable
data class SunEvent(val epochSec: Long, val isSunrise: Boolean)

/** One day hour by hour, for the small charts of the 10-day card. Lists run from midnight. */
@Serializable
data class DayHours(
    val windMs: List<Float> = emptyList(),
    val gustMs: List<Float> = emptyList(),
    /** Twelve sums over two hours each. */
    val precipMm: List<Float> = emptyList(),
    /** For each of the twelve: whether any of it falls as snow. */
    val isSnow: List<Boolean> = emptyList(),
    /** For each of the twelve: whether its middle is in daylight. */
    val isDay: List<Boolean> = emptyList()
)

@Serializable
data class DailyForecastItem(
    val day: String,
    val precipChancePct: Int,
    val precipMm: Int,
    val intensityFraction: Float,
    val lowC: Int,
    val highC: Int,
    val windMinMs: Int,
    val windMaxMs: Int,
    val icon: HourlyIconKind,
    val isSnow: Boolean = false,
    /** [precipMm] before rounding, so that a trace is not called dry. */
    val precipExactMm: Float? = null,
    val hours: DayHours = DayHours(),
    val uvMax: Float? = null
)

object SampleWeatherData {
    fun hourlyFor(condition: WeatherCondition): List<HourlyForecastItem> =
        hours(condition).map { it.copy(precipMm = sampleRate(it.intensityLabel), isSnow = condition.isSnow) }

    fun dailyFor(condition: WeatherCondition): List<DailyForecastItem> =
        days(condition).map { it.copy(hours = sampleHours(it)) }

    /** A rate in mm/h that the label stands for. */
    private fun sampleRate(label: String): Float = when (label) {
        "Heavy" -> 9f
        "Mod." -> 4f
        "Light" -> 1f
        "Flurry" -> 0.3f
        else -> 0f
    }

    /** Wind that rises to its highest in the afternoon, and the day's rain between noon and ten. */
    private fun sampleHours(day: DailyForecastItem): DayHours {
        val wind = List(24) { hour ->
            val rise = 1f - abs(hour - 15) / 15f
            day.windMinMs + (day.windMaxMs - day.windMinMs) * rise.coerceIn(0f, 1f)
        }
        return DayHours(
            windMs = wind,
            gustMs = wind.map { it * 1.6f },
            precipMm = List(12) { bin -> if (bin in 6..10) day.precipMm / 5f else 0f },
            isSnow = List(12) { day.isSnow },
            isDay = List(12) { it in 4..8 }
        )
    }

    private fun hours(condition: WeatherCondition): List<HourlyForecastItem> = when (condition) {
        WeatherCondition.HEAVY_RAIN, WeatherCondition.THUNDERSTORM -> listOf(
            HourlyForecastItem("Now", 14, 85, "Heavy", 6, 11, 215f, HourlyIconKind.HEAVY_RAIN),
            HourlyForecastItem("4PM", 13, 80, "Heavy", 6, 12, 220f, HourlyIconKind.HEAVY_RAIN),
            HourlyForecastItem("5PM", 12, 75, "Mod.", 5, 10, 225f, HourlyIconKind.MOD_RAIN),
            HourlyForecastItem("6PM", 12, 70, "Mod.", 5, 9, 230f, HourlyIconKind.MOD_RAIN),
            HourlyForecastItem("7PM", 11, 65, "Light", 4, 8, 240f, HourlyIconKind.LIGHT_RAIN),
            HourlyForecastItem("8PM", 10, 60, "Light", 4, 7, 245f, HourlyIconKind.LIGHT_RAIN)
        )
        WeatherCondition.SNOW -> listOf(
            HourlyForecastItem("Now", -2, 75, "Mod.", 5, 9, 310f, HourlyIconKind.SNOW),
            HourlyForecastItem("10AM", -2, 70, "Mod.", 5, 9, 315f, HourlyIconKind.SNOW),
            HourlyForecastItem("11AM", -1, 60, "Light", 4, 7, 320f, HourlyIconKind.SNOW),
            HourlyForecastItem("12PM", 0, 50, "Light", 4, 7, 320f, HourlyIconKind.SNOW),
            HourlyForecastItem("1PM", 0, 35, "Flurry", 3, 6, 330f, HourlyIconKind.CLOUDY),
            HourlyForecastItem("2PM", -1, 25, "Cloudy", 3, 6, 335f, HourlyIconKind.CLOUDY)
        )
        WeatherCondition.CLEAR_DAY, WeatherCondition.SUNSET, WeatherCondition.FOG -> listOf(
            HourlyForecastItem("Now", condition.defaultTempC, 5, "None", 3, 5, 140f, if (condition == WeatherCondition.FOG) HourlyIconKind.FOG else HourlyIconKind.SUN),
            HourlyForecastItem("+1h", condition.defaultTempC + 1, 5, "None", 3, 6, 145f, HourlyIconKind.SUN),
            HourlyForecastItem("+2h", condition.defaultTempC + 2, 10, "None", 4, 6, 150f, HourlyIconKind.SUN),
            HourlyForecastItem("+3h", condition.defaultTempC + 1, 10, "None", 4, 7, 155f, HourlyIconKind.SUN),
            HourlyForecastItem("+4h", condition.defaultTempC - 1, 15, "None", 3, 5, 160f, HourlyIconKind.CLEAR_NIGHT),
            HourlyForecastItem("+5h", condition.defaultTempC - 2, 15, "None", 2, 4, 165f, HourlyIconKind.CLEAR_NIGHT)
        )
        else -> listOf(
            HourlyForecastItem("Now", 0, 55, "Light", 4, 7, 120f, HourlyIconKind.PARTLY_CLOUDY_NIGHT),
            HourlyForecastItem("2AM", 0, 50, "Light", 4, 7, 125f, HourlyIconKind.PARTLY_CLOUDY_NIGHT),
            HourlyForecastItem("3AM", 0, 45, "None", 4, 6, 130f, HourlyIconKind.PARTLY_CLOUDY_NIGHT),
            HourlyForecastItem("4AM", -1, 40, "None", 4, 6, 135f, HourlyIconKind.PARTLY_CLOUDY_NIGHT),
            HourlyForecastItem("5AM", -1, 35, "None", 4, 6, 140f, HourlyIconKind.CLOUDY),
            HourlyForecastItem("6AM", -2, 30, "None", 3, 5, 145f, HourlyIconKind.CLOUDY)
        )
    }

    private fun days(condition: WeatherCondition): List<DailyForecastItem> = when (condition) {
        WeatherCondition.HEAVY_RAIN, WeatherCondition.THUNDERSTORM -> listOf(
            DailyForecastItem("Today", 85, 1, 0.35f, 10, 15, 4, 7, HourlyIconKind.HEAVY_RAIN),
            DailyForecastItem("Sat", 50, 4, 0.55f, 9, 14, 3, 6, HourlyIconKind.MOD_RAIN),
            DailyForecastItem("Sun", 45, 1, 0.25f, 8, 13, 3, 5, HourlyIconKind.LIGHT_RAIN),
            DailyForecastItem("Mon", 60, 10, 0.85f, 7, 12, 6, 11, HourlyIconKind.THUNDERSTORM),
            DailyForecastItem("Tue", 35, 2, 0.3f, 8, 14, 4, 6, HourlyIconKind.CLOUDY),
            DailyForecastItem("Wed", 15, 0, 0.08f, 9, 16, 2, 4, HourlyIconKind.SUN)
        )
        else -> listOf(
            DailyForecastItem("Today", 55, 1, 0.42f, 0, 2, 4, 5, HourlyIconKind.CLOUDY),
            DailyForecastItem("Sat", 50, 1, 0.38f, 0, 2, 3, 4, HourlyIconKind.CLOUDY),
            DailyForecastItem("Sun", 45, 1, 0.34f, 0, 2, 2, 3, HourlyIconKind.CLOUDY),
            DailyForecastItem("Mon", 60, 5, 0.72f, -1, 2, 1, 2, HourlyIconKind.SNOW, isSnow = true),
            DailyForecastItem("Tue", 30, 0, 0.15f, -2, 1, 2, 4, HourlyIconKind.CLOUDY),
            DailyForecastItem("Wed", 20, 0, 0.10f, -1, 3, 3, 4, HourlyIconKind.SUN)
        )
    }
}
