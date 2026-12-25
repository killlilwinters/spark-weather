package com.sunsetweather.app.widget

import com.sunsetweather.core.model.HourlyIconKind
import com.sunsetweather.core.model.WeatherCondition
import com.sunsetweather.core.model.WeatherSnapshot
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

internal data class HourSlot(val label: String, val tempC: Int, val icon: HourlyIconKind)

internal data class DaySlot(val label: String, val lowC: Int, val highC: Int, val icon: HourlyIconKind)

/** What a widget shows at one instant. Null values are unknown and draw as "--". */
internal data class WidgetForecast(
    val tempC: Int?,
    val conditionLabel: String,
    val icon: HourlyIconKind?,
    val highC: Int?,
    val lowC: Int?,
    val sky: WeatherCondition,
    val isDaylight: Boolean,
    val hours: List<HourSlot>,
    val days: List<DaySlot>,
    /** Set once the data is old enough that its age matters. */
    val updatedLabel: String?
)

/** How long the fetched "current" values are preferred over the forecast for the present hour. */
private const val CurrentValidMs = 60 * 60_000L
private const val StaleAfterMs = 90 * 60_000L
private const val SunriseElevationDeg = -0.83f
private val ClockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

/**
 * Re-reads a cached snapshot for [nowMs]. The forecast lists carry no timestamps: hour 0 is the
 * hour of the fetch and day 0 its date, both in the city's zone.
 */
internal fun widgetForecast(
    snapshot: WeatherSnapshot,
    nowMs: Long,
    solarElevationDeg: Float,
    deviceZone: ZoneId
): WidgetForecast {
    val zone = runCatching { ZoneId.of(snapshot.location.timezoneId) }.getOrDefault(deviceZone)
    val fetched = Instant.ofEpochMilli(snapshot.fetchedAtEpochMs).atZone(zone)
    val now = Instant.ofEpochMilli(nowMs).atZone(zone)
    val firstHour = fetched.truncatedTo(ChronoUnit.HOURS)

    val hourIndex = ChronoUnit.HOURS.between(firstHour, now).coerceAtLeast(0).toInt()
    val dayIndex = ChronoUnit.DAYS.between(fetched.toLocalDate(), now.toLocalDate()).coerceAtLeast(0).toInt()
    val ageMs = nowMs - snapshot.fetchedAtEpochMs
    val isDaylight = solarElevationDeg > SunriseElevationDeg

    val today = snapshot.daily.getOrNull(dayIndex)
    val hour = snapshot.hourly.getOrNull(hourIndex)
    val current = snapshot.current.takeIf { ageMs < CurrentValidMs && today != null }

    val rawIcon = if (current != null) {
        hour?.icon ?: current.condition.iconKind()
    } else {
        hour?.icon ?: today?.icon
    }
    val icon = rawIcon?.forDaylight(isDaylight)
    val tempC = current?.tempC ?: hour?.tempC?.takeIf { today != null }

    val hours = snapshot.hourly.drop(hourIndex).takeIf { today != null }.orEmpty()
        .mapIndexed { offset, item ->
            if (offset == 0) {
                HourSlot("Now", tempC ?: item.tempC, icon ?: item.icon)
            } else {
                HourSlot(hourLabel(firstHour.plusHours((hourIndex + offset).toLong())), item.tempC, item.icon)
            }
        }
    val days = snapshot.daily.drop(dayIndex).mapIndexed { offset, item ->
        val date = fetched.toLocalDate().plusDays((dayIndex + offset).toLong())
        val label = if (offset == 0) "Today" else date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
        DaySlot(label, item.lowC, item.highC, item.icon)
    }

    return WidgetForecast(
        tempC = tempC,
        conditionLabel = current?.conditionLabel ?: icon?.label() ?: "Out of date",
        icon = icon,
        highC = today?.highC,
        lowC = today?.lowC,
        sky = skyFor(icon, solarElevationDeg),
        isDaylight = isDaylight,
        hours = hours,
        days = days,
        updatedLabel = if (ageMs >= StaleAfterMs) updatedLabel(snapshot.fetchedAtEpochMs, nowMs, deviceZone) else null
    )
}

