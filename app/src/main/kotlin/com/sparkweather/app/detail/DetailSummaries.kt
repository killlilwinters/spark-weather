package com.sparkweather.app.detail

import com.sparkweather.core.model.MonthNormal
import com.sparkweather.core.model.ClimateNormals
import com.sparkweather.core.model.DetailDay
import com.sparkweather.core.model.HourPoint
import com.sparkweather.core.model.HourlyIconKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Every sentence the detail sheets generate from data. Pure text: no Android or Compose, so it is
 * unit tested directly. Anything missing drops its clause; nothing is ever filled in.
 *
 * [current] is the hour in progress and is only passed for today.
 */
internal class DetailSummaries(
    private val units: UnitFormat,
    private val zone: ZoneId,
    private val is24Hour: Boolean
) {
    fun time(epochSec: Long): String {
        val pattern = if (is24Hour) "HH:mm" else "h:mm a"
        return Instant.ofEpochSecond(epochSec).atZone(zone).format(DateTimeFormatter.ofPattern(pattern, Locale.US))
    }

    /** An hour of the day as it reads in a sentence: "14:00" or "2 PM". */
    fun hourName(epochSec: Long): String {
        val hour = Instant.ofEpochSecond(epochSec).atZone(zone).hour
        return if (is24Hour) String.format(Locale.US, "%02d:00", hour) else twelveHour(hour)
    }

    /** "Today", "Yesterday" or the weekday. */
    fun dayName(day: DetailDay): String = when (day.dayOffset) {
        0 -> "Today"
        -1 -> "Yesterday"
        else -> runCatching {
            LocalDate.parse(day.date).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)
        }.getOrDefault("This day")
    }

    /** "Today" or "On Saturday", to open a sentence. */
    private fun onDay(day: DetailDay): String = if (day.dayOffset in -1..0) dayName(day) else "On ${dayName(day)}"

    /** "between 4 AM and 5 AM", the hour that starts at [epochSec]. */
    private fun duringHour(epochSec: Long): String =
        "between ${hourName(epochSec)} and ${hourName(epochSec + SECONDS_PER_HOUR)}"

    /** [coming] are the hours after [current], for what changes next. */
    fun temperature(day: DetailDay, current: HourPoint?, coming: List<HourPoint> = emptyList()): String {
        val temps = day.hours.span { it.tempC }
        val feels = day.hours.span { it.feelsLikeC }
        val sentences = mutableListOf<String>()
        val nowTemp = current?.tempC
        if (nowTemp != null) {
            sentences += "${units.temp(nowTemp)} now" + (current.icon?.let { " ${skyPhrase(it)}" } ?: "") + "."
            val nowFeels = current.feelsLikeC
            if (nowFeels != null && units.tempDifference(nowFeels, nowTemp) != 0) {
                sentences += "${feltBecause(current, nowFeels - nowTemp)}, about ${units.temp(nowFeels)}."
            }
            outlook(current, coming)?.let { sentences += it }
        }

        val low = day.lowC ?: temps?.min?.value
        val high = day.highC ?: temps?.max?.value
        val felt = feels?.let { rangeText(it.min.value, it.max.value) }
        if (current != null) {
            if (low != null && high != null) {
                val range = if (units.temp(low) == units.temp(high)) {
                    "stays around ${units.temp(high)}"
                } else {
                    "range is from ${rangeText(low, high)}"
                }
                sentences += "Today's temperature $range" + (felt?.let { " and feels like $it" } ?: "") + "."
            }
        } else {
            val past = day.dayOffset < 0
            val will = if (past) "was" else "will be"
            if (low != null && high != null) {
                fun at(extreme: Extreme?) = extreme?.let { " ${duringHour(it.hour.epochSec)}" } ?: ""
                sentences += "${dayName(day)}'s low $will ${units.temp(low)}${at(temps?.min)}, " +
                    "and the high $will ${units.temp(high)}${at(temps?.max)}."
            }
            if (felt != null) sentences += "The temperature range ${if (past) "felt" else "will feel"} like $felt."
            val difference = day.hours.meanOf { hour -> hour.feelsLikeC?.let { f -> hour.tempC?.let { f - it } } }
            if (difference != null && abs(difference) >= 1f) {
                val (cause, way) = if (difference < 0) "Wind" to "colder" else "Humidity" to "warmer"
                sentences += "$cause ${if (past) "made" else "will make"} it feel $way than the actual temperature."
            }
        }
        return sentences.joined("Temperature data isn't available for this day.")
    }

    private fun rangeText(fromC: Float, toC: Float): String {
        val from = units.temp(fromC)
        val to = units.temp(toC)
        return if (from == to) to else "$from to $to"
    }

    private fun feltBecause(hour: HourPoint, difference: Float): String = when {
        difference < 0 && (hour.windMs ?: 0f) >= 1.5f -> "Wind is making it feel colder"
        difference < 0 -> "It feels colder"
        (hour.humidityPct ?: 0) >= 60 -> "Humidity is making it feel warmer"
        else -> "It feels warmer"
    }

    /** What the sky does next: the first change in the coming hours, or that there is none. */
    private fun outlook(current: HourPoint, coming: List<HourPoint>): String? {
        val now = current.icon?.let(::skyGroup) ?: return null
        if (coming.isEmpty()) return null
        for (hour in coming) {
            val sky = hour.icon?.let(::skyGroup) ?: continue
            if (sky != now) return "$sky expected around ${hourName(hour.epochSec)}."
        }
        val span = when (Instant.ofEpochSecond(current.epochSec).atZone(zone).hour) {
            in 5..11 -> "this morning, continuing through the afternoon"
            in 12..16 -> "this afternoon, continuing through the evening"
            in 17..19 -> "this evening, continuing through the night"
            else -> "tonight, continuing through the morning"
        }
        return "$now $span."
    }

    fun precipitation(day: DetailDay, last24h: Float?, next24h: Float?, isToday: Boolean, nextSnowCm: Float? = null): String {
        val sentences = mutableListOf<String>()
        if (isToday && last24h != null) {
            val fell = if (last24h <= 0f) "no" else "${units.precipAmount(last24h).inSentence()} of"
            sentences += "There has been $fell precipitation in the last 24 hours."
        }
        val total = day.precipMm ?: day.hours.totalOf { it.precipMm }
        val snow = day.hours.totalOf { it.snowCm } ?: 0f
        if (total != null) {
            val past = day.dayOffset < 0
            val name = dayName(day)
            sentences += if (total <= 0f) {
                "$name ${if (past) "was" else "will be"} dry."
            } else if (snow > 0f) {
                "$name's total precipitation ${if (past) "included" else "will include"} ${withSnow(total, snow)}."
            } else {
                "$name's total precipitation ${if (past) "was" else "will be"} ${units.precipAmount(total).inSentence()}."
            }
        }
        if (isToday && next24h != null) {
            sentences += when {
                next24h <= 0f -> "In the next 24 hours, expect no precipitation."
                nextSnowCm != null && nextSnowCm > 0f -> "In the next 24 hours, expect ${withSnow(next24h, nextSnowCm)}."
                else -> "In the next 24 hours, expect ${units.precipAmount(next24h).inSentence()} of precipitation."
            }
        }
        return sentences.joined("Precipitation data isn't available for this day.")
    }

    private fun withSnow(waterMm: Float, snowCm: Float): String =
        "${units.snowDepth(snowCm).inSentence()} of snowfall with a total of " +
            "${units.precipAmount(waterMm).inSentence()} of liquid equivalent precipitation"

    fun wind(day: DetailDay, current: HourPoint?): String {
        val sentences = mutableListOf<String>()
        val nowSpeed = current?.windMs
        if (nowSpeed != null) {
            val from = compassLong(current.windDirDeg)?.let { " from the $it" } ?: ""
            sentences += if (beaufortOf(nowSpeed).force == 0) {
                "The air is currently calm."
            } else {
                "Wind is currently ${units.speed(nowSpeed)}$from."
            }
        }

        val speeds = day.hours.span { it.windMs }
        val gusts = day.hours.span { it.gustMs }
        val verb = if (day.dayOffset < 0) "were" else if (day.dayOffset == 0) "are" else "will be"
        if (speeds != null) {
            val from = units.speedNumber(speeds.min.value)
            val to = units.speedNumber(speeds.max.value)
            val range = if (from == to) units.speed(speeds.max.value) else "$from to ${units.speed(speeds.max.value)}"
            val peak = gusts?.let { ", with gusts up to ${units.speed(it.max.value)}" } ?: ""
            sentences += "${onDay(day)}, wind speeds $verb $range$peak."
        } else if (gusts != null) {
            sentences += "${onDay(day)}, gusts $verb up to ${units.speed(gusts.max.value)}."
        }
        return sentences.joined("Wind data isn't available for this day.")
    }

    fun uv(day: DetailDay): String {
        val span = day.hours.span { it.uvIndex } ?: return "UV data isn't available for this day."
        val peak = span.max.value.roundToInt()
        if (peak <= 2) return "Low levels all day."
        val protect = day.hours.filter { (it.uvIndex ?: 0f) >= 2.5f }
        var text = "Peaks at $peak (${uvCategory(peak)}) around ${hourName(span.max.hour.epochSec)}."
        if (protect.isNotEmpty()) {
            val end = protect.last().epochSec + SECONDS_PER_HOUR
            text += " Sun protection is advised from ${hourName(protect.first().epochSec)} to ${hourName(end)}."
        }
        return text
    }

    fun humidity(day: DetailDay): String {
        val sentences = mutableListOf<String>()
        val verb = if (day.dayOffset < 0) "was" else if (day.dayOffset == 0) "is" else "will be"
        day.hours.meanOf { it.humidityPct?.toFloat() }?.let {
            sentences += "${onDay(day)}, the average humidity $verb ${it.roundToInt()}%."
        }
        day.hours.span { it.dewPointC }?.let {
            sentences += "The dew point $verb ${rangeText(it.min.value, it.max.value)}."
        }
        return sentences.joined("Humidity data isn't available for this day.")
    }

    fun visibility(day: DetailDay): String {
        val span = day.hours.span { it.visibilityKm } ?: return "Visibility data isn't available for this day."
        val verb = if (day.dayOffset < 0) "was" else "will be"
        fun reading(extreme: Extreme) = "${visibilityWord(extreme.value)} at ${units.distanceText(extreme.value)}"
        return "${onDay(day)}, the lowest visibility $verb ${reading(span.min)}, " +
            "and the highest $verb ${reading(span.max)}."
    }

    fun pressure(day: DetailDay, current: HourPoint?): String {
        val sentences = mutableListOf<String>()
        val nowValue = current?.pressureHpa
        if (nowValue != null) {
            val index = day.hours.indexOfFirst { it.epochSec == current.epochSec }
            val trend = pressureTrend(day.hours, index)?.let { " and ${it.name.lowercase(Locale.US)}" } ?: ""
            sentences += "Pressure is currently ${units.pressureText(nowValue)}$trend."
        }
        val mean = day.hours.meanOf { it.pressureHpa }
        val span = day.hours.span { it.pressureHpa }
        if (mean != null && span != null) {
            val verb = if (day.dayOffset < 0) "was" else "will be"
            sentences += "${onDay(day)}, the average pressure $verb ${units.pressureText(mean)}, " +
                "and the lowest pressure $verb ${units.pressureText(span.min.value)}."
        }
        return sentences.joined("Pressure data isn't available for this day.")
    }

    fun airQuality(day: DetailDay, current: HourPoint?): String {
        val sentences = mutableListOf<String>()
        current?.europeanAqi?.let {
            sentences += "Air quality is ${aqiCategory(it).lowercase(Locale.US)} right now, at $it."
        }
        day.hours.span { it.europeanAqi?.toFloat() }?.let {
            val peak = it.max.value.roundToInt()
            val past = day.dayOffset < 0
            sentences += "${dayName(day)}'s index ${if (past) "peaked" else "peaks"} at $peak " +
                "(${aqiCategory(peak).lowercase(Locale.US)}) around ${hourName(it.max.hour.epochSec)}."
        }
        return sentences.joined("There's no air quality forecast for this day.")
    }

    /**
     * One line comparing today's [today] with [yesterday]'s; [threshold] is the "similar" margin and
     * [more] the word for a larger figure.
     */
    fun comparison(subject: String, today: Float?, yesterday: Float?, threshold: Float, more: String = "higher"): String {
        if (today == null || yesterday == null) return "There's no data from yesterday to compare with."
        val diff = today - yesterday
        val relation = when {
            abs(diff) < threshold -> "similar to"
            diff > 0f -> "$more than"
            else -> "lower than"
        }
        return "$subject today is $relation yesterday."
    }

    fun averageTemperature(normals: ClimateNormals, todayHighC: Float?): String {
        var text = "For ${dayAndMonth(normals.date)}, the normal temperature range is ${units.temp(normals.normalLowC)} " +
            "to ${units.temp(normals.normalHighC)}, and the average high is ${units.temp(normals.avgHighC)}."
        if (todayHighC != null) text += " Today's high temperature is ${units.temp(todayHighC)}."
        return text
    }

    fun averagePrecipitation(normals: ClimateNormals): String {
        val average = normals.average30DaysMm.lastOrNull()
        val actual = normals.last30DaysMm.lastOrNull()
        val sentences = mutableListOf<String>()
        if (average != null) {
            val first = LocalDate.parse(normals.date).minusDays(normals.average30DaysMm.size - 1L)
            sentences += "Historically, the average total precipitation for ${dayAndMonth(first.toString())} through " +
                "${dayAndMonth(normals.date)} is ${units.precipAmount(average).inSentence()}."
        }
        if (actual != null) {
            sentences += "Today, the total for the last 30 days is ${units.precipAmount(actual).inSentence()}."
        }
        return sentences.joined("Precipitation history isn't available.")
    }

    /** The month [normals] fall in, in a sentence over the list of all twelve. */
    fun monthlyTemperature(normals: ClimateNormals): String? = thisMonth(normals)?.let { (name, month) ->
        "For $name, the average daily low is ${units.temp(month.avgLowC)}, and the average daily high is " +
            "${units.temp(month.avgHighC)}."
    }

    fun monthlyPrecipitation(normals: ClimateNormals): String? = thisMonth(normals)?.let { (name, month) ->
        "For $name, the average total precipitation is ${units.precipAmount(month.avgPrecipMm).inSentence()}."
    }

    private fun thisMonth(normals: ClimateNormals): Pair<String, MonthNormal>? {
        val month = runCatching { LocalDate.parse(normals.date).month }.getOrNull() ?: return null
        val normal = normals.months.firstOrNull { it.month == month.value } ?: return null
        return month.getDisplayName(TextStyle.FULL, Locale.US) to normal
    }

    fun dayAndMonth(isoDate: String): String = runCatching {
        LocalDate.parse(isoDate).format(DateTimeFormatter.ofPattern("d MMMM", Locale.US))
    }.getOrDefault("this date")

    private fun List<String>.joined(fallback: String): String =
        if (isEmpty()) fallback else joinToString(" ")

    /** "<1 mm" reads as "less than 1 mm" in a sentence. */
    private fun String.inSentence(): String = if (startsWith("<")) "less than ${drop(1)}" else this

    companion object {
        fun twelveHour(hour: Int): String {
            val clock = if (hour % 12 == 0) 12 else hour % 12
            return "$clock ${if (hour < 12) "AM" else "PM"}"
        }

        /** Skies that read as the same weather, by the name the outlook gives them. */
        private fun skyGroup(icon: HourlyIconKind): String = when (icon) {
            HourlyIconKind.SUN, HourlyIconKind.CLEAR_NIGHT -> "Clear conditions"
            HourlyIconKind.PARTLY_CLOUDY_NIGHT -> "Partly cloudy conditions"
            HourlyIconKind.CLOUDY -> "Cloudy conditions"
            HourlyIconKind.LIGHT_RAIN, HourlyIconKind.MOD_RAIN, HourlyIconKind.HEAVY_RAIN -> "Rain"
            HourlyIconKind.THUNDERSTORM -> "Thunderstorms"
            HourlyIconKind.SNOW -> "Snow"
            HourlyIconKind.FOG -> "Fog"
        }

        private fun skyPhrase(icon: HourlyIconKind): String = when (icon) {
            HourlyIconKind.SUN -> "and sunny"
            HourlyIconKind.CLEAR_NIGHT -> "and clear"
            HourlyIconKind.PARTLY_CLOUDY_NIGHT -> "and partly cloudy"
            HourlyIconKind.CLOUDY -> "and cloudy"
            HourlyIconKind.LIGHT_RAIN -> "with light rain"
            HourlyIconKind.MOD_RAIN -> "with rain"
            HourlyIconKind.HEAVY_RAIN -> "with heavy rain"
            HourlyIconKind.THUNDERSTORM -> "with thunderstorms"
            HourlyIconKind.SNOW -> "with snow"
            HourlyIconKind.FOG -> "and foggy"
        }
    }
}

internal fun uvCategory(index: Int): String = when {
    index <= 2 -> "Low"
    index <= 5 -> "Moderate"
    index <= 7 -> "High"
    index <= 10 -> "Very High"
    else -> "Extreme"
}

/** European AQI bands. */
internal fun aqiCategory(aqi: Int): String = when {
    aqi <= 20 -> "Good"
    aqi <= 40 -> "Fair"
    aqi <= 60 -> "Moderate"
    aqi <= 80 -> "Poor"
    aqi <= 100 -> "Very Poor"
    else -> "Extremely Poor"
}

internal fun visibilityWord(km: Float): String = when {
    km < 1f -> "very poor"
    km < 4f -> "poor"
    km < 10f -> "fairly clear"
    km < 20f -> "clear"
    else -> "perfectly clear"
}
