package com.sunsetweather.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunsetweather.app.detail.UnitFormat
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelTinyIcon
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.model.AirQualityInfo
import com.sunsetweather.core.model.AstronomyInfo
import com.sunsetweather.core.model.ClimateNormals
import com.sunsetweather.core.model.CurrentWeatherMetrics
import com.sunsetweather.core.model.DailyForecastItem
import com.sunsetweather.core.model.DetailMetric
import com.sunsetweather.core.model.SunEvent
import com.sunsetweather.core.model.WindUnit
import com.sunsetweather.core.shaders.LocalGlassBackdrop
import com.sunsetweather.core.shaders.PinnedCardColumn
import com.sunsetweather.core.shaders.PixelLiquidGlassCard
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

@Composable
internal fun WeatherBentoGrid(
    metrics: CurrentWeatherMetrics,
    astronomy: AstronomyInfo,
    airQuality: AirQualityInfo?,
    daily: List<DailyForecastItem>,
    sunEvents: List<SunEvent>,
    timezoneId: String,
    windUnit: WindUnit,
    units: UnitFormat,
    normals: ClimateNormals?,
    todayHighC: Float?,
    normalsLoading: Boolean,
    onAveragesShown: () -> Unit,
    averagesKey: Any,
    isSouthernHemisphere: Boolean = false,
    onOpenDetail: (DetailMetric) -> Unit = {}
) {
    fun Modifier.opens(metric: DetailMetric) = quietClickable { onOpenDetail(metric) }

    Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
        if (airQuality != null) {
            AirQualityBentoCard(
                aqi = airQuality,
                modifier = Modifier.opens(DetailMetric.AIR_QUALITY)
            )
        }

        // Same order and shapes as iOS: everything below air quality is a square
        BentoRow {
            FeelsLikeBentoCard(
                metrics = metrics,
                units = units,
                modifier = Modifier.weight(1f).opens(DetailMetric.CONDITIONS)
            )
            WindCompassBentoCard(
                metrics = metrics,
                windUnit = windUnit,
                modifier = Modifier.weight(1f).opens(DetailMetric.WIND)
            )
        }
        BentoRow {
            MoonPhaseBentoCard(
                astronomy = astronomy,
                isSouthernHemisphere = isSouthernHemisphere,
                modifier = Modifier.weight(1f).opens(DetailMetric.MOON)
            )
            SunPathBentoCard(
                astronomy = astronomy,
                events = sunEvents,
                timezoneId = timezoneId,
                modifier = Modifier.weight(1f).opens(DetailMetric.SUN)
            )
        }
        BentoRow {
            UvIndexBentoCard(metrics = metrics, modifier = Modifier.weight(1f).opens(DetailMetric.UV))
            AveragesBentoCard(
                normals = normals,
                todayHighC = todayHighC,
                units = units,
                loading = normalsLoading,
                onShown = onAveragesShown,
                refreshKey = averagesKey,
                modifier = Modifier.weight(1f).opens(DetailMetric.AVERAGES)
            )
        }
        BentoRow {
            PrecipitationBentoCard(
                todayMm = daily.getOrNull(0)?.amountMm,
                tomorrowMm = daily.getOrNull(1)?.amountMm,
                units = units,
                modifier = Modifier.weight(1f).opens(DetailMetric.PRECIPITATION)
            )
            VisibilityBentoCard(metrics = metrics, units = units, modifier = Modifier.weight(1f).opens(DetailMetric.VISIBILITY))
        }
        BentoRow {
            HumidityBentoCard(
                metrics = metrics,
                units = units,
                modifier = Modifier.weight(1f).opens(DetailMetric.HUMIDITY)
            )
            PressureBentoCard(metrics = metrics, units = units, modifier = Modifier.weight(1f).opens(DetailMetric.PRESSURE))
        }
    }
}

@Composable
private fun BentoRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CardGap),
        content = content
    )
}

/** Clickable without a ripple, which would cut across the pixel-art glass. */
internal fun Modifier.quietClickable(onClick: () -> Unit): Modifier =
    clickable(interactionSource = null, indication = null, onClick = onClick)

@Composable
internal fun BentoHeader(iconType: String, title: String) {
    val typo = PixelTheme.typography
    Row(verticalAlignment = Alignment.CenterVertically) {
        PixelTinyIcon(
            type = iconType,
            tint = PixelWeatherPalette.TextMuted,
            modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = title,
            style = typo.cardHeader,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() }
        )
    }
}

