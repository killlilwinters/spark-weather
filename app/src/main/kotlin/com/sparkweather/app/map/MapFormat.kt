package com.sparkweather.app.map

import com.sparkweather.app.AppStrings
import com.sparkweather.app.R
import com.sparkweather.app.aqiMapRes
import com.sparkweather.app.compassShortRes
import com.sparkweather.app.detail.unitFormat
import com.sparkweather.app.formatFullDate
import com.sparkweather.app.formatShortWeekday
import com.sparkweather.app.labelRes
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.GridVariable
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.PointSeries
import com.sparkweather.core.model.PrecipUnit
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherMapLayer
import com.sparkweather.core.model.WeatherSnapshot
import com.sparkweather.core.model.formatTemp
import com.sparkweather.core.model.sampleTime
import com.sparkweather.core.model.windFromDegrees
import com.sparkweather.core.model.windSpeed
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

internal const val NO_VALUE = "--"

/** What a pin or a list row says about one place. [number] is in the unit the colour scale uses. */
internal data class PlaceReading(
    val value: String,
    val unit: String = "",
    val above: String = "",
    val description: String = "",
    val number: Float = Float.NaN,
    /** Drawn under the value of the selected pin. */
    val icon: HourlyIconKind? = null
)

internal fun readingFor(
    layer: WeatherMapLayer,
    series: PointSeries?,
    snapshot: WeatherSnapshot?,
    hourOffset: Float,
    epochSec: Double,
    prefs: AppPreferences,
    strings: AppStrings
): PlaceReading {
    val unavailable = PlaceReading(NO_VALUE, description = strings.get(R.string.not_available))
    val units = prefs.unitFormat(strings)
    // At "Now" agree with the main screen, whose snapshot is already read for this moment
    val live = snapshot?.takeIf { hourOffset == 0f && it.isLive }
    fun at(variable: GridVariable): Float = series?.value(variable, layer.sampleTime(epochSec, series.stepSec)) ?: Float.NaN
    return when (layer) {
        WeatherMapLayer.TEMPERATURE -> {
            val celsius = live?.current?.tempC?.toFloat() ?: at(GridVariable.TEMPERATURE_C)
            if (celsius.isNaN()) return unavailable
            val text = formatTemp(celsius.roundToInt(), prefs.useFahrenheit)
            PlaceReading(text, description = text, number = celsius)
        }
        WeatherMapLayer.WIND -> {
            val u = at(GridVariable.WIND_U)
            val v = at(GridVariable.WIND_V)
            val speed = live?.current?.windSpeedMs ?: windSpeed(u, v)
            if (speed.isNaN()) return unavailable
            val from = live?.current?.windDirDeg ?: windFromDegrees(u, v)
            val dir = strings.get(compassShortRes(from))
            PlaceReading(
                value = units.speedNumber(speed),
                unit = units.windLabel,
                above = dir,
                description = strings.get(R.string.map_reading_wind_desc, units.speed(speed), dir),
                number = speed
            )
        }
        WeatherMapLayer.PRECIPITATION -> {
            val mm = at(GridVariable.PRECIPITATION_MM)
            if (mm.isNaN()) return unavailable
            val isSnow = mm >= 0.05f && at(GridVariable.SNOW_FRACTION) >= 0.5f
            val value = if (mm < 0.05f) "0" else units.precipRate(mm)
            // Only the hourly forecast knows thunder; without it this is plain rain or snow
            val isStorm = at(GridVariable.THUNDER) >= 0.5f
            val kind = when {
                mm < 0.05f -> strings.get(R.string.map_reading_dry)
                isStorm -> strings.get(R.string.map_reading_thunderstorm)
                isSnow -> strings.get(R.string.map_reading_snow)
                else -> strings.get(R.string.map_reading_rain)
            }
            val unit = units.precipRateUnit
            PlaceReading(
                value = value,
                unit = unit,
                above = if (mm < 0.05f) "" else kind,
                description = if (mm < 0.05f) kind else strings.get(R.string.map_reading_precip_desc, kind, value, unit),
                number = mm
            )
        }
        WeatherMapLayer.AIR_QUALITY -> {
            val aqi = live?.airQuality?.europeanAqi?.toFloat() ?: at(GridVariable.EUROPEAN_AQI)
            if (aqi.isNaN()) return unavailable
            PlaceReading(
                value = aqi.roundToInt().toString(),
                unit = strings.get(R.string.map_legend_aqi),
                description = strings.get(aqiMapRes(aqi.roundToInt())),
                number = aqi
            )
        }
    }
}

