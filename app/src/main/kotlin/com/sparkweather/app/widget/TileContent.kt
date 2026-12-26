package com.sparkweather.app.widget

import androidx.compose.ui.graphics.toArgb
import com.sparkweather.app.AqiGradientColors
import com.sparkweather.app.MetricNotes
import com.sparkweather.app.PressureGauge
import com.sparkweather.app.R
import com.sparkweather.app.SunCard
import com.sparkweather.app.UvGradientColors
import com.sparkweather.app.amountMm
import com.sparkweather.app.aqiCategoryRes
import com.sparkweather.app.compassShortRes
import com.sparkweather.app.detail.NO_VALUE
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.app.displayMoonPhase
import com.sparkweather.app.moonEventText
import com.sparkweather.app.percent
import com.sparkweather.app.uvCategoryRes
import com.sparkweather.app.zoneOf
import com.sparkweather.core.model.AirQualityInfo
import com.sparkweather.core.model.ClimateNormals
import com.sparkweather.core.model.HourlyForecastItem
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

/** What a single tile or a line of a custom widget can be about: the cards of a city's page. */
internal enum class TileMetric(val icon: String, val nameRes: Int, val titleRes: Int) {
    PRECIPITATION("drop", R.string.detail_metric_precipitation, R.string.card_precip_title),
    WIND("wind", R.string.detail_metric_wind, R.string.card_wind_title),
    AIR_QUALITY("aqi", R.string.detail_metric_air_quality, R.string.card_air_quality_title),
    FEELS_LIKE("thermo", R.string.conditions_toggle_feels_like, R.string.card_feels_like_title),
    UV("uv", R.string.detail_metric_uv, R.string.card_uv_title),
    HUMIDITY("humidity", R.string.detail_metric_humidity, R.string.card_humidity_title),
    PRESSURE("pressure", R.string.detail_metric_pressure, R.string.card_pressure_title),
    VISIBILITY("visibility", R.string.detail_metric_visibility, R.string.card_visibility_title),
    SUN("sunset", R.string.detail_metric_sunset, R.string.card_sunset_title),
    AVERAGES("chart", R.string.detail_metric_averages, R.string.card_averages_title),
    MOON("moon", R.string.detail_metric_moon, R.string.detail_metric_moon),
    WAVES("wave", R.string.detail_metric_waves, R.string.card_wave_height);

    companion object {
        /** The Moon and the waves have widgets of their own. */
        val OfTiles = entries - MOON - WAVES

        /** As on Apple's "Details". */
        val Usual = listOf(PRECIPITATION, WIND, AIR_QUALITY, FEELS_LIKE)
    }
}

/** The instrument of a tile. */
internal sealed interface TileGauge {
    /** A scale of colors with a dot; [fraction] is null where the value is not known. */
    class Scale(val fraction: Float?, val colors: IntArray) : TileGauge

    /** Filled up to [fraction]. */
    data class Fill(val fraction: Float?, val color: Int) : TileGauge

    /** Between the day's low and high, whose figures stand at the ends. */
    data class Range(val fraction: Float?, val low: String, val high: String) : TileGauge
    data class Compass(val fromDeg: Float?) : TileGauge
    data class Barometer(val needleDeg: Float?, val trend: String?) : TileGauge
    data class Sun(val card: SunCard) : TileGauge

    /** Rain and snow of the coming hours. */
    data class Fall(val hours: List<HourReading>) : TileGauge
    data object None : TileGauge

    /** The lowest and highest of today above those that are usual for the day, in °C, with the highs in words. */
    data class Usual(val today: ClosedFloatingPointRange<Float>, val usual: ClosedFloatingPointRange<Float>, val names: Pair<String, String>, val highs: Pair<String, String>) : TileGauge
}

