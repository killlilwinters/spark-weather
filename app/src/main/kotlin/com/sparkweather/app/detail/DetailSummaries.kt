package com.sparkweather.app.detail

import androidx.annotation.StringRes
import com.sparkweather.app.AppStrings
import com.sparkweather.app.R
import com.sparkweather.app.aqiInlineRes
import com.sparkweather.app.compassLongRes
import com.sparkweather.app.forMonthRes
import com.sparkweather.app.dayAndMonth
import com.sparkweather.app.inlineRes
import com.sparkweather.app.onWeekdayRes
import com.sparkweather.app.possessiveDayRes
import com.sparkweather.app.subjectDayRes
import com.sparkweather.app.titleFirst
import com.sparkweather.app.uvCategoryRes
import com.sparkweather.app.visibilityWordRes
import com.sparkweather.core.model.ClimateNormals
import com.sparkweather.core.model.DetailDay
import com.sparkweather.core.model.HourPoint
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.MonthNormal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Which metric a daily comparison sentence compares with yesterday. */
internal enum class ComparisonMetric(
    @get:StringRes val similarRes: Int,
    @get:StringRes val higherRes: Int,
    @get:StringRes val lowerRes: Int
) {
    TEMPERATURE(R.string.comparison_temp_similar, R.string.comparison_temp_higher, R.string.comparison_temp_lower),
    UV(R.string.comparison_uv_similar, R.string.comparison_uv_higher, R.string.comparison_uv_lower),
    WIND(R.string.comparison_wind_similar, R.string.comparison_wind_higher, R.string.comparison_wind_lower),
    HUMIDITY(R.string.comparison_humidity_similar, R.string.comparison_humidity_higher, R.string.comparison_humidity_lower),
    VISIBILITY(R.string.comparison_visibility_similar, R.string.comparison_visibility_higher, R.string.comparison_visibility_lower),
    AIR_QUALITY(R.string.comparison_aqi_similar, R.string.comparison_aqi_higher, R.string.comparison_aqi_lower)
}

/**
 * Every sentence the detail sheets generate from data. Pure text: no Compose, so it is unit tested
 * directly against the real string resources. Anything missing drops its clause; nothing is ever filled in.
 *
 * [current] is the hour in progress and is only passed for today.
 */
