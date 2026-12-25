package com.sunsetweather.app.detail

import com.sunsetweather.core.model.ClimateNormals
import com.sunsetweather.core.model.DetailDay
import com.sunsetweather.core.model.HourPoint
import com.sunsetweather.core.model.HourlyIconKind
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

    /** "Today", "Tomorrow", "Yesterday" or the weekday. */
    fun dayName(day: DetailDay): String = when (day.dayOffset) {
        0 -> "Today"
        1 -> "Tomorrow"
        -1 -> "Yesterday"
        else -> runCatching {
            LocalDate.parse(day.date).dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)
        }.getOrDefault("This day")
    }

    fun temperature(day: DetailDay, current: HourPoint?): String {
        val temps = day.hours.span { it.tempC }
        val feels = day.hours.span { it.feelsLikeC }
        val low = day.lowC ?: temps?.min?.value
        val high = day.highC ?: temps?.max?.value
        val sentences = mutableListOf<String>()

        val nowTemp = current?.tempC
        if (nowTemp != null) {
            sentences += "It's ${units.temp(nowTemp)} now" + (current.icon?.let { " ${skyPhrase(it)}" } ?: "") + "."
            val nowFeels = current.feelsLikeC
            if (nowFeels != null && units.tempDelta(nowFeels - nowTemp) != 0) {
                val direction = if (nowFeels < nowTemp) "colder" else "warmer"
                sentences += "It feels $direction, about ${units.temp(nowFeels)}."
            }
        }

        val name = dayName(day)
        val past = day.dayOffset < 0
        if (low != null && high != null) {
            val range = if (units.temp(low) == units.temp(high)) {
                "${if (past) "stayed" else "stays"} around ${units.temp(high)}"
            } else {
                "${if (past) "ran" else "runs"} from ${units.temp(low)} to ${units.temp(high)}"
            }
            var sentence = "$name's temperature $range"
            val highAt = temps?.max?.hour
            if (current == null && highAt != null && units.temp(low) != units.temp(high)) {
                sentence += ", warmest around ${hourName(highAt.epochSec)}"
            }
            sentences += "$sentence."
        }
        if (feels != null) {
            val from = units.temp(feels.min.value)
            val to = units.temp(feels.max.value)
            sentences += if (from == to) {
                "It ${if (past) "felt" else "will feel"} like $to."
            } else {
                "It ${if (past) "felt" else "will feel"} like $from to $to."
            }
        }
        return sentences.joined("Temperature data isn't available for this day.")
    }

    fun precipitation(day: DetailDay, last24h: Float?, next24h: Float?, isToday: Boolean): String {
        val sentences = mutableListOf<String>()
        if (isToday && last24h != null) {
            sentences += if (last24h <= 0f) {
                "No precipitation in the past 24 hours."
            } else {
                "${units.precipAmount(last24h).asSubject()} of precipitation fell in the past 24 hours."
            }
        }

        val total = day.precipMm ?: day.hours.totalOf { it.precipMm }
        val snow = day.hours.totalOf { it.snowCm } ?: 0f
        val name = dayName(day)
        if (total != null) {
            val past = day.dayOffset < 0
            sentences += if (total <= 0f) {
                "$name ${if (past) "was" else "looks"} dry."
            } else {
                val verb = if (past) "brought" else if (isToday) "totals" else "should bring"
                val withSnow = if (snow > 0f) ", including ${units.snowDepth(snow).asSubject(false)} of snow" else ""
                "$name $verb ${units.precipAmount(total).asSubject(false)} of precipitation$withSnow."
            }
        }

        if (isToday && next24h != null) {
            sentences += if (next24h <= 0f) {
                "None is expected in the next 24 hours."
            } else {
                "Expect ${units.precipAmount(next24h).asSubject(false)} over the next 24 hours."
            }
        }
        return sentences.joined("Precipitation data isn't available for this day.")
    }

    fun wind(day: DetailDay, current: HourPoint?): String {
        val sentences = mutableListOf<String>()
        val nowSpeed = current?.windMs
        if (nowSpeed != null) {
            val from = compassLong(current.windDirDeg)?.let { " from the $it" } ?: ""
            sentences += if (beaufortOf(nowSpeed).force == 0) {
                "The air is calm right now."
            } else {
                "Wind is ${units.speed(nowSpeed)}$from right now."
            }
        }

        val speeds = day.hours.span { it.windMs }
        val gusts = day.hours.span { it.gustMs }
        val past = day.dayOffset < 0
        val name = dayName(day)
        if (speeds != null) {
            val from = units.speedNumber(speeds.min.value)
            val to = units.speedNumber(speeds.max.value)
            val verb = if (past) "were" else "are"
            var sentence = if (from == to) {
                "$name's wind speeds $verb steady at ${units.speed(speeds.max.value)}"
            } else {
                "$name's wind speeds $verb $from to ${units.speed(speeds.max.value)}"
            }
            if (gusts != null) sentence += ", with gusts up to ${units.speed(gusts.max.value)}"
            sentences += "$sentence."
        } else if (gusts != null) {
            sentences += "$name's gusts reach ${units.speed(gusts.max.value)}."
        }
        if (current == null) {
            compassLong(day.hours.prevailingWindDeg())?.let {
                sentences += "The wind ${if (past) "came" else "comes"} mostly from the $it."
            }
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

    fun humidity(day: DetailDay, current: HourPoint?): String {
        val sentences = mutableListOf<String>()
        current?.humidityPct?.let { sentences += "Humidity is $it% right now." }
        val name = dayName(day)
        val past = day.dayOffset < 0
        day.hours.meanOf { it.humidityPct?.toFloat() }?.let {
            sentences += "$name's average ${if (past) "was" else "is"} ${it.roundToInt()}%."
        }
        day.hours.span { it.dewPointC }?.let {
            val from = units.temp(it.min.value)
            val to = units.temp(it.max.value)
            sentences += if (from == to) {
                "The dew point ${if (past) "held" else "holds"} near $to."
            } else {
                "The dew point ${if (past) "ranged" else "ranges"} from $from to $to."
            }
        }
        return sentences.joined("Humidity data isn't available for this day.")
    }

    fun visibility(day: DetailDay, current: HourPoint?): String {
        val sentences = mutableListOf<String>()
        current?.visibilityKm?.let {
            sentences += "Visibility is ${units.distanceText(it)} right now, which is ${visibilityWord(it)}."
        }
        val span = day.hours.span { it.visibilityKm }
        if (span != null) {
            val past = day.dayOffset < 0
            val name = dayName(day)
            sentences += if (units.distanceNumber(span.min.value) == units.distanceNumber(span.max.value)) {
                "$name it ${if (past) "held" else "holds"} at about ${units.distanceText(span.max.value)}."
            } else {
                "$name it ${if (past) "ranged" else "ranges"} from ${units.distanceText(span.min.value)} " +
                    "around ${hourName(span.min.hour.epochSec)} to ${units.distanceText(span.max.value)}."
            }
        }
        return sentences.joined("Visibility data isn't available for this day.")
    }

    fun pressure(day: DetailDay, current: HourPoint?): String {
        val sentences = mutableListOf<String>()
        val nowValue = current?.pressureHpa
        if (nowValue != null) {
            val index = day.hours.indexOfFirst { it.epochSec == current.epochSec }
            val trend = pressureTrend(day.hours, index)?.let { " and ${it.name.lowercase(Locale.US)}" } ?: ""
            sentences += "Pressure is ${units.pressureText(nowValue)} now$trend."
        }
        val mean = day.hours.meanOf { it.pressureHpa }
        val span = day.hours.span { it.pressureHpa }
        if (mean != null && span != null) {
            val past = day.dayOffset < 0
            sentences += "${dayName(day)}'s average ${if (past) "was" else "is"} ${units.pressureText(mean)}, " +
                "between ${units.pressureNumber(span.min.value)} and ${units.pressureText(span.max.value)}."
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

    /** One line comparing today's [today] with [yesterday]'s; [threshold] is the "same" margin. */
    fun comparison(subject: String, today: Float?, yesterday: Float?, threshold: Float): String {
        if (today == null || yesterday == null) return "There's no data from yesterday to compare with."
        val diff = today - yesterday
        val relation = when {
            abs(diff) < threshold -> "about the same as"
            diff > 0f -> "higher than"
            else -> "lower than"
        }
        return "$subject today is $relation yesterday."
    }

    fun averageTemperature(normals: ClimateNormals, todayHighC: Float?): String {
        val date = dayAndMonth(normals.date)
        var text = "For $date, temperatures usually fall between ${units.temp(normals.normalLowC)} and " +
            "${units.temp(normals.normalHighC)}, with an average high of ${units.temp(normals.avgHighC)}."
        if (todayHighC != null) text += " Today's high is ${units.temp(todayHighC)}."
        return text
    }

    fun averagePrecipitation(normals: ClimateNormals): String {
        val average = normals.average30DaysMm.lastOrNull()
        val actual = normals.last30DaysMm.lastOrNull()
        val sentences = mutableListOf<String>()
        if (average != null) {
            sentences += "The 30 days up to ${dayAndMonth(normals.date)} usually bring " +
                "${units.precipAmount(average).asSubject(false)}."
        }
        if (actual != null) sentences += "This time they brought ${units.precipAmount(actual).asSubject(false)}."
        return sentences.joined("Precipitation history isn't available.")
    }

    fun dayAndMonth(isoDate: String): String = runCatching {
        LocalDate.parse(isoDate).format(DateTimeFormatter.ofPattern("d MMMM", Locale.US))
    }.getOrDefault("this date")

    private fun List<String>.joined(fallback: String): String =
        if (isEmpty()) fallback else joinToString(" ")

    /** "<1 mm" reads as "less than 1 mm" in a sentence. */
    private fun String.asSubject(capitalised: Boolean = true): String =
        if (startsWith("<")) "${if (capitalised) "Less" else "less"} than ${drop(1)}" else this

    companion object {
        fun twelveHour(hour: Int): String {
            val clock = if (hour % 12 == 0) 12 else hour % 12
            return "$clock ${if (hour < 12) "AM" else "PM"}"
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
    km < 10f -> "moderate"
    km < 20f -> "clear"
    else -> "very clear"
}
