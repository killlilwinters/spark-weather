package com.pixelweather.app

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelweather.core.designsystem.PixelTheme
import com.pixelweather.core.designsystem.PixelTinyIcon
import com.pixelweather.core.designsystem.PixelWeatherPalette
import com.pixelweather.core.model.AirQualityInfo
import com.pixelweather.core.model.AstronomyInfo
import com.pixelweather.core.model.CurrentWeatherMetrics
import com.pixelweather.core.model.WindUnit
import com.pixelweather.core.model.formatTemp
import com.pixelweather.core.shaders.LocalGlassBackdrop
import com.pixelweather.core.shaders.PixelLiquidGlassCard
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@Composable
internal fun WeatherBentoGrid(
    metrics: CurrentWeatherMetrics,
    astronomy: AstronomyInfo,
    airQuality: AirQualityInfo?,
    useFahrenheit: Boolean,
    windUnit: WindUnit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (airQuality != null) {
            AirQualityBentoCard(aqi = airQuality)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UvIndexBentoCard(metrics = metrics, modifier = Modifier.weight(1f))
            SunPathBentoCard(astronomy = astronomy, modifier = Modifier.weight(1f))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            WindCompassBentoCard(
                metrics = metrics,
                windUnit = windUnit,
                modifier = Modifier.weight(1f)
            )
            Precipitation24hBentoCard(metrics = metrics, modifier = Modifier.weight(1f))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FeelsLikeBentoCard(
                metrics = metrics,
                useFahrenheit = useFahrenheit,
                modifier = Modifier.weight(1f)
            )
            HumidityBentoCard(
                metrics = metrics,
                useFahrenheit = useFahrenheit,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VisibilityBentoCard(metrics = metrics, modifier = Modifier.weight(1f))
            PressureBentoCard(metrics = metrics, modifier = Modifier.weight(1f))
        }

        MoonPhaseBentoCard(astronomy = astronomy)
    }
}

@Composable
private fun BentoHeader(iconType: String, title: String) {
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
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AirQualityBentoCard(aqi: AirQualityInfo) {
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
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            BentoHeader(iconType = "aqi", title = "AIR QUALITY")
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            BentoHeader(iconType = "uv", title = "UV INDEX")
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            BentoHeader(iconType = "sunrise", title = title)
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            BentoHeader(iconType = "wind", title = "WIND")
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
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val formatted = if (metrics.precip24hMm >= 10f) {
        "${metrics.precip24hMm.roundToInt()} mm"
    } else {
        "${String.format(Locale.US, "%.1f", metrics.precip24hMm)} mm"
    }
    val note = when {
        metrics.precipMmHr >= 0.5f -> "${String.format(Locale.US, "%.1f", metrics.precipMmHr)} mm/h falling now"
        metrics.precip24hMm >= 0.2f -> "Measured over the past 24h"
        else -> "Dry conditions in the last 24h"
    }

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            BentoHeader(iconType = "drop", title = "PRECIPITATION")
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            BentoHeader(iconType = "thermo", title = "FEELS LIKE")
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            BentoHeader(iconType = "humidity", title = "HUMIDITY")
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
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val valueStr = if (metrics.visibilityKm >= 10f) {
        "${metrics.visibilityKm.roundToInt()} km"
    } else {
        "${String.format(Locale.US, "%.1f", metrics.visibilityKm)} km"
    }
    val note = when {
        metrics.visibilityKm >= 10f -> "Clear view of the horizon."
        metrics.visibilityKm >= 4f -> "Light haze or precipitation."
        else -> "Reduced visibility — fog or heavy rain."
    }

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            BentoHeader(iconType = "visibility", title = "VISIBILITY")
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
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val px = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val frac = ((metrics.pressureHpa - 960f) / 90f).coerceIn(0f, 1f)

    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            BentoHeader(iconType = "pressure", title = "PRESSURE")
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
                        text = "${metrics.pressureHpa}",
                        style = typo.metricValueLarge.copy(fontSize = 20.sp)
                    )
                    Text(
                        text = "hPa",
                        style = typo.caption.copy(fontSize = 10.sp)
                    )
                }
            }
            Text(text = metrics.pressureTrend, style = typo.caption, maxLines = 1)
        }
    }
}

@Composable
private fun MoonPhaseBentoCard(astronomy: AstronomyInfo) {
    val typo = PixelTheme.typography
    val px = LocalGlassBackdrop.current?.pixelSizePx ?: 2f

    PixelLiquidGlassCard(
        cornerRadius = 30.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            BentoHeader(iconType = "moon", title = astronomy.moonPhaseName.uppercase(Locale.ENGLISH))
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
                PixelMoonPhaseDisc(
                    phase = astronomy.moonPhase,
                    pixelSizePx = px,
                    modifier = Modifier.size(92.dp)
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
private fun PixelMoonPhaseDisc(
    phase: Float,
    pixelSizePx: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cell = (pixelSizePx * 1.5f).coerceAtLeast(3f)
        val cx = size.width * 0.5f
        val cy = size.height * 0.5f
        val r = minOf(size.width, size.height) * 0.46f
        val angle = phase * 2.0 * PI
        val lx = sin(angle).toFloat()
        val lz = -cos(angle).toFloat()

        val cols = (size.width / cell).toInt()
        val rows = (size.height / cell).toInt()
        for (ry in 0..rows) {
            for (rx in 0..cols) {
                val pxX = rx * cell
                val pxY = ry * cell
                val dx = (pxX + cell * 0.5f - cx) / r
                val dy = (pxY + cell * 0.5f - cy) / r
                val d2 = dx * dx + dy * dy
                if (d2 > 1f) continue

                val nz = sqrt((1f - d2).coerceAtLeast(0f))
                val ndotl = dx * lx + nz * lz
                val bayer = (((rx and 1) * 2 + (ry and 1)) xor ((rx and 2) shr 1)) * 0.25f

                // Subtle deterministic craters
                val crater = abs(sin(rx * 1.37 + ry * 0.89) * cos(rx * 0.53 - ry * 1.91)).toFloat()
                val lit = (ndotl * 1.15f + 0.10f).coerceIn(0f, 1f)
                val shade = if (lit + (bayer - 0.5f) * 0.22f > 0.16f) {
                    val tone = (lit - crater * 0.22f).coerceIn(0.25f, 1f)
                    when {
                        tone > 0.78f -> Color(0xFFF2F7FC)
                        tone > 0.52f -> Color(0xFFC8D7E6)
                        else -> Color(0xFF8CA2B8)
                    }
                } else {
                    Color(0xFF182433)
                }

                drawRect(
                    color = shade,
                    topLeft = Offset(pxX, pxY),
                    size = Size(cell, cell)
                )
            }
        }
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
