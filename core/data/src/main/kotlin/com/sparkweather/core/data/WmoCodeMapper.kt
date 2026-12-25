package com.sparkweather.core.data

import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.WeatherCondition

data class MappedWeather(
    val condition: WeatherCondition,
    val icon: HourlyIconKind,
    val label: String
)

object WmoCodeMapper {
    fun map(
        wmoCode: Int,
        isDay: Boolean,
        solarElevationDeg: Float = if (isDay) 25f else -25f,
        precipMmHr: Float = 0f,
        sunIsRising: Boolean = false
    ): MappedWeather {
        val lowSunLabel = if (sunIsRising) "Sunrise" else "Sunset"
        val goldenHour = isDay &&
            solarElevationDeg in -3f..11f &&
            wmoCode in 0..2 &&
            precipMmHr < 0.1f

        return when (wmoCode) {
            0 -> MappedWeather(
                condition = when {
                    goldenHour -> WeatherCondition.SUNSET
                    isDay -> WeatherCondition.CLEAR_DAY
                    else -> WeatherCondition.CLEAR_NIGHT
                },
                icon = if (isDay) HourlyIconKind.SUN else HourlyIconKind.CLEAR_NIGHT,
                label = if (goldenHour) lowSunLabel else if (isDay) "Clear" else "Clear Night"
            )
            1 -> MappedWeather(
                condition = when {
                    goldenHour -> WeatherCondition.SUNSET
                    isDay -> WeatherCondition.CLEAR_DAY
                    else -> WeatherCondition.CLEAR_NIGHT
                },
                icon = if (isDay) HourlyIconKind.SUN else HourlyIconKind.PARTLY_CLOUDY_NIGHT,
                label = if (goldenHour) lowSunLabel else "Mainly Clear"
            )
            2 -> MappedWeather(
                condition = when {
                    goldenHour -> WeatherCondition.SUNSET
                    isDay -> WeatherCondition.CLEAR_DAY
                    else -> WeatherCondition.PARTLY_CLOUDY_NIGHT
                },
                icon = if (isDay) HourlyIconKind.CLOUDY else HourlyIconKind.PARTLY_CLOUDY_NIGHT,
                label = "Partly Cloudy"
            )
            3 -> MappedWeather(
                condition = if (isDay) WeatherCondition.CLEAR_DAY else WeatherCondition.PARTLY_CLOUDY_NIGHT,
                icon = HourlyIconKind.CLOUDY,
                label = "Overcast"
            )
            45, 48 -> MappedWeather(
                condition = WeatherCondition.FOG,
                icon = HourlyIconKind.FOG,
                label = if (wmoCode == 48) "Rime Fog" else "Fog"
            )
            51, 53, 56 -> MappedWeather(
                condition = WeatherCondition.HEAVY_RAIN,
                icon = HourlyIconKind.LIGHT_RAIN,
                label = if (wmoCode == 56) "Freezing Drizzle" else "Drizzle"
            )
            55, 57 -> MappedWeather(
                condition = WeatherCondition.HEAVY_RAIN,
                icon = HourlyIconKind.MOD_RAIN,
                label = if (wmoCode == 57) "Freezing Drizzle" else "Dense Drizzle"
            )
            61, 80 -> MappedWeather(
                condition = WeatherCondition.HEAVY_RAIN,
                icon = HourlyIconKind.LIGHT_RAIN,
                label = "Light Rain"
            )
            63, 66, 81 -> MappedWeather(
                condition = WeatherCondition.HEAVY_RAIN,
                icon = HourlyIconKind.MOD_RAIN,
                label = if (wmoCode == 66) "Freezing Rain" else "Rain"
            )
            65, 67, 82 -> MappedWeather(
                condition = WeatherCondition.HEAVY_RAIN,
                icon = HourlyIconKind.HEAVY_RAIN,
                label = if (wmoCode == 67) "Heavy Freezing Rain" else "Heavy Rain"
            )
            71, 77, 85 -> MappedWeather(
                condition = WeatherCondition.SNOW,
                icon = HourlyIconKind.SNOW,
                label = if (wmoCode == 77) "Snow Grains" else "Light Snow"
            )
            73 -> MappedWeather(
                condition = WeatherCondition.SNOW,
                icon = HourlyIconKind.SNOW,
                label = "Snow"
            )
            75, 86 -> MappedWeather(
                condition = WeatherCondition.SNOW,
                icon = HourlyIconKind.SNOW,
                label = "Heavy Snow"
            )
            95, 96, 99 -> MappedWeather(
                condition = WeatherCondition.THUNDERSTORM,
                icon = HourlyIconKind.THUNDERSTORM,
                label = if (wmoCode == 95) "Thunderstorm" else "Severe Storm"
            )
            else -> MappedWeather(
                condition = if (isDay) WeatherCondition.CLEAR_DAY else WeatherCondition.PARTLY_CLOUDY_NIGHT,
                icon = HourlyIconKind.CLOUDY,
                label = "Cloudy"
            )
        }
    }

    /** How strongly the sky rains or snows for a rate in mm/h, 0 to 1. */
    fun precipIntensityNorm(mmHr: Float, isSnow: Boolean): Float = when {
        mmHr <= 0.02f -> 0f
        isSnow -> (mmHr / 2.0f).coerceIn(0.28f, 1.0f)
        else -> (mmHr / 5.0f).coerceIn(0.22f, 1.0f)
    }

    fun windCardinal(deg: Float): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((deg % 360f) + 360f) % 360f / 45f + 0.5f).toInt() % 8
        return dirs[idx]
    }

    fun uvCategory(uv: Float): String = when {
        uv < 3f -> "Low"
        uv < 6f -> "Moderate"
        uv < 8f -> "High"
        uv < 11f -> "Very High"
        else -> "Extreme"
    }

    fun aqiCategory(euAqi: Int): String = when {
        euAqi <= 20 -> "Good"
        euAqi <= 40 -> "Fair"
        euAqi <= 60 -> "Moderate"
        euAqi <= 80 -> "Poor"
        euAqi <= 100 -> "Very Poor"
        else -> "Hazardous"
    }

    fun precipIntensityLabel(mm: Float, chance: Int): String = when {
        mm >= 4.0f -> "Heavy"
        mm >= 1.2f -> "Mod."
        mm >= 0.1f -> "Light"
        chance >= 45 -> "Chance"
        else -> "None"
    }
}
