package com.sparkweather.app.widget

import com.sparkweather.app.AppStrings
import com.sparkweather.app.R
import com.sparkweather.app.clockLabel
import com.sparkweather.app.displayCondition
import com.sparkweather.app.displayDayShort
import com.sparkweather.app.displayHourLabel
import com.sparkweather.app.on24HourClock
import com.sparkweather.app.zoneOf
import com.sparkweather.core.data.OUT_OF_DATE
import com.sparkweather.core.data.SUNRISE_ELEVATION_DEG
import com.sparkweather.core.data.forDaylight
import com.sparkweather.core.data.label
import com.sparkweather.core.data.readAt
import com.sparkweather.core.model.AstronomyInfo
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.SunEvent
import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.model.WeatherSnapshot
import java.time.ZoneId

internal data class HourReading(
    val label: String,
    val tempC: Int,
    val icon: HourlyIconKind,
    /** Water that falls in this hour. */
    val precipMm: Float = 0f,
    val isSnow: Boolean = false,
    /** A sunrise or sunset that stands among the hours, at the minute [label] says, instead of an hour. */
    val sun: SunEvent? = null
)

/** What a widget shows at one instant. Null values are unknown and draw as "--". */
internal data class WidgetReading(
    val tempC: Int?,
    val conditionLabel: String,
    val icon: HourlyIconKind?,
    val highC: Int?,
    val lowC: Int?,
    val hours: List<HourReading>,
    val days: List<DaySlot>,
    /** Set once the data is old enough that its age matters. */
    val updatedLabel: String?,
    val waveHeightM: Float?,
    /** The whole reading, for the cards. */
    val shown: WeatherSnapshot,
    /** When the rain or snow that falls now ends, or when it begins. Null in a storm, which is worth its name. */
    val fall: String? = null
) {
    /** It falls now or within the next hours: the hours give way to a chart of it. */
    val isWet: Boolean get() = plainHours.take(FALL_BEGINS_WITHIN + 1).any { it.precipMm >= WET_HOUR_MM }

    /** The sky as the main screen would draw it now. */
    val scene: WeatherSceneState get() = shown.toSceneState()

    /** The hours alone, without sunrise and sunset. */
    val plainHours: List<HourReading> get() = hours.filter { it.sun == null }
}

/**
 * A cached snapshot read for [nowMs] as the app reads it, see [readAt]. [astronomy] and [sunEvents]
 * are worked out for the same moment: the stored ones are those of the fetch.
 */
internal fun widgetReading(
    snapshot: WeatherSnapshot,
    nowMs: Long,
    astronomy: AstronomyInfo,
    sunEvents: List<SunEvent>,
    deviceZone: ZoneId,
    strings: AppStrings,
    is24Hour: Boolean = true
): WidgetReading {
    val shown = snapshot.readAt(nowMs, astronomy, sunEvents)
    val ageMs = nowMs - snapshot.fetchedAtEpochMs
    val isDaylight = astronomy.solarElevationDeg > SUNRISE_ELEVATION_DEG

    val today = shown.daily.firstOrNull()
    val hour = shown.hourly.firstOrNull()
    val current = shown.current.takeUnless { shown.isOutdated }

    val rawIcon = hour?.icon ?: current?.condition?.iconKind() ?: today?.icon
    val icon = rawIcon?.forDaylight(isDaylight)
    val tempC = shown.current.tempC

    val zone = zoneOf(snapshot.location.timezoneId)
    val hourly = if (is24Hour) shown.hourly.on24HourClock(zone) else shown.hourly
    val plainHours = hourly.mapIndexed { offset, item ->
        HourReading(
            label = strings.displayHourLabel(item.time),
            tempC = if (offset == 0) tempC ?: item.tempC else item.tempC,
            icon = if (offset == 0) icon ?: item.icon else item.icon,
            precipMm = item.precipMm,
            isSnow = item.isSnow
        )
    }
    val hours = withSun(plainHours, hourly.map { it.epochSec }, shown.sunEvents, nowMs / 1000) { clockLabel(it, zone, is24Hour) }
    val days = shown.daily.map { DaySlot(strings.displayDayShort(it.day), it.lowC, it.highC, it.icon) }

    val canonicalCondition = shown.current.conditionLabel.takeIf { current != null || hour != null }
        ?: icon?.label ?: OUT_OF_DATE

    return WidgetReading(
        tempC = tempC,
        // Past the stored hours the day still has its forecast, which its icon names
        conditionLabel = strings.displayCondition(canonicalCondition),
        icon = icon,
        highC = today?.highC,
        lowC = today?.lowC,
        hours = hours,
        days = days,
        waveHeightM = shown.waves?.heightAt(nowMs / 1000),
        shown = shown,
        fall = if (icon == HourlyIconKind.THUNDERSTORM) null else fallSentence(plainHours, strings) { i ->
            // "17" alone would not be a time in a sentence
            if (is24Hour) clockLabel(hourly[i].epochSec, zone, is24Hour = true) else plainHours[i].label
        },
        updatedLabel = if (ageMs >= StaleAfterMs) {
            updatedLabel(snapshot.fetchedAtEpochMs, nowMs, deviceZone, strings, is24Hour)
        } else {
            null
        }
    )
}

/** Sets each of [events] in front of the first hour that begins after it. */
private fun withSun(
    hours: List<HourReading>,
    startsSec: List<Long>,
    events: List<SunEvent>,
    nowSec: Long,
    label: (Long) -> String
): List<HourReading> = buildList {
    val left = events.filter { it.epochSec > nowSec }.sortedBy { it.epochSec }.toMutableList()
    hours.forEachIndexed { i, hour ->
        while (i > 0 && left.isNotEmpty() && left.first().epochSec <= startsSec[i]) {
            val event = left.removeAt(0)
            // The temperature is that of the hour it falls in; it is never drawn as the sun's own
            add(HourReading(label(event.epochSec), hours[i - 1].tempC, hours[i - 1].icon, sun = event))
        }
        add(hour)
    }
}

/** Less than this in an hour is not called rain. */
internal const val WET_HOUR_MM = 0.1f

/** How many of the coming hours a widget looks at for rain, and in how many of them it has to begin. */
internal const val FALL_HOURS = 12
private const val FALL_BEGINS_WITHIN = 3

/**
 * "Rain until 5PM" or "Snow from 3PM". The forecast knows hours and not minutes, so no more is said. Null
 * when it stays dry for the next hours, or when what falls now goes on for longer than is looked at.
 */
internal fun fallSentence(hours: List<HourReading>, strings: AppStrings, clock: (Int) -> String): String? {
    val ahead = hours.take(FALL_HOURS)
    val begins = ahead.indexOfFirst { it.precipMm >= WET_HOUR_MM }
    if (begins < 0 || begins > FALL_BEGINS_WITHIN) return null
    val isSnow = ahead[begins].isSnow
    if (begins > 0) {
        return strings.get(if (isSnow) R.string.widget_snow_from else R.string.widget_rain_from, clock(begins))
    }
    val ends = ahead.indexOfFirst { it.precipMm < WET_HOUR_MM }
    if (ends < 0) return null
    return strings.get(if (isSnow) R.string.widget_snow_until else R.string.widget_rain_until, clock(ends))
}