internal class DetailSummaries(
    private val units: UnitFormat,
    private val zone: ZoneId,
    private val is24Hour: Boolean,
    private val strings: AppStrings = units.strings
) {
    fun time(epochSec: Long): String {
        val pattern = if (is24Hour) "HH:mm" else "h:mm a"
        return Instant.ofEpochSecond(epochSec).atZone(zone).format(DateTimeFormatter.ofPattern(pattern, Locale.US))
    }

    /** An hour of the day as it reads in a sentence: "14:00" or "2 PM". */
    fun hourName(epochSec: Long): String {
        val hour = Instant.ofEpochSecond(epochSec).atZone(zone).hour
        return if (is24Hour) String.format(Locale.ROOT, "%02d:00", hour) else twelveHour(hour)
    }

    /** "Today", "Yesterday" or the weekday. */
    fun dayName(day: DetailDay): String = when (day.dayOffset) {
        0 -> strings.get(R.string.today)
        -1 -> strings.get(R.string.yesterday)
        else -> runCatching {
            LocalDate.parse(day.date).dayOfWeek
                .getDisplayName(TextStyle.FULL_STANDALONE, strings.locale)
                .titleFirst(strings.locale)
        }.getOrDefault(strings.get(R.string.this_day))
    }

    /** "Today", "Yesterday" or "On Saturday", to open a sentence. */
    private fun onDay(day: DetailDay): String = when (day.dayOffset) {
        0 -> strings.get(R.string.today)
        -1 -> strings.get(R.string.yesterday)
        else -> runCatching {
            strings.get(onWeekdayRes(LocalDate.parse(day.date).dayOfWeek))
        }.getOrDefault(strings.get(R.string.this_day))
    }

    private fun possessiveDay(day: DetailDay): String = strings.get(possessiveDayRes(day))

    private fun subjectDay(day: DetailDay): String = strings.get(subjectDayRes(day))

    /** [coming] are the hours after [current], for what changes next. */
    fun temperature(day: DetailDay, current: HourPoint?, coming: List<HourPoint> = emptyList()): String {
        val temps = day.hours.span { it.tempC }
        val feels = day.hours.span { it.feelsLikeC }
        val sentences = mutableListOf<String>()
        val nowTemp = current?.tempC
        if (nowTemp != null) {
            sentences += strings.get(nowTempRes(current.icon), units.temp(nowTemp))
            val nowFeels = current.feelsLikeC
            if (nowFeels != null && units.tempDifference(nowFeels, nowTemp) != 0) {
                sentences += strings.get(feltBecauseRes(current, nowFeels - nowTemp), units.temp(nowFeels))
            }
            outlook(current, coming)?.let { sentences += it }
        }

        val low = day.lowC ?: temps?.min?.value
        val high = day.highC ?: temps?.max?.value
        val felt = feels?.let { rangeText(it.min.value, it.max.value) }
        if (current != null) {
            if (low != null && high != null) {
                val same = units.temp(low) == units.temp(high)
                sentences += when {
                    same && felt != null -> strings.get(R.string.summary_temp_today_stays_felt, units.temp(high), felt)
                    same -> strings.get(R.string.summary_temp_today_stays, units.temp(high))
                    felt != null -> strings.get(R.string.summary_temp_today_range_felt, rangeText(low, high), felt)
                    else -> strings.get(R.string.summary_temp_today_range, rangeText(low, high))
                }
            }
        } else {
            val past = day.dayOffset < 0
            if (low != null && high != null) {
                val minExt = temps?.min
                val maxExt = temps?.max
                sentences += if (minExt != null && maxExt != null) {
                    strings.get(
                        if (past) R.string.summary_temp_day_past_times else R.string.summary_temp_day_future_times,
                        possessiveDay(day),
                        units.temp(low),
                        hourName(minExt.hour.epochSec),
                        hourName(minExt.hour.epochSec + SECONDS_PER_HOUR),
                        units.temp(high),
                        hourName(maxExt.hour.epochSec),
                        hourName(maxExt.hour.epochSec + SECONDS_PER_HOUR)
                    )
                } else {
                    strings.get(
                        if (past) R.string.summary_temp_day_past_plain else R.string.summary_temp_day_future_plain,
                        possessiveDay(day),
                        units.temp(low),
                        units.temp(high)
                    )
                }
            }
            if (felt != null) {
                sentences += strings.get(
                    if (past) R.string.summary_temp_felt_range_past else R.string.summary_temp_felt_range_future,
                    felt
                )
            }
            val difference = day.hours.meanOf { hour -> hour.feelsLikeC?.let { f -> hour.tempC?.let { f - it } } }
            if (difference != null && abs(difference) >= 1f) {
                val res = when {
                    difference < 0 && past -> R.string.summary_temp_cause_wind_past
                    difference < 0 -> R.string.summary_temp_cause_wind_future
                    past -> R.string.summary_temp_cause_humidity_past
                    else -> R.string.summary_temp_cause_humidity_future
                }
                sentences += strings.get(res)
            }
        }
        return sentences.joined(strings.get(R.string.summary_temp_empty))
    }

    private fun rangeText(fromC: Float, toC: Float): String {
        val from = units.temp(fromC)
        val to = units.temp(toC)
        return if (from == to) to else strings.get(R.string.summary_temp_range_to, from, to)
    }

    @StringRes
    private fun feltBecauseRes(hour: HourPoint, difference: Float): Int = when {
        difference < 0 && (hour.windMs ?: 0f) >= 1.5f -> R.string.summary_temp_felt_wind_colder
        difference < 0 -> R.string.summary_temp_felt_colder
        (hour.humidityPct ?: 0) >= 60 -> R.string.summary_temp_felt_humidity_warmer
        else -> R.string.summary_temp_felt_warmer
    }

    /** What the sky does next: the first change in the coming hours, or that there is none. */
    private fun outlook(current: HourPoint, coming: List<HourPoint>): String? {
        val now = current.icon?.let(::skyGroupRes) ?: return null
        if (coming.isEmpty()) return null
        for (hour in coming) {
            val sky = hour.icon?.let(::skyGroupRes) ?: continue
            if (sky != now) {
                return strings.get(R.string.summary_outlook_change, strings.get(sky), hourName(hour.epochSec))
            }
        }
        val spanRes = when (Instant.ofEpochSecond(current.epochSec).atZone(zone).hour) {
            in 5..11 -> R.string.summary_outlook_morning
            in 12..16 -> R.string.summary_outlook_afternoon
            in 17..19 -> R.string.summary_outlook_evening
            else -> R.string.summary_outlook_night
        }
        return strings.get(spanRes, strings.get(now))
    }

    fun precipitation(day: DetailDay, last24h: Float?, next24h: Float?, isToday: Boolean, nextSnowCm: Float? = null): String {
        val sentences = mutableListOf<String>()
        if (isToday && last24h != null) {
            sentences += if (last24h <= 0f) {
                strings.get(R.string.summary_precip_last_24h_none)
            } else {
                strings.get(R.string.summary_precip_last_24h_amount, units.precipAmount(last24h).inSentence())
            }
        }
        val total = day.precipMm ?: day.hours.totalOf { it.precipMm }
        val snow = day.hours.totalOf { it.snowCm } ?: 0f
        if (total != null) {
            val past = day.dayOffset < 0
            sentences += when {
                total <= 0f -> strings.get(
                    if (past) R.string.summary_precip_dry_past else R.string.summary_precip_dry_future,
                    subjectDay(day)
                )
                snow > 0f -> strings.get(
                    if (past) R.string.summary_precip_snow_past else R.string.summary_precip_snow_future,
                    possessiveDay(day),
                    units.snowDepth(snow).inSentence(),
                    units.precipAmount(total).inSentence()
                )
                else -> strings.get(
                    if (past) R.string.summary_precip_total_past else R.string.summary_precip_total_future,
                    possessiveDay(day),
                    units.precipAmount(total).inSentence()
                )
            }
        }
        if (isToday && next24h != null) {
            sentences += when {
                next24h <= 0f -> strings.get(R.string.summary_precip_next_24h_none)
                nextSnowCm != null && nextSnowCm > 0f -> strings.get(
                    R.string.summary_precip_next_24h_snow,
                    units.snowDepth(nextSnowCm).inSentence(),
                    units.precipAmount(next24h).inSentence()
                )
                else -> strings.get(R.string.summary_precip_next_24h_amount, units.precipAmount(next24h).inSentence())
            }
        }
        return sentences.joined(strings.get(R.string.summary_precip_empty))
    }

    fun wind(day: DetailDay, current: HourPoint?): String {
        val sentences = mutableListOf<String>()
        val nowSpeed = current?.windMs
        if (nowSpeed != null) {
            val dir = current.windDirDeg?.let { strings.get(compassLongRes(it)) }
            sentences += when {
                beaufortOf(nowSpeed).force == 0 -> strings.get(R.string.summary_wind_now_calm)
                dir != null -> strings.get(R.string.summary_wind_now_dir, units.speed(nowSpeed), dir)
                else -> strings.get(R.string.summary_wind_now, units.speed(nowSpeed))
            }
        }

        val speeds = day.hours.span { it.windMs }
        val gusts = day.hours.span { it.gustMs }
        if (speeds != null) {
            val from = units.speedNumber(speeds.min.value)
            val to = units.speedNumber(speeds.max.value)
            val range = if (from == to) {
                units.speed(speeds.max.value)
            } else {
                strings.get(R.string.summary_wind_range_to, from, units.speed(speeds.max.value))
            }
            sentences += if (gusts != null) {
                val res = when {
                    day.dayOffset < 0 -> R.string.summary_wind_past_gusts
                    day.dayOffset == 0 -> R.string.summary_wind_today_gusts
                    else -> R.string.summary_wind_future_gusts
                }
                strings.get(res, onDay(day), range, units.speed(gusts.max.value))
            } else {
                val res = when {
                    day.dayOffset < 0 -> R.string.summary_wind_past
                    day.dayOffset == 0 -> R.string.summary_wind_today
                    else -> R.string.summary_wind_future
                }
                strings.get(res, onDay(day), range)
            }
        } else if (gusts != null) {
            val res = when {
                day.dayOffset < 0 -> R.string.summary_wind_gusts_only_past
                day.dayOffset == 0 -> R.string.summary_wind_gusts_only_today
                else -> R.string.summary_wind_gusts_only_future
            }
            sentences += strings.get(res, onDay(day), units.speed(gusts.max.value))
        }
        return sentences.joined(strings.get(R.string.summary_wind_empty))
    }

    fun uv(day: DetailDay): String {
        val span = day.hours.span { it.uvIndex } ?: return strings.get(R.string.summary_uv_empty)
        val peak = span.max.value.roundToInt()
        if (peak <= 2) return strings.get(R.string.summary_uv_low)
        val protect = day.hours.filter { (it.uvIndex ?: 0f) >= 2.5f }
        val level = strings.get(uvCategoryRes(peak))
        val around = hourName(span.max.hour.epochSec)
        return if (protect.isNotEmpty()) {
            val end = protect.last().epochSec + SECONDS_PER_HOUR
            strings.get(
                R.string.summary_uv_peak_protect,
                peak,
                level,
                around,
                hourName(protect.first().epochSec),
                hourName(end)
            )
        } else {
            strings.get(R.string.summary_uv_peak, peak, level, around)
        }
    }

    fun humidity(day: DetailDay): String {
        val sentences = mutableListOf<String>()
        day.hours.meanOf { it.humidityPct?.toFloat() }?.let {
            val res = when {
                day.dayOffset < 0 -> R.string.summary_humidity_avg_past
                day.dayOffset == 0 -> R.string.summary_humidity_avg_today
                else -> R.string.summary_humidity_avg_future
            }
            sentences += strings.get(res, onDay(day), it.roundToInt())
        }
        day.hours.span { it.dewPointC }?.let {
            val res = when {
                day.dayOffset < 0 -> R.string.summary_dew_point_past
                day.dayOffset == 0 -> R.string.summary_dew_point_today
                else -> R.string.summary_dew_point_future
            }
            sentences += strings.get(res, rangeText(it.min.value, it.max.value))
        }
        return sentences.joined(strings.get(R.string.summary_humidity_empty))
    }

    fun visibility(day: DetailDay): String {
        val span = day.hours.span { it.visibilityKm } ?: return strings.get(R.string.summary_visibility_empty)
        val res = if (day.dayOffset < 0) R.string.summary_visibility_past else R.string.summary_visibility_future
        return strings.get(
            res,
            onDay(day),
            strings.get(visibilityWordRes(span.min.value)),
            units.distanceText(span.min.value),
            strings.get(visibilityWordRes(span.max.value)),
            units.distanceText(span.max.value)
        )
    }

    fun pressure(day: DetailDay, current: HourPoint?): String {
        val sentences = mutableListOf<String>()
        val nowValue = current?.pressureHpa
        if (nowValue != null) {
            val index = day.hours.indexOfFirst { it.epochSec == current.epochSec }
            val trend = pressureTrend(day.hours, index)
            sentences += if (trend != null) {
                strings.get(R.string.summary_pressure_now_trend, units.pressureText(nowValue), strings.get(trend.inlineRes()))
            } else {
                strings.get(R.string.summary_pressure_now, units.pressureText(nowValue))
            }
        }
        val mean = day.hours.meanOf { it.pressureHpa }
        val span = day.hours.span { it.pressureHpa }
        if (mean != null && span != null) {
            val res = if (day.dayOffset < 0) R.string.summary_pressure_day_past else R.string.summary_pressure_day_future
            sentences += strings.get(res, onDay(day), units.pressureText(mean), units.pressureText(span.min.value))
        }
        return sentences.joined(strings.get(R.string.summary_pressure_empty))
    }

    fun airQuality(day: DetailDay, current: HourPoint?): String {
        val sentences = mutableListOf<String>()
        current?.europeanAqi?.let {
            sentences += strings.get(R.string.summary_aqi_now, strings.get(aqiInlineRes(it)), it)
        }
        day.hours.span { it.europeanAqi?.toFloat() }?.let {
            val peak = it.max.value.roundToInt()
            val res = if (day.dayOffset < 0) R.string.summary_aqi_peak_past else R.string.summary_aqi_peak_future
            sentences += strings.get(
                res,
                possessiveDay(day),
                peak,
                strings.get(aqiInlineRes(peak)),
                hourName(it.max.hour.epochSec)
            )
        }
        return sentences.joined(strings.get(R.string.summary_aqi_empty))
    }

    /** One sentence comparing today's [today] with [yesterday]'s; [threshold] is the "similar" margin. */
    fun comparison(metric: ComparisonMetric, today: Float?, yesterday: Float?, threshold: Float): String {
        if (today == null || yesterday == null) return strings.get(R.string.comparison_missing)
        val diff = today - yesterday
        val res = when {
            abs(diff) < threshold -> metric.similarRes
            diff > 0f -> metric.higherRes
            else -> metric.lowerRes
        }
        return strings.get(res)
    }

    fun averageTemperature(normals: ClimateNormals, todayHighC: Float?): String {
        val dateText = dayAndMonth(normals.date)
        return if (todayHighC != null) {
            strings.get(
                R.string.summary_avg_temp_with_today,
                dateText,
                units.temp(normals.normalLowC),
                units.temp(normals.normalHighC),
                units.temp(normals.avgHighC),
                units.temp(todayHighC)
            )
        } else {
            strings.get(
                R.string.summary_avg_temp,
                dateText,
                units.temp(normals.normalLowC),
                units.temp(normals.normalHighC),
                units.temp(normals.avgHighC)
            )
        }
    }

    fun averagePrecipitation(normals: ClimateNormals): String {
        val average = normals.average30DaysMm.lastOrNull()
        val actual = normals.last30DaysMm.lastOrNull()
        val sentences = mutableListOf<String>()
        if (average != null) {
            val first = LocalDate.parse(normals.date).minusDays(normals.average30DaysMm.size - 1L)
            sentences += strings.get(
                R.string.summary_avg_precip_history,
                dayAndMonth(first.toString()),
                dayAndMonth(normals.date),
                units.precipAmount(average).inSentence()
            )
        }
        if (actual != null) {
            sentences += strings.get(R.string.summary_avg_precip_today, units.precipAmount(actual).inSentence())
        }
        return sentences.joined(strings.get(R.string.summary_avg_precip_empty))
    }

    /** The month [normals] fall in, in a sentence over the list of all twelve. */
    fun monthlyTemperature(normals: ClimateNormals): String? = thisMonth(normals)?.let { (forMonth, month) ->
        strings.get(R.string.summary_monthly_temp, forMonth, units.temp(month.avgLowC), units.temp(month.avgHighC))
    }

    fun monthlyPrecipitation(normals: ClimateNormals): String? = thisMonth(normals)?.let { (forMonth, month) ->
        strings.get(R.string.summary_monthly_precip, forMonth, units.precipAmount(month.avgPrecipMm).inSentence())
    }

    private fun thisMonth(normals: ClimateNormals): Pair<String, MonthNormal>? {
        val month = runCatching { LocalDate.parse(normals.date).month }.getOrNull() ?: return null
        val normal = normals.months.firstOrNull { it.month == month.value } ?: return null
        return strings.get(forMonthRes(month)) to normal
    }

    fun dayAndMonth(isoDate: String): String = runCatching {
        strings.dayAndMonth(LocalDate.parse(isoDate))
    }.getOrDefault(strings.get(R.string.this_date))

    private fun List<String>.joined(fallback: String): String =
        if (isEmpty()) fallback else reduce { text, next -> strings.get(R.string.sentence_after_sentence, text, next) }

    /** "<1 mm" reads as "less than 1 mm" in a sentence. */
    private fun String.inSentence(): String =
        if (startsWith("<")) strings.get(R.string.unit_less_than, drop(1)) else this

    companion object {
        fun twelveHour(hour: Int): String {
            val clock = if (hour % 12 == 0) 12 else hour % 12
            return "$clock ${if (hour < 12) "AM" else "PM"}"
        }

        @StringRes
        private fun skyGroupRes(icon: HourlyIconKind): Int = when (icon) {
            HourlyIconKind.SUN, HourlyIconKind.CLEAR_NIGHT -> R.string.summary_sky_clear
            HourlyIconKind.PARTLY_CLOUDY_NIGHT -> R.string.summary_sky_partly_cloudy
            HourlyIconKind.CLOUDY -> R.string.summary_sky_cloudy
            HourlyIconKind.LIGHT_RAIN, HourlyIconKind.MOD_RAIN, HourlyIconKind.HEAVY_RAIN -> R.string.summary_sky_rain
            HourlyIconKind.THUNDERSTORM -> R.string.summary_sky_thunderstorms
            HourlyIconKind.SNOW -> R.string.summary_sky_snow
            HourlyIconKind.FOG -> R.string.summary_sky_fog
        }

        @StringRes
        private fun nowTempRes(icon: HourlyIconKind?): Int = when (icon) {
            null -> R.string.summary_temp_now_plain
            HourlyIconKind.SUN -> R.string.summary_temp_now_sun
            HourlyIconKind.CLEAR_NIGHT -> R.string.summary_temp_now_clear_night
            HourlyIconKind.PARTLY_CLOUDY_NIGHT -> R.string.summary_temp_now_partly_cloudy
            HourlyIconKind.CLOUDY -> R.string.summary_temp_now_cloudy
            HourlyIconKind.LIGHT_RAIN -> R.string.summary_temp_now_light_rain
            HourlyIconKind.MOD_RAIN -> R.string.summary_temp_now_rain
            HourlyIconKind.HEAVY_RAIN -> R.string.summary_temp_now_heavy_rain
            HourlyIconKind.THUNDERSTORM -> R.string.summary_temp_now_thunderstorm
            HourlyIconKind.SNOW -> R.string.summary_temp_now_snow
            HourlyIconKind.FOG -> R.string.summary_temp_now_fog
        }
    }
}
