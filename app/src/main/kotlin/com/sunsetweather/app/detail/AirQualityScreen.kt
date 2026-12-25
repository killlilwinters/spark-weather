package com.sunsetweather.app.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.model.DetailDay
import kotlin.math.floor
import kotlin.math.roundToInt

private fun aqiColor(aqi: Float): Int = when {
    aqi <= 20f -> 0xFF45D6C8.toInt()
    aqi <= 40f -> 0xFF4CE07A.toInt()
    aqi <= 60f -> 0xFFFFE055.toInt()
    aqi <= 80f -> 0xFFFF9640.toInt()
    aqi <= 100f -> 0xFFE84A5F.toInt()
    else -> 0xFF9A55E8.toInt()
}

internal fun SheetContext.airQualityPage(day: DetailDay): HourlyPage {
    val values = series(day) { it.europeanAqi?.toFloat() }
    val range = finiteRange(values)
    val axis = niceAxis(0f, maxOf(100f, range?.second ?: 0f), count = 5, minStep = 20f)
    val current = current(day)
    val peak = day.hours.span { it.europeanAqi?.toFloat() }?.max?.value
    val shown = current?.europeanAqi?.toFloat() ?: peak

    fun headline(value: Float?, caption: String) = Headline(
        value = value?.roundToInt()?.toString() ?: NO_VALUE,
        secondary = value?.let { aqiCategory(it.roundToInt()) },
        caption = caption
    )

    return HourlyPage(
        headline = headline(shown, if (current?.europeanAqi != null) "Now, European AQI" else "Peak, European AQI"),
        scrubbed = { i -> headline(day.hours.getOrNull(i)?.europeanAqi?.toFloat(), timeAt(day, i)) },
        chart = ChartSpec(
            slots = day.hours.size.coerceAtLeast(1),
            min = 0f,
            max = axis.max,
            lines = listOf(
                ChartLine(
                    values, ::aqiColor, thickness = 3,
                    fill = range?.let { (_, high) ->
                        ChartFill(intArrayOf(withAlpha(aqiColor(high), 0xA0), 0x3045D6C8))
                    }
                )
            ),
            yTicks = axis.ticks { it.roundToInt().toString() },
            xTicks = xTicks(day),
            now = day.nowPosition(nowSec)
        ),
        emptyMessage = "No air quality forecast for this day".takeIf { range == null }
    )
}

@Composable
internal fun AirQualitySections(ctx: SheetContext, day: DetailDay) {
    val current = ctx.current(day)
    TextSection("Daily Summary", ctx.summaries.airQuality(day, current))

    val peak = day.hours.span { it.europeanAqi?.toFloat() }?.max?.value
    val level = current?.europeanAqi?.toFloat() ?: peak
    if (level != null) {
        SectionTitle("Health Advice")
        DetailCard {
            SpectrumScale(level / 120f)
            Spacer(Modifier.height(10.dp))
            Text(text = aqiAdvice(level.roundToInt()), style = PixelTheme.typography.body)
        }
    }

    // Pollutant readings are only measured for the present hour
    val pollutants = ctx.snapshot.airQuality.takeIf { day.dayOffset == 0 && ctx.snapshot.fetchedAtEpochMs > 0L }
    if (pollutants != null) {
        SectionTitle("Pollutants Now")
        DetailCard {
            fun amount(value: Float) = "${UnitFormat.decimals(value, 1)} µg/m³"
            ValueRow("PM2.5 (fine particles)", amount(pollutants.pm25))
            ValueRow("PM10 (coarse particles)", amount(pollutants.pm10))
            ValueRow("Nitrogen dioxide", amount(pollutants.no2))
            ValueRow("Ozone", amount(pollutants.o3))
        }
    }

    if (day.dayOffset == 0) {
        val yesterday = ctx.yesterday?.hours?.span { it.europeanAqi?.toFloat() }?.max?.value
        ComparisonSection(
            sentence = ctx.summaries.comparison("The peak air quality index", peak, yesterday, 5f),
            today = peak,
            yesterday = yesterday,
            format = { it?.roundToInt()?.toString() ?: NO_VALUE }
        )
    }
    TextSection(
        "About Air Quality",
        "The European Air Quality Index combines particles, nitrogen dioxide, ozone and sulphur " +
            "dioxide into one number, taking the worst of them. Lower is cleaner: up to 20 is good, " +
            "and above 60 the air is poor."
    )
}

private fun aqiAdvice(aqi: Int): String = when {
    aqi <= 40 -> "A fine day to be outdoors."
    aqi <= 60 -> "Fine for most people. If you are sensitive, ease off on long, hard exercise outside."
    aqi <= 80 -> "Consider shorter or gentler exercise outside, especially with asthma or heart trouble."
    else -> "Limit time outdoors and keep windows closed where you can."
}

/** The index as a ramp of blocks with the current level marked. */
@Composable
private fun SpectrumScale(fraction: Float) {
    val cell = LocalPixelCell.current
    Canvas(Modifier.fillMaxWidth().height(12.dp).padding(vertical = 1.dp)) {
        val step = cell * 3
        val count = (size.width / step).toInt().coerceAtLeast(1)
        val height = floor(size.height * 0.6f / cell) * cell
        val top = floor((size.height - height) / 2f / cell) * cell
        for (i in 0 until count) {
            drawRect(
                Color(aqiColor(i.toFloat() / count * 120f)),
                Offset(i * step, top),
                Size(step, height)
            )
        }
        val x = floor(fraction.coerceIn(0f, 1f) * (size.width - cell * 4) / cell) * cell
        drawRect(Color(0xFF12161C), Offset(x - cell, 0f), Size(cell * 6, size.height))
        drawRect(Color.White, Offset(x, cell), Size(cell * 4, size.height - cell * 2))
    }
}