/** One of the gases and particles that the index of the air is made of. [share] is its place on the scale of the index. */
internal class Pollutant(val name: String, val amount: Float, val share: Float) {
    companion object {
        /** Formulas, the same in every language. */
        private const val FINE = "PM2.5"
        private const val COARSE = "PM10"
        private const val NITROGEN = "NO2"
        private const val OZONE = "O3"

        /** Where each fifth of the European index ends, in µg/m³. The index itself is the worst of them. */
        private val Bands = mapOf(
            FINE to floatArrayOf(10f, 20f, 25f, 50f, 75f),
            COARSE to floatArrayOf(20f, 40f, 50f, 100f, 150f),
            NITROGEN to floatArrayOf(40f, 90f, 120f, 230f, 340f),
            OZONE to floatArrayOf(50f, 100f, 130f, 240f, 380f)
        )

        fun of(air: AirQualityInfo): List<Pollutant> =
            listOf(FINE to air.pm25, COARSE to air.pm10, NITROGEN to air.no2, OZONE to air.o3).map { (name, amount) -> Pollutant(name, amount, shareOf(Bands.getValue(name), amount)) }

        fun shareOf(bands: FloatArray, amount: Float): Float {
            val band = bands.indexOfFirst { amount <= it }
            if (band < 0) return 1f
            val from = if (band == 0) 0f else bands[band - 1]
            return (band + (amount - from) / (bands[band] - from)) / bands.size
        }
    }
}

/** One measurement in words and figures, with what there is to draw. The same texts as on the card in the app. */
internal class TileContent(
    val metric: TileMetric,
    val title: String,
    val name: String,
    val icon: String,
    val value: String,
    /** Set small behind the value, or below it on a dial. */
    val unit: String?,
    /** A word or a second figure under the value. */
    val second: String?,
    val note: String?,
    /** The value in as few letters as it goes, for a line of a list. */
    val short: String = if (unit == null) value else "$value $unit",
    val gauge: TileGauge = TileGauge.None,
    /** The coming hours, where the forecast has them. */
    val ahead: List<Float> = emptyList(),
    /** The values at the foot and at the top of their chart. */
    val span: Pair<Float, Float> = 0f to 1f,
    /** The highest of them in words. */
    val peak: String? = null,
    /** What the air holds, for the room beside the card. */
    val pollutants: List<Pollutant> = emptyList(),
    /** The usual low and high of each month, from January on, and which of them it is now. */
    val months: List<ClosedFloatingPointRange<Float>> = emptyList(),
    val month: Int = 0
)