@Composable
private fun AirQualityBentoCard(aqi: AirQualityInfo, modifier: Modifier = Modifier) {
    val typo = PixelTheme.typography
    val detail = when {
        aqi.europeanAqi <= 20 -> "Air quality is clean with low particulate levels."
        aqi.europeanAqi <= 40 -> "Fair air quality suitable for outdoor activity."
        aqi.europeanAqi <= 60 -> "Moderate particulate levels across the area."
        else -> "Elevated particulates — consider limiting prolonged exertion."
    }

    PixelLiquidGlassCard(
        cornerRadius = 30.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "aqi", title = "AIR QUALITY") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${aqi.europeanAqi} · ${aqi.category}",
                style = typo.metricValueLarge.copy(fontSize = 24.sp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = detail, style = MetricText.note)
            Spacer(modifier = Modifier.height(12.dp))
            SpectrumBar(fraction = aqi.europeanAqi / 100f, colors = AqiGradientColors)
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "PM2.5 ${String.format(Locale.US, "%.1f", aqi.pm25)} · PM10 ${String.format(Locale.US, "%.1f", aqi.pm10)} µg/m³",
                    style = typo.caption.copy(color = PixelWeatherPalette.TextSecondary)
                )
                Text(
                    text = "US ${aqi.usAqi}",
                    style = typo.caption.copy(color = PixelWeatherPalette.TextMuted)
                )
            }
        }
    }
}

@Composable
private fun WindCompassBentoCard(
    metrics: CurrentWeatherMetrics,
    windUnit: WindUnit,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val px = LocalGlassBackdrop.current?.pixelSizePx ?: 2f

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "wind", title = "WIND") },
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            fillBody = true
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(4.dp)) {
                    val cell = px.coerceAtLeast(2f)
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    val radius = minOf(size.width, size.height) * 0.44f
                    val stepCount = 36
                    for (i in 0 until stepCount) {
                        val a = i * (2.0 * PI / stepCount)
                        val isCardinal = i % 9 == 0
                        val rx = floor((cx + cos(a).toFloat() * radius) / cell) * cell
                        val ry = floor((cy + sin(a).toFloat() * radius) / cell) * cell
                        val sz = if (isCardinal) cell * 2f else cell
                        drawRect(
                            color = if (isCardinal) Color(0xCCFFFFFF) else Color(0x4DFFFFFF),
                            topLeft = Offset(rx - sz * 0.5f, ry - sz * 0.5f),
                            size = Size(sz, sz)
                        )
                    }

                    // Pixelated wind direction pointer (pointing FROM windDirDeg toward center/outward)
                    val rad = (metrics.windDirDeg - 90f) * (PI / 180.0)
                    val tipX = cx + cos(rad).toFloat() * (radius * 0.88f)
                    val tipY = cy + sin(rad).toFloat() * (radius * 0.88f)
                    val tailX = cx - cos(rad).toFloat() * (radius * 0.84f)
                    val tailY = cy - sin(rad).toFloat() * (radius * 0.84f)
                    val segs = 12
                    for (s in 0..segs) {
                        val f = s.toFloat() / segs.toFloat()
                        if (f in 0.30f..0.70f) continue // leave clean room for speed label
                        val pxX = floor((tailX + (tipX - tailX) * f) / cell) * cell
                        val pxY = floor((tailY + (tipY - tailY) * f) / cell) * cell
                        val isTip = s >= segs - 1
                        val sz = if (isTip) cell * 2.5f else cell * 1.25f
                        drawRect(
                            color = if (isTip) Color(0xFF7CD4FF) else Color(0xCCEAF4FF),
                            topLeft = Offset(pxX - sz * 0.5f, pxY - sz * 0.5f),
                            size = Size(sz, sz)
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = windUnit.formatSpeedValue(metrics.windSpeedMs),
                        style = typo.metricValueLarge.copy(fontSize = 22.sp)
                    )
                    Text(
                        text = windUnit.label,
                        style = typo.caption.copy(fontSize = 10.sp)
                    )
                }
            }
            Text(
                text = "Gusts ${windUnit.formatSpeed(metrics.windGustMs)} · ${metrics.windCardinal}",
                style = typo.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private val AqiGradientColors = listOf(
    Color(0xFF4CE07A),
    Color(0xFFFFE055),
    Color(0xFFFF9640),
    Color(0xFFE84A5F),
    Color(0xFF9A55E8)
)
