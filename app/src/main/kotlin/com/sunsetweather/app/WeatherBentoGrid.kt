package com.sunsetweather.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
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
import com.sunsetweather.core.model.DetailMetric
import com.sunsetweather.core.model.PrecipUnit
import com.sunsetweather.core.model.WindUnit
import com.sunsetweather.core.model.formatTemp
import com.sunsetweather.core.shaders.LocalGlassBackdrop
import com.sunsetweather.core.shaders.PinnedCardColumn
import com.sunsetweather.core.shaders.PixelLiquidGlassCard
import com.sunsetweather.core.shaders.PixelMoon3D
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun WeatherBentoGrid(
    metrics: CurrentWeatherMetrics,
    astronomy: AstronomyInfo,
    airQuality: AirQualityInfo?,
    useFahrenheit: Boolean,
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

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (airQuality != null) {
            AirQualityBentoCard(
                aqi = airQuality,
                modifier = Modifier.opens(DetailMetric.AIR_QUALITY)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UvIndexBentoCard(metrics = metrics, modifier = Modifier.weight(1f).opens(DetailMetric.UV))
            SunPathBentoCard(astronomy = astronomy, modifier = Modifier.weight(1f).opens(DetailMetric.SUN))
        }

        // Full width: a lone half card here would leave a hole in the two-column grid
        AveragesBentoCard(
            normals = normals,
            todayHighC = todayHighC,
            units = units,
            loading = normalsLoading,
            onShown = onAveragesShown,
            refreshKey = averagesKey,
            modifier = Modifier.opens(DetailMetric.AVERAGES)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            WindCompassBentoCard(
                metrics = metrics,
                windUnit = windUnit,
                modifier = Modifier.weight(1f).opens(DetailMetric.WIND)
            )
            Precipitation24hBentoCard(metrics = metrics, units = units, modifier = Modifier.weight(1f).opens(DetailMetric.PRECIPITATION))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FeelsLikeBentoCard(
                metrics = metrics,
                useFahrenheit = useFahrenheit,
                modifier = Modifier.weight(1f).opens(DetailMetric.CONDITIONS)
            )
            HumidityBentoCard(
                metrics = metrics,
                useFahrenheit = useFahrenheit,
                modifier = Modifier.weight(1f).opens(DetailMetric.HUMIDITY)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VisibilityBentoCard(metrics = metrics, units = units, modifier = Modifier.weight(1f).opens(DetailMetric.VISIBILITY))
            PressureBentoCard(metrics = metrics, units = units, modifier = Modifier.weight(1f).opens(DetailMetric.PRESSURE))
        }

        MoonPhaseBentoCard(
            astronomy = astronomy,
            isSouthernHemisphere = isSouthernHemisphere,
            modifier = Modifier.opens(DetailMetric.MOON)
        )
    }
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
    val px = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val fraction = (aqi.europeanAqi / 100f).coerceIn(0.02f, 0.98f)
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
            Text(text = detail, style = typo.caption)
            Spacer(modifier = Modifier.height(12.dp))
            PixelSpectrumBar(
                fraction = fraction,
                colors = AqiGradientColors,
                pixelSizePx = px,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
            )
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
private fun UvIndexBentoCard(
    metrics: CurrentWeatherMetrics,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val px = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val uvValue = String.format(Locale.US, "%.1f", metrics.uvIndex)
    val uvPeak = String.format(Locale.US, "%.1f", metrics.uvMaxToday)
    val fraction = (metrics.uvIndex / 11f).coerceIn(0.03f, 0.97f)

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "uv", title = "UV INDEX") },
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            fillBody = true
        ) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = uvValue, style = typo.metricValueLarge.copy(fontSize = 30.sp))
            Text(
                text = metrics.uvCategory,
                style = typo.body.copy(color = PixelWeatherPalette.TextPrimary)
            )
            Spacer(modifier = Modifier.weight(1f))
            PixelSpectrumBar(
                fraction = fraction,
                colors = UvGradientColors,
                pixelSizePx = px,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Peak today: $uvPeak",
                style = typo.caption,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SunPathBentoCard(
    astronomy: AstronomyInfo,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val px = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val isDaylight = astronomy.nowEpochSec in astronomy.sunriseEpochSec..astronomy.sunsetEpochSec
    val title = if (isDaylight) "SUNSET" else "SUNRISE"
    val primaryTime = if (isDaylight) astronomy.sunsetTime else astronomy.sunriseTime
    val footerLabel = if (isDaylight) {
        "Sunrise: ${astronomy.sunriseTime}"
    } else {
        "Sunset: ${astronomy.sunsetTime}"
    }
    val span = (astronomy.sunsetEpochSec - astronomy.sunriseEpochSec).coerceAtLeast(1L)
    val dayProgress = ((astronomy.nowEpochSec - astronomy.sunriseEpochSec).toFloat() / span.toFloat())
        .coerceIn(0f, 1f)

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = if (isDaylight) "sunset" else "sunrise", title = title) },
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            fillBody = true
        ) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = primaryTime, style = typo.metricValueLarge.copy(fontSize = 26.sp))
            Spacer(modifier = Modifier.height(6.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                val cell = px.coerceAtLeast(2f)
                val w = size.width
                val h = size.height
                val horizonY = floor((h * 0.62f) / cell) * cell
                val amp = h * 0.42f

                // Horizon line
                drawRect(
                    color = Color(0x55FFFFFF),
                    topLeft = Offset(0f, horizonY),
                    size = Size(w, cell)
                )

                // Sinusoidal pixel-stepped solar curve
                val cols = (w / cell).toInt().coerceAtLeast(1)
                for (c in 0..cols) {
                    val t = c.toFloat() / cols.toFloat()
                    val yRaw = horizonY - sin(t * 2.0 * PI - PI * 0.5).toFloat() * amp
                    val ySnap = floor(yRaw / cell) * cell
                    val xSnap = c * cell
                    val above = ySnap <= horizonY
                    val dotColor = if (above) Color(0xCCEAF4FF) else Color(0x447C92A4)
                    drawRect(
                        color = dotColor,
                        topLeft = Offset(xSnap, ySnap.coerceIn(0f, h - cell)),
                        size = Size(cell, cell)
                    )
                }

                // Current sun marker along the curve
                val sunT = if (isDaylight) 0.25f + 0.50f * dayProgress else 0.08f
                val sunX = floor((sunT * w) / cell) * cell
                val sunYRaw = horizonY - sin(sunT * 2.0 * PI - PI * 0.5).toFloat() * amp
                val sunY = (floor(sunYRaw / cell) * cell).coerceIn(cell, h - cell * 2f)
                val dotR = cell * 2f
                drawRect(
                    color = if (isDaylight) Color(0x55FFE073) else Color(0x337CD4FF),
                    topLeft = Offset(sunX - dotR, sunY - dotR),
                    size = Size(dotR * 2f + cell, dotR * 2f + cell)
                )
                drawRect(
                    color = if (isDaylight) Color(0xFFFFF4C2) else Color(0xFFD8ECFF),
                    topLeft = Offset(sunX - cell, sunY - cell),
                    size = Size(cell * 3f, cell * 3f)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(text = footerLabel, style = typo.caption, maxLines = 1)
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
                .padding(16.dp),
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

@Composable
private fun Precipitation24hBentoCard(
    metrics: CurrentWeatherMetrics,
    units: UnitFormat,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val formatted = units.precipAmount(metrics.precip24hMm)
    val note = when {
        metrics.precipMmHr >= 0.5f -> {
            val places = if (units.precip == PrecipUnit.INCH) 2 else 1
            "${UnitFormat.decimals(units.precipValue(metrics.precipMmHr), places)} ${units.precip.label}/h falling now"
        }
        metrics.precip24hMm >= 0.2f -> "Measured over the past 24h"
        else -> "Dry conditions in the last 24h"
    }

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "drop", title = "PRECIPITATION") },
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            fillBody = true
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = formatted, style = typo.metricValueLarge.copy(fontSize = 28.sp))
            Text(
                text = "in last 24h",
                style = typo.body.copy(color = PixelWeatherPalette.RainBlue)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(text = note, style = typo.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun FeelsLikeBentoCard(
    metrics: CurrentWeatherMetrics,
    useFahrenheit: Boolean,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val diff = metrics.feelsLikeC - metrics.tempC
    val note = when {
        diff <= -2 -> "Wind makes it feel cooler."
        diff >= 2 -> "Humidity makes it feel warmer."
        else -> "Similar to the actual temperature."
    }

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "thermo", title = "FEELS LIKE") },
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            fillBody = true
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = formatTemp(metrics.feelsLikeC, useFahrenheit),
                style = typo.metricValueLarge.copy(fontSize = 32.sp)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(text = note, style = typo.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HumidityBentoCard(
    metrics: CurrentWeatherMetrics,
    useFahrenheit: Boolean,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val dew = formatTemp(metrics.dewPointC, useFahrenheit)

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "humidity", title = "HUMIDITY") },
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            fillBody = true
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "${metrics.humidityPct}%",
                style = typo.metricValueLarge.copy(fontSize = 32.sp)
            )
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "The dew point is $dew right now.",
                style = typo.caption,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun VisibilityBentoCard(
    metrics: CurrentWeatherMetrics,
    units: UnitFormat,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val valueStr = units.distanceText(metrics.visibilityKm)
    val note = when {
        metrics.visibilityKm >= 10f -> "Clear view of the horizon."
        metrics.visibilityKm >= 4f -> "Light haze or precipitation."
        else -> "Reduced visibility — fog or heavy rain."
    }

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "visibility", title = "VISIBILITY") },
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            fillBody = true
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = valueStr, style = typo.metricValueLarge.copy(fontSize = 28.sp))
            Spacer(modifier = Modifier.weight(1f))
            Text(text = note, style = typo.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PressureBentoCard(
    metrics: CurrentWeatherMetrics,
    units: UnitFormat,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val px = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val frac = ((metrics.pressureHpa - 960f) / 90f).coerceIn(0f, 1f)

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "pressure", title = "PRESSURE") },
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            fillBody = true
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(2.dp)) {
                    val cell = px.coerceAtLeast(2f)
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.56f
                    val radius = minOf(size.width, size.height) * 0.44f
                    val ticks = 28
                    val startDeg = 150.0
                    val sweepDeg = 240.0
                    for (i in 0..ticks) {
                        val t = i.toFloat() / ticks.toFloat()
                        val rad = (startDeg + sweepDeg * t) * (PI / 180.0)
                        val isActive = t <= frac
                        val rx = floor((cx + cos(rad).toFloat() * radius) / cell) * cell
                        val ry = floor((cy + sin(rad).toFloat() * radius) / cell) * cell
                        val sz = if (i % 7 == 0) cell * 2f else cell * 1.25f
                        drawRect(
                            color = if (isActive) Color(0xFF7CD4FF) else Color(0x40FFFFFF),
                            topLeft = Offset(rx - sz * 0.5f, ry - sz * 0.5f),
                            size = Size(sz, sz)
                        )
                    }

                    // Active needle marker on arc
                    val needleRad = (startDeg + sweepDeg * frac) * (PI / 180.0)
                    val nx = floor((cx + cos(needleRad).toFloat() * radius) / cell) * cell
                    val ny = floor((cy + sin(needleRad).toFloat() * radius) / cell) * cell
                    drawRect(
                        color = Color.White,
                        topLeft = Offset(nx - cell * 1.5f, ny - cell * 1.5f),
                        size = Size(cell * 3f, cell * 3f)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(top = 8.dp)
                ) {
                    Text(
                        text = units.pressureNumber(metrics.pressureHpa.toFloat()),
                        style = typo.metricValueLarge.copy(fontSize = 20.sp)
                    )
                    Text(
                        text = units.pressure.label,
                        style = typo.caption.copy(fontSize = 10.sp)
                    )
                }
            }
            Text(text = metrics.pressureTrend, style = typo.caption, maxLines = 1)
        }
    }
}

