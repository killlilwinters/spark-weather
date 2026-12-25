package com.sunsetweather.app.detail

import com.sunsetweather.core.model.DetailDay
import com.sunsetweather.core.model.HourPoint
import com.sunsetweather.core.model.WeatherDetailData
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** A value together with the hour it was read from. */
internal data class Extreme(val value: Float, val hour: HourPoint)

internal data class Span(val min: Extreme, val max: Extreme)

/** Lowest and highest of [select] over the hours that have it, or null if none do. */
internal fun List<HourPoint>.span(select: (HourPoint) -> Float?): Span? {
    var min: Extreme? = null
    var max: Extreme? = null
    for (hour in this) {
        val value = select(hour) ?: continue
        if (min == null || value < min.value) min = Extreme(value, hour)
        if (max == null || value > max.value) max = Extreme(value, hour)
    }
    return if (min != null && max != null) Span(min, max) else null
}

internal fun List<HourPoint>.meanOf(select: (HourPoint) -> Float?): Float? {
    var sum = 0f
    var count = 0
    for (hour in this) {
        sum += select(hour) ?: continue
        count++
    }
    return if (count == 0) null else sum / count
}

/**
 * Sum of [select] over the hours that have it. Null when fewer than [minCount] do, because a total
 * with holes in it would understate what actually falls.
 */
internal fun List<HourPoint>.totalOf(minCount: Int = 1, select: (HourPoint) -> Float?): Float? {
    var sum = 0f
    var count = 0
    for (hour in this) {
        sum += select(hour) ?: continue
        count++
    }
    return if (count < minCount.coerceAtLeast(1)) null else sum
}

internal fun WeatherDetailData.allHours(): List<HourPoint> = days.flatMap { it.hours }

/** The hour containing [nowSec], or null when the data does not cover it. */
internal fun WeatherDetailData.hourAt(nowSec: Long): HourPoint? =
    allHours().lastOrNull { it.epochSec <= nowSec && nowSec - it.epochSec < SECONDS_PER_HOUR }

/** The 24 hours that ended with the hour now in progress. */
internal fun WeatherDetailData.last24h(nowSec: Long): List<HourPoint> =
    allHours().filter { it.epochSec <= nowSec && it.epochSec > nowSec - 24 * SECONDS_PER_HOUR }

/** The 24 hours after the hour now in progress. */
internal fun WeatherDetailData.next24h(nowSec: Long): List<HourPoint> =
    allHours().filter { it.epochSec > nowSec && it.epochSec <= nowSec + 24 * SECONDS_PER_HOUR }

/**
 * Where [nowSec] falls on a day's chart, in hours from its first entry, or null when the day does
 * not contain it.
 */
internal fun DetailDay.nowPosition(nowSec: Long): Float? {
    val first = hours.firstOrNull() ?: return null
    val position = (nowSec - first.epochSec) / SECONDS_PER_HOUR.toFloat()
    return position.takeIf { it >= 0f && it < hours.size }
}

internal fun HourPoint.localHour(zone: ZoneId): Int = Instant.ofEpochSecond(epochSec).atZone(zone).hour

/** Water equivalent of the snow in this hour: Open-Meteo counts 7 cm of snow as 10 mm of water. */
internal fun HourPoint.snowWaterMm(): Float? = snowCm?.let { it * 10f / 7f }

/** Speed-weighted mean wind direction, so a calm hour does not swing the average. */
internal fun List<HourPoint>.prevailingWindDeg(): Float? {
    var x = 0.0
    var y = 0.0
    var count = 0
    for (hour in this) {
        val deg = hour.windDirDeg ?: continue
        val weight = (hour.windMs ?: 1f).toDouble()
        val rad = Math.toRadians(deg.toDouble())
        x += cos(rad) * weight
        y += sin(rad) * weight
        count++
    }
    if (count == 0 || (abs(x) < 1e-6 && abs(y) < 1e-6)) return null
    return ((Math.toDegrees(atan2(y, x)) + 360.0) % 360.0).toFloat()
}

private val CompassShort = listOf(
    "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"
)

private val CompassLong = listOf(
    "north", "north-northeast", "northeast", "east-northeast", "east", "east-southeast", "southeast",
    "south-southeast", "south", "south-southwest", "southwest", "west-southwest", "west",
    "west-northwest", "northwest", "north-northwest"
)

private fun compassIndex(deg: Float): Int = (((deg % 360f + 360f) % 360f + 11.25f) / 22.5f).toInt() % 16

internal fun compassShort(deg: Float?): String = deg?.let { CompassShort[compassIndex(it)] } ?: ""

internal fun compassLong(deg: Float?): String? = deg?.let { CompassLong[compassIndex(it)] }

internal enum class Trend { RISING, STEADY, FALLING }

/** Pressure change over the three hours up to [index]; under 1 hPa counts as steady. */
internal fun pressureTrend(hours: List<HourPoint>, index: Int): Trend? {
    val now = hours.getOrNull(index)?.pressureHpa ?: return null
    val then = hours.getOrNull(index - 3)?.pressureHpa
    val change = if (then != null) {
        now - then
    } else {
        val later = hours.getOrNull(index + 3)?.pressureHpa ?: return null
        later - now
    }
    return when {
        change >= 1f -> Trend.RISING
        change <= -1f -> Trend.FALLING
        else -> Trend.STEADY
    }
}

/** One row of the Beaufort scale; [fromMs] is its lowest wind speed. */
internal data class BeaufortForce(val force: Int, val name: String, val fromMs: Float)

internal val BeaufortScale: List<BeaufortForce> = listOf(
    "Calm" to 0f, "Light air" to 0.5f, "Light breeze" to 1.6f, "Gentle breeze" to 3.3f,
    "Moderate breeze" to 5.5f, "Fresh breeze" to 8f, "Strong breeze" to 10.8f, "Near gale" to 13.9f,
    "Gale" to 17.2f, "Strong gale" to 20.8f, "Storm" to 24.5f, "Violent storm" to 28.5f,
    "Hurricane force" to 32.7f
).mapIndexed { force, (name, from) -> BeaufortForce(force, name, from) }

/** Speeds are classed after rounding to a tenth, which is how the table states its limits. */
internal fun beaufortOf(ms: Float): BeaufortForce {
    val tenths = Math.round(ms * 10f) / 10f
    return BeaufortScale.last { tenths >= it.fromMs || it.force == 0 }
}

internal const val SECONDS_PER_HOUR = 3600L