/** Rain is on the map itself, so its pins tell the weather of the place, as the card's dot does. */
internal fun pinReadingFor(
    layer: WeatherMapLayer,
    series: PointSeries?,
    snapshot: WeatherSnapshot?,
    hourOffset: Float,
    epochSec: Double,
    prefs: AppPreferences,
    strings: AppStrings
): PlaceReading {
    if (layer != WeatherMapLayer.PRECIPITATION) {
        return readingFor(layer, series, snapshot, hourOffset, epochSec, prefs, strings)
    }
    val value = placeTemperature(snapshot, prefs)
    return PlaceReading(
        value,
        description = if (value == NO_VALUE) strings.get(R.string.not_available) else value,
        icon = snapshot?.takeIf { it.isLive }?.hourly?.firstOrNull()?.icon
    )
}

internal fun SavedLocation.mapName(strings: AppStrings): String =
    if (isCurrentLocation) strings.get(R.string.my_location) else name

internal val WeatherMapLayer.icon: String
    get() = when (this) {
        WeatherMapLayer.PRECIPITATION -> "drop"
        WeatherMapLayer.TEMPERATURE -> "thermo"
        WeatherMapLayer.WIND -> "wind"
        WeatherMapLayer.AIR_QUALITY -> "aqi"
    }

internal fun legendTitle(layer: WeatherMapLayer, prefs: AppPreferences, strings: AppStrings): String = when (layer) {
    WeatherMapLayer.PRECIPITATION -> strings.get(R.string.map_legend_precipitation)
    WeatherMapLayer.TEMPERATURE -> strings.get(if (prefs.useFahrenheit) R.string.map_legend_temp_f else R.string.map_legend_temp_c)
    WeatherMapLayer.WIND -> strings.get(R.string.map_legend_wind, strings.get(prefs.windUnit.labelRes()))
    WeatherMapLayer.AIR_QUALITY -> strings.get(R.string.map_legend_aqi)
}

internal fun legendLabel(layer: WeatherMapLayer, value: Float, prefs: AppPreferences, strings: AppStrings): String = when (layer) {
    WeatherMapLayer.PRECIPITATION ->
        if (prefs.precipUnit == PrecipUnit.MM && value >= 1f) value.roundToInt().toString()
        else prefs.unitFormat(strings).precipRate(value)
    WeatherMapLayer.TEMPERATURE -> formatTemp(value.roundToInt(), prefs.useFahrenheit)
    WeatherMapLayer.WIND -> prefs.unitFormat(strings).speedNumber(value)
    WeatherMapLayer.AIR_QUALITY -> value.roundToInt().toString()
}

internal fun zoneOf(location: SavedLocation): ZoneId =
    runCatching { ZoneId.of(location.timezoneId) }.getOrDefault(ZoneId.systemDefault())

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

internal fun localTime(epochSec: Double, zone: ZoneId): ZonedDateTime = Instant.ofEpochSecond(epochSec.toLong()).atZone(zone)
internal fun dateLabel(time: ZonedDateTime, locale: Locale): String = formatFullDate(time.toLocalDate(), locale)
internal fun clockLabel(epochMs: Long, zone: ZoneId): String = CLOCK.format(Instant.ofEpochMilli(epochMs).atZone(zone))

internal fun hourLabel(time: ZonedDateTime, is24Hour: Boolean = false): String {
    if (is24Hour) return String.format(Locale.US, "%02d:00", time.hour)
    val hour = time.hour % 12
    return "${if (hour == 0) 12 else hour}${if (time.hour < 12) "AM" else "PM"}"
}

internal fun quarterLabel(time: ZonedDateTime, is24Hour: Boolean = false): String {
    if (is24Hour) return String.format(Locale.US, "%02d:%02d", time.hour, time.minute)
    val hour = time.hour % 12
    return "${if (hour == 0) 12 else hour}:${time.minute.toString().padStart(2, '0')}"
}

/** To ten minutes: finer steps would suggest more than an hourly forecast knows. */
internal fun scrubLabel(time: ZonedDateTime, locale: Locale, is24Hour: Boolean = false): String {
    val minute = time.minute / 10 * 10
    val clock = if (is24Hour) {
        String.format(Locale.US, "%02d:%02d", time.hour, minute)
    } else {
        val hour = time.hour % 12
        "${if (hour == 0) 12 else hour}:${minute.toString().padStart(2, '0')}${if (time.hour < 12) "AM" else "PM"}"
    }
    return "${formatShortWeekday(time.dayOfWeek, locale)} $clock"
}