@Composable
private fun MoonPhaseBentoCard(
    astronomy: AstronomyInfo,
    isSouthernHemisphere: Boolean,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val px = LocalGlassBackdrop.current?.pixelSizePx ?: 2f

    PixelLiquidGlassCard(
        cornerRadius = 30.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "moon", title = astronomy.moonPhaseName.uppercase(Locale.ENGLISH)) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MoonMetricRow("Illumination", "${astronomy.moonIlluminationPct}%")
                    HorizontalDivider(color = PixelWeatherPalette.Divider, thickness = 1.dp)
                    MoonMetricRow("Moonset", astronomy.moonsetTime)
                    HorizontalDivider(color = PixelWeatherPalette.Divider, thickness = 1.dp)
                    MoonMetricRow("Next Full Moon", "${astronomy.nextFullMoonDays}d")
                }
                Spacer(modifier = Modifier.width(18.dp))
                PixelMoon3D(
                    phase = astronomy.moonPhase,
                    pixelSizePx = px,
                    isSouthernHemisphere = isSouthernHemisphere,
                    showAtmosphereGlow = true,
                    modifier = Modifier.size(104.dp)
                )
            }
        }
    }
}

@Composable
private fun MoonMetricRow(label: String, value: String) {
    val typo = PixelTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = typo.caption)
        Text(
            text = value,
            style = typo.metricValue.copy(color = PixelWeatherPalette.TextPrimary)
        )
    }
}

