package com.sparkweather.app.map

import com.sparkweather.app.detail.unitFormat
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.GridVariable
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.PointSeries
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherMapLayer
import com.sparkweather.core.model.WeatherSnapshot
import com.sparkweather.core.model.WindUnit
import com.sparkweather.core.model.PrecipUnit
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
    val description: String = "Not available",
    val number: Float = Float.NaN,
    /** Drawn under the value of the selected pin. */
    val icon: HourlyIconKind? = null
)

private const val SNAPSHOT_IS_NOW_MS = 3_600_000L

internal fun readingFor(
    layer: WeatherMapLayer,
    series: PointSeries?,
    snapshot: WeatherSnapshot?,
    hourOffset: Float,
    epochSec: Double,
    prefs: AppPreferences
): PlaceReading {
    // At "Now" agree with the main screen, which shows the measured-now values of the same source
    val live = snapshot?.takeIf {
        hourOffset == 0f && it.isLive && System.currentTimeMillis() - it.fetchedAtEpochMs < SNAPSHOT_IS_NOW_MS
    }
    fun at(variable: GridVariable): Float = series?.value(variable, layer.sampleTime(epochSec, series.stepSec)) ?: Float.NaN
    return when (layer) {
        WeatherMapLayer.TEMPERATURE -> {
            val celsius = live?.current?.tempC?.toFloat() ?: at(GridVariable.TEMPERATURE_C)
            if (celsius.isNaN()) return PlaceReading(NO_VALUE)
            val text = formatTemp(celsius.roundToInt(), prefs.useFahrenheit)
            PlaceReading(text, description = text, number = celsius)
        }
        WeatherMapLayer.WIND -> {
            val u = at(GridVariable.WIND_U)
            val v = at(GridVariable.WIND_V)
            val speed = live?.current?.windSpeedMs ?: windSpeed(u, v)
            if (speed.isNaN()) return PlaceReading(NO_VALUE)
            val from = live?.current?.windDirDeg ?: windFromDegrees(u, v)
            PlaceReading(
                value = prefs.windUnit.formatSpeedValue(speed),
                unit = prefs.windUnit.label,
                above = compass(from),
                description = "${prefs.windUnit.formatSpeed(speed)} from ${compass(from)}",
                number = speed
            )
        }
        WeatherMapLayer.PRECIPITATION -> {
            val mm = at(GridVariable.PRECIPITATION_MM)
            if (mm.isNaN()) return PlaceReading(NO_VALUE)
            val isSnow = mm >= 0.05f && at(GridVariable.SNOW_FRACTION) >= 0.5f
            val units = prefs.unitFormat()
            val value = if (mm < 0.05f) "0" else units.precipRate(mm)
            // Only the hourly forecast knows thunder; without it this is plain rain or snow
            val isStorm = at(GridVariable.THUNDER) >= 0.5f
            val kind = if (mm < 0.05f) "Dry" else if (isStorm) "Thunderstorm" else if (isSnow) "Snow" else "Rain"
            val unit = units.precipRateUnit
            PlaceReading(value, unit, if (mm < 0.05f) "" else kind, if (mm < 0.05f) "Dry" else "$kind, $value $unit", mm)
        }
        WeatherMapLayer.AIR_QUALITY -> {
            val aqi = live?.airQuality?.europeanAqi?.toFloat() ?: at(GridVariable.EUROPEAN_AQI)
            if (aqi.isNaN()) return PlaceReading(NO_VALUE)
            PlaceReading(aqi.roundToInt().toString(), "EU AQI", description = aqiName(aqi.roundToInt()), number = aqi)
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
    prefs: AppPreferences
): PlaceReading {
    if (layer != WeatherMapLayer.PRECIPITATION) return readingFor(layer, series, snapshot, hourOffset, epochSec, prefs)
    val value = placeTemperature(snapshot, prefs)
    return PlaceReading(
        value,
        description = if (value == NO_VALUE) "Not available" else value,
        icon = snapshot?.takeIf { it.isLive }?.hourly?.firstOrNull()?.icon
    )
}

internal fun aqiName(aqi: Int): String = when {
    aqi <= 20 -> "Good"
    aqi <= 40 -> "Fair"
    aqi <= 60 -> "Moderate"
    aqi <= 80 -> "Poor"
    aqi <= 100 -> "Very poor"
    else -> "Extremely poor"
}

private val COMPASS = listOf("N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW")

internal fun compass(degrees: Float): String = COMPASS[Math.floorMod((degrees / 22.5f).roundToInt(), 16)]

internal val SavedLocation.mapName: String get() = if (isCurrentLocation) "My Location" else name

internal fun WeatherMapLayer.timelineTitle(): String = when (this) {
    WeatherMapLayer.PRECIPITATION -> "Forecast"
    WeatherMapLayer.TEMPERATURE -> "Temperature"
    WeatherMapLayer.WIND -> "Wind Speed"
    WeatherMapLayer.AIR_QUALITY -> "Air Quality"
}

internal val WeatherMapLayer.icon: String
    get() = when (this) {
        WeatherMapLayer.PRECIPITATION -> "drop"
        WeatherMapLayer.TEMPERATURE -> "thermo"
        WeatherMapLayer.WIND -> "wind"
        WeatherMapLayer.AIR_QUALITY -> "aqi"
    }

internal fun legendTitle(layer: WeatherMapLayer, prefs: AppPreferences): String = when (layer) {
    WeatherMapLayer.PRECIPITATION -> "Precipitation"
    WeatherMapLayer.TEMPERATURE -> if (prefs.useFahrenheit) "Temp (°F)" else "Temp (°C)"
    WeatherMapLayer.WIND -> "Wind (${prefs.windUnit.label})"
    WeatherMapLayer.AIR_QUALITY -> "EU AQI"
}

internal fun legendLabel(layer: WeatherMapLayer, value: Float, prefs: AppPreferences): String = when (layer) {
    WeatherMapLayer.PRECIPITATION ->
        if (prefs.precipUnit == PrecipUnit.MM && value >= 1f) value.roundToInt().toString()
        else prefs.unitFormat().precipRate(value)
    WeatherMapLayer.TEMPERATURE -> formatTemp(value.roundToInt(), prefs.useFahrenheit)
    WeatherMapLayer.WIND -> prefs.windUnit.formatSpeedValue(value)
    WeatherMapLayer.AIR_QUALITY -> value.roundToInt().toString()
}

internal fun zoneOf(location: SavedLocation): ZoneId =
    runCatching { ZoneId.of(location.timezoneId) }.getOrDefault(ZoneId.systemDefault())

private val DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)
private val SHORT_DAY = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

internal fun localTime(epochSec: Double, zone: ZoneId): ZonedDateTime = Instant.ofEpochSecond(epochSec.toLong()).atZone(zone)
internal fun dateLabel(time: ZonedDateTime): String = DATE.format(time)
internal fun clockLabel(epochMs: Long, zone: ZoneId): String = CLOCK.format(Instant.ofEpochMilli(epochMs).atZone(zone))

internal fun hourLabel(time: ZonedDateTime): String {
    val hour = time.hour % 12
    return "${if (hour == 0) 12 else hour}${if (time.hour < 12) "AM" else "PM"}"
}

internal fun quarterLabel(time: ZonedDateTime): String {
    val hour = time.hour % 12
    return "${if (hour == 0) 12 else hour}:${time.minute.toString().padStart(2, '0')}"
}

/** To ten minutes: finer steps would suggest more than an hourly forecast knows. */
internal fun scrubLabel(time: ZonedDateTime): String {
    val hour = time.hour % 12
    val minute = time.minute / 10 * 10
    val clock = "${if (hour == 0) 12 else hour}:${minute.toString().padStart(2, '0')}${if (time.hour < 12) "AM" else "PM"}"
    return "${SHORT_DAY.format(time)} $clock"
}

internal val WindUnit.pinLabel: String get() = label.uppercase()
