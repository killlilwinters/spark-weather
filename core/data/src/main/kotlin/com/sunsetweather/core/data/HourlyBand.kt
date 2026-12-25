package com.sunsetweather.core.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** How many days ahead one download of the hourly history can serve. */
internal const val BAND_DAYS_AHEAD = 30

@Serializable
internal data class HourlyTempDto(val hourly: Hourly) {
    @Serializable
    data class Hourly(
        val time: List<Long>,
        @SerialName("temperature_2m") val temperature: List<Float?>
    )
}

/** 10th and 90th percentile per local hour for one date. */
@Serializable
internal data class Band(val p10: List<Float>, val p90: List<Float>)

/** The reduced hourly history: a band for each of the next 31 dates, keyed by ISO date. */
@Serializable
internal data class HourlyBandBlock(val lastYear: Int, val days: Map<String, Band>)

/** The part of one year's history that the block built on [today] needs. */
internal fun bandRange(today: LocalDate, year: Int): Pair<LocalDate, LocalDate> {
    val anchor = today.withYear(year)
    return anchor.minusDays(NORMAL_WINDOW_DAYS.toLong()) to
        anchor.plusDays((BAND_DAYS_AHEAD + NORMAL_WINDOW_DAYS).toLong())
}

/**
 * Reduces one download per year to the bands. Hours are read with [utcOffsetSec], the location's
 * current offset, so that old clock rules do not shift them against today's forecast.
 */
internal fun hourlyBandBlock(
    today: LocalDate,
    lastYear: Int,
    utcOffsetSec: Int,
    years: Map<Int, HourlyTempDto>
): HourlyBandBlock {
    val byLocalHour = HashMap<Long, Float>()
    for (dto in years.values) {
        dto.hourly.time.forEachIndexed { i, time ->
            val value = dto.hourly.temperature.getOrNull(i) ?: return@forEachIndexed
            byLocalHour[Math.floorDiv(time + utcOffsetSec, 3600L)] = value
        }
    }
    val days = LinkedHashMap<String, Band>()
    for (ahead in 0..BAND_DAYS_AHEAD) {
        val hours = List(24) { hour ->
            buildList {
                for (year in years.keys) {
                    val center = today.withYear(year).plusDays(ahead.toLong())
                    for (offset in -NORMAL_WINDOW_DAYS..NORMAL_WINDOW_DAYS) {
                        val day = center.plusDays(offset.toLong()).toEpochDay()
                        byLocalHour[day * 24 + hour]?.let(::add)
                    }
                }
            }
        }
        if (hours.any { it.isEmpty() }) continue
        days[today.plusDays(ahead.toLong()).toString()] =
            Band(hours.map { percentile(it, 10f) }, hours.map { percentile(it, 90f) })
    }
    return HourlyBandBlock(lastYear, days)
}