@Composable
private fun PixelSpectrumBar(
    fraction: Float,
    colors: List<Color>,
    pixelSizePx: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cell = pixelSizePx.coerceAtLeast(2f)
        val h = size.height
        val w = size.width
        val stepCount = (w / (cell * 2f)).toInt().coerceAtLeast(1)
        val segW = w / stepCount.toFloat()
        for (i in 0 until stepCount) {
            val t = i.toFloat() / (stepCount - 1).coerceAtLeast(1).toFloat()
            val color = sampleRamp(colors, t)
            drawRect(
                color = color,
                topLeft = Offset(i * segW, h * 0.2f),
                size = Size(segW + 0.5f, h * 0.6f)
            )
        }

        // Crisp ringed position marker dot
        val cx = (w * fraction).coerceIn(h * 0.5f, w - h * 0.5f)
        val r = h * 0.55f
        drawRect(
            color = Color(0xCC0A1118),
            topLeft = Offset(cx - r - cell * 0.5f, h * 0.5f - r - cell * 0.5f),
            size = Size((r + cell * 0.5f) * 2f, (r + cell * 0.5f) * 2f)
        )
        drawRect(
            color = Color.White,
            topLeft = Offset(cx - r + cell * 0.5f, h * 0.5f - r + cell * 0.5f),
            size = Size((r - cell * 0.5f) * 2f, (r - cell * 0.5f) * 2f)
        )
    }
}

private fun sampleRamp(colors: List<Color>, t: Float): Color {
    if (colors.isEmpty()) return Color.White
    if (colors.size == 1) return colors[0]
    val scaled = t.coerceIn(0f, 1f) * (colors.size - 1)
    val idx = scaled.toInt().coerceIn(0, colors.size - 2)
    val f = scaled - idx
    val a = colors[idx]
    val b = colors[idx + 1]
    return Color(
        red = a.red + (b.red - a.red) * f,
        green = a.green + (b.green - a.green) * f,
        blue = a.blue + (b.blue - a.blue) * f,
        alpha = 1f
    )
}

private val AqiGradientColors = listOf(
    Color(0xFF4CE07A),
    Color(0xFFFFE055),
    Color(0xFFFF9640),
    Color(0xFFE84A5F),
    Color(0xFF9A55E8)
)

private val UvGradientColors = listOf(
    Color(0xFF4CE07A),
    Color(0xFFFFE055),
    Color(0xFFFF9640),
    Color(0xFFE84A5F),
    Color(0xFFB56BFF)
)
