package com.sunsetweather.core.model

/** Whether the sun (or civil twilight) crosses its threshold on a day, or stays on one side of it. */
enum class SunDayState { NORMAL, POLAR_DAY, POLAR_NIGHT }

/** Apparent solar elevation above the horizon at one instant. */
data class SunElevationPoint(val epochSec: Long, val elevationDeg: Float)

/**
 * Averages for one month. Times are minutes after local midnight on the wall clock (0..1439), so a
 * sunset shortly after midnight reads as a small number. They are null when no day of the month has
 * that event; [polarDayCount] and [polarNightCount] say why.
 */
data class MonthSunTimes(
    val month: Int,
    val avgSunriseMinute: Int?,
    val avgSunsetMinute: Int?,
    val avgDaylightSec: Long,
    val polarDayCount: Int,
    val polarNightCount: Int
)

/**
 * Sun data for one local [date]. Events belong to the solar day around [solarNoonEpochSec], so near
 * the polar circle [sunsetEpochSec] can fall after midnight, on the next calendar date.
 */
data class SunDetails(
    /** ISO yyyy-MM-dd, local to the location. */
    val date: String,
    val timezoneId: String,
    /** POLAR_DAY: the sun does not set; POLAR_NIGHT: it does not rise. */
    val state: SunDayState,
    /** The same for civil twilight (-6°), which decides first and last light. */
    val twilightState: SunDayState,
    val firstLightEpochSec: Long?,
    val sunriseEpochSec: Long?,
    val solarNoonEpochSec: Long,
    val sunsetEpochSec: Long?,
    val lastLightEpochSec: Long?,
    val daylightSec: Long,
    /** Every 10 minutes from local midnight to the next local midnight, both included. */
    val curve: List<SunElevationPoint>,
    /** January to December of [date]'s year. */
    val months: List<MonthSunTimes>,
    val longestDaylightSec: Long,
    /** First day of [date]'s year that reaches [longestDaylightSec]. */
    val longestDaylightDate: String
)