/** Reads tiles out of a forecast. A figure that is not known is "--", never a guess. */
internal class TileReader(
    private val forecast: WidgetReading,
    private val units: UnitFormat,
    private val nowMs: Long,
    private val is24Hour: Boolean,
    /** Only ever what is stored already: a widget never downloads the history behind it. */
    private val normals: ClimateNormals? = null
) {
    private val strings = units.strings
    private val shown = forecast.shown
    private val current = shown.current
    private val zone = zoneOf(shown.location.timezoneId)

    fun read(metric: TileMetric): TileContent = when (metric) {
        TileMetric.FEELS_LIKE -> {
            val felt = current.feelsLikeC
            val low = current.lowC
            val high = current.highC
            tile(
                metric, units.temp(felt?.toFloat()),
                second = strings.get(R.string.card_feels_like_actual, units.temp(current.tempC?.toFloat())),
                note = MetricNotes.feelsLike(current, strings),
                gauge = if (low == null || high == null) TileGauge.None else {
                    TileGauge.Range(felt?.let { (it - low) / (high - low).coerceAtLeast(1).toFloat() }, units.temp(low.toFloat()), units.temp(high.toFloat()))
                },
                ahead = hourly { it.tempExactC ?: it.tempC.toFloat() }
            // The forecast has the actual temperature of the coming hours, and the chart says so
            ).chartedAround(least = 12f) { strings.get(R.string.card_feels_like_actual, units.temp(current.tempC?.toFloat())) }
        }
        TileMetric.UV -> tile(
            metric, current.uvIndex?.roundToInt()?.toString() ?: NO_VALUE,
            second = current.uvIndex?.let { strings.get(uvCategoryRes(it.roundToInt())) },
            note = MetricNotes.uv(current.uvIndex, current.uvMaxToday, strings),
            gauge = TileGauge.Scale(current.uvIndex?.let { it / UV_TOP }, UvColors),
            ahead = hourly { it.uvIndex }
        ).charted(least = 6f) { it.roundToInt().toString() }

        TileMetric.AIR_QUALITY -> {
            val aqi = shown.airQuality?.europeanAqi
            tile(
                metric, aqi?.toString() ?: NO_VALUE,
                second = aqi?.let { strings.get(aqiCategoryRes(it)) },
                note = if (aqi == null) strings.get(R.string.note_not_saved) else null,
                gauge = TileGauge.Scale(aqi?.let { it / 100f }, AqiColors),
                pollutants = shown.airQuality?.let(Pollutant::of).orEmpty()
            )
        }
        TileMetric.WIND -> {
            val gusts = units.speed(current.windGustMs)
            val from = current.windDirDeg?.let { strings.get(compassShortRes(it)) }
            tile(
                metric, units.speedNumber(current.windSpeedMs), unit = units.windLabel,
                second = from,
                note = if (from != null) strings.get(R.string.card_wind_gusts_dir, gusts, from) else strings.get(R.string.card_wind_gusts, gusts),
                gauge = TileGauge.Compass(current.windDirDeg),
                ahead = hourly { it.windExactMs ?: it.windMs.toFloat() }
            ).charted(least = 10f) { units.speed(it) }
        }
        TileMetric.HUMIDITY -> tile(
            metric, current.humidityPct?.let(strings::percent) ?: NO_VALUE,
            note = MetricNotes.dewPoint(current.dewPointC, units, strings),
            gauge = TileGauge.Fill(current.humidityPct?.let { it / 100f }, WATER),
            ahead = hourly { it.humidityPct?.toFloat() }
        ).charted(least = 100f) { strings.percent(it.roundToInt()) }
        TileMetric.PRESSURE -> {
            val hpa = current.pressureHpa?.toFloat()
            tile(
                metric, units.pressureNumber(hpa), unit = units.pressureLabel,
                note = when (current.pressureTrend) {
                    "Rising" -> strings.get(R.string.pressure_trend_rising)
                    "Steady" -> strings.get(R.string.pressure_trend_steady)
                    "Falling" -> strings.get(R.string.pressure_trend_falling)
                    else -> null
                },
                gauge = TileGauge.Barometer(hpa?.let(PressureGauge::needleDeg), current.pressureTrend),
                ahead = hourly { it.pressureHpa }
            ).chartedAround(least = 12f) { units.pressureNumber(it) + " " + units.pressureLabel }
        }
        TileMetric.VISIBILITY -> tile(
            metric, units.distanceNumber(current.visibilityKm), unit = units.distanceLabel,
            note = MetricNotes.visibility(current.visibilityKm, strings),
            // The app calls a view of 20 km perfect; there is nothing to see beyond the end of the ring
            gauge = TileGauge.Fill(current.visibilityKm?.let { (it / CLEAR_VIEW_KM).coerceAtMost(1f) }, AIR)
        )
        TileMetric.PRECIPITATION -> {
            val today = shown.daily.getOrNull(0)?.amountMm
            tile(
                metric, units.precipAmount(today), second = strings.get(R.string.today),
                note = MetricNotes.precipitation(shown.daily.getOrNull(1)?.amountMm, units, strings),
                gauge = TileGauge.Fall(forecast.plainHours)
            )
        }
        TileMetric.SUN -> {
            val card = SunCard.of(shown.astronomy, shown.sunEvents, zone, nowMs / 1000, is24Hour, strings)
            TileContent(
                metric = metric,
                title = strings.get(if (card.isUp) R.string.card_sunset_title else R.string.card_sunrise_title),
                name = strings.get(if (card.isUp) R.string.detail_metric_sunset else R.string.detail_metric_sunrise),
                icon = if (card.isUp) "sunset" else "sunrise",
                value = card.time, unit = null, second = null, note = card.note, gauge = TileGauge.Sun(card)
            )
        }
        TileMetric.AVERAGES -> {
            val high = current.highC?.toFloat()
            val delta = if (normals != null && high != null) units.tempDifference(high, normals.avgHighC) else null
            tile(
                metric,
                when {
                    delta == null -> NO_VALUE
                    delta > 0 -> "+$delta°"
                    delta < 0 -> "−${abs(delta)}°"
                    else -> "0°"
                },
                note = strings.get(
                    when {
                        delta == null -> R.string.card_averages_none
                        delta > 0 -> R.string.card_averages_above
                        delta < 0 -> R.string.card_averages_below
                        else -> R.string.card_averages_same
                    }
                ),
                gauge = current.lowC?.let { low ->
                    if (normals == null || high == null) return@let null
                    TileGauge.Usual(
                        low.toFloat()..high, normals.avgLowC..normals.avgHighC,
                        strings.get(R.string.today) to strings.get(R.string.card_averages_row_average),
                        strings.get(R.string.card_averages_high, units.temp(high)) to strings.get(R.string.card_averages_high, units.temp(normals.avgHighC))
                    )
                } ?: TileGauge.None,
                months = normals?.months?.takeIf { it.size == 12 }?.sortedBy { it.month }?.map { it.avgLowC..it.avgHighC }.orEmpty(),
                month = Instant.ofEpochMilli(nowMs).atZone(zone).monthValue - 1
            )
        }
        TileMetric.MOON -> tile(
            metric, strings.percent(shown.astronomy.moonIlluminationPct),
            second = strings.displayMoonPhase(shown.astronomy.moonPhaseName),
            note = moonEventText(shown.astronomy, zone, is24Hour, strings)
        )
        TileMetric.WAVES -> tile(metric, units.waveHeight(forecast.waveHeightM))
    }

    /** Waves are left out where there are none, as everywhere else in the app. */
    fun has(metric: TileMetric): Boolean = metric != TileMetric.WAVES || forecast.waveHeightM != null

    private fun tile(
        metric: TileMetric,
        value: String,
        unit: String? = null,
        second: String? = null,
        note: String? = null,
        gauge: TileGauge = TileGauge.None,
        ahead: List<Float> = emptyList(),
        pollutants: List<Pollutant> = emptyList(),
        months: List<ClosedFloatingPointRange<Float>> = emptyList(),
        month: Int = 0
    ) = TileContent(
        metric = metric, title = strings.get(metric.titleRes), name = strings.get(metric.nameRes), icon = metric.icon,
        // Without a value there is nothing to give a unit to
        value = value, unit = unit.takeIf { value != NO_VALUE }, second = second, note = note, gauge = gauge, ahead = ahead, pollutants = pollutants, months = months, month = month
    )

    private fun TileContent.with(from: Float, to: Float, text: String?) =
        TileContent(metric, title, name, icon, value, unit, second, note, short, gauge, ahead, from to to, text)

    /** A chart from zero up to its highest value, but at least to [least], so that little looks little. */
    private fun TileContent.charted(least: Float, text: (Float) -> String): TileContent =
        ahead.maxOrNull()?.let { with(0f, maxOf(it, least), text(it)) } ?: this

    /** A chart of values that are never near zero: it covers at least [least] of them. */
    private fun TileContent.chartedAround(least: Float, text: (Float) -> String): TileContent {
        val low = ahead.minOrNull() ?: return this
        val high = ahead.max()
        val spare = ((least - (high - low)) / 2f).coerceAtLeast(1f)
        return with(low - spare, high + spare, text(high))
    }

    /** Empty unless every coming hour is known: a gap would look like a calm. */
    private fun hourly(value: (HourlyForecastItem) -> Float?): List<Float> {
        val values = shown.hourly.map(value)
        return if (values.size >= HOURS_AHEAD && values.all { it != null }) values.filterNotNull() else emptyList()
    }

    private companion object {
        const val UV_TOP = 11f
        const val CLEAR_VIEW_KM = 20f
        const val HOURS_AHEAD = 12
        const val WATER = 0xFF7CD4FF.toInt()
        const val AIR = 0xFF9DE6FF.toInt()
        val UvColors = UvGradientColors.map { it.toArgb() }.toIntArray()
        val AqiColors = AqiGradientColors.map { it.toArgb() }.toIntArray()
    }
}