private fun updatedLabel(fetchedMs: Long, nowMs: Long, zone: ZoneId): String {
    val fetched = Instant.ofEpochMilli(fetchedMs).atZone(zone)
    val clock = fetched.format(ClockFormat)
    return if (fetched.toLocalDate() == Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()) {
        "Updated $clock"
    } else {
        "Updated ${fetched.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)} $clock"
    }
}

private fun hourLabel(time: ZonedDateTime): String {
    val hour = time.hour
    return "${(hour + 11) % 12 + 1}${if (hour < 12) "AM" else "PM"}"
}

/** Only clear skies have separate day and night art. */
private fun HourlyIconKind.forDaylight(isDaylight: Boolean): HourlyIconKind = when {
    this == HourlyIconKind.SUN && !isDaylight -> HourlyIconKind.CLEAR_NIGHT
    this == HourlyIconKind.CLEAR_NIGHT && isDaylight -> HourlyIconKind.SUN
    this == HourlyIconKind.PARTLY_CLOUDY_NIGHT && isDaylight -> HourlyIconKind.CLOUDY
    else -> this
}

private fun WeatherCondition.iconKind(): HourlyIconKind = when (this) {
    WeatherCondition.CLEAR_DAY, WeatherCondition.SUNSET -> HourlyIconKind.SUN
    WeatherCondition.CLEAR_NIGHT -> HourlyIconKind.CLEAR_NIGHT
    WeatherCondition.PARTLY_CLOUDY_NIGHT -> HourlyIconKind.PARTLY_CLOUDY_NIGHT
    WeatherCondition.HEAVY_RAIN -> HourlyIconKind.HEAVY_RAIN
    WeatherCondition.THUNDERSTORM -> HourlyIconKind.THUNDERSTORM
    WeatherCondition.SNOW -> HourlyIconKind.SNOW
    WeatherCondition.FOG -> HourlyIconKind.FOG
}

private fun HourlyIconKind.label(): String = when (this) {
    HourlyIconKind.SUN -> "Sunny"
    HourlyIconKind.CLEAR_NIGHT -> "Clear"
    HourlyIconKind.PARTLY_CLOUDY_NIGHT -> "Partly Cloudy"
    HourlyIconKind.CLOUDY -> "Cloudy"
    HourlyIconKind.LIGHT_RAIN -> "Light Rain"
    HourlyIconKind.MOD_RAIN -> "Rain"
    HourlyIconKind.HEAVY_RAIN -> "Heavy Rain"
    HourlyIconKind.THUNDERSTORM -> "Thunderstorm"
    HourlyIconKind.SNOW -> "Snow"
    HourlyIconKind.FOG -> "Fog"
}

private fun skyFor(icon: HourlyIconKind?, solarElevationDeg: Float): WeatherCondition {
    val lowSun = solarElevationDeg > -4f && solarElevationDeg < 7f
    return when (icon) {
        HourlyIconKind.SUN, HourlyIconKind.CLEAR_NIGHT -> when {
            lowSun -> WeatherCondition.SUNSET
            solarElevationDeg > SunriseElevationDeg -> WeatherCondition.CLEAR_DAY
            else -> WeatherCondition.CLEAR_NIGHT
        }
        HourlyIconKind.LIGHT_RAIN, HourlyIconKind.MOD_RAIN, HourlyIconKind.HEAVY_RAIN -> WeatherCondition.HEAVY_RAIN
        HourlyIconKind.THUNDERSTORM -> WeatherCondition.THUNDERSTORM
        HourlyIconKind.SNOW -> WeatherCondition.SNOW
        HourlyIconKind.FOG -> WeatherCondition.FOG
        HourlyIconKind.CLOUDY, HourlyIconKind.PARTLY_CLOUDY_NIGHT, null -> WeatherCondition.PARTLY_CLOUDY_NIGHT
    }
}
