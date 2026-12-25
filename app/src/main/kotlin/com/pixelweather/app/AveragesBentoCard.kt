package com.pixelweather.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelweather.app.detail.MISSING
import com.pixelweather.app.detail.UnitFormat
import com.pixelweather.core.designsystem.PixelTheme
import com.pixelweather.core.designsystem.PixelWeatherPalette
import com.pixelweather.core.model.ClimateNormals
import com.pixelweather.core.model.WeatherDetailSource
import com.pixelweather.core.model.WeatherSnapshot
import com.pixelweather.core.shaders.PixelLiquidGlassCard
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** Climate normals for the card, or null while loading, unavailable or left over from another day. */
@Composable
internal fun rememberClimateNormals(source: WeatherDetailSource, snapshot: WeatherSnapshot): ClimateNormals? {
    val location = snapshot.location
    val normals by produceState<ClimateNormals?>(null, source, location.id, snapshot.fetchedAtEpochMs) {
        source.loadClimate(location).onSuccess { value = it }
    }
    val today = runCatching { LocalDate.now(ZoneId.of(location.timezoneId)).toString() }.getOrNull()
    return normals?.takeIf { it.locationId == location.id && it.date == today }
}

/** How today's high compares with the usual one for the date. */
@Composable
internal fun AveragesBentoCard(
    normals: ClimateNormals?,
    todayHighC: Float?,
    units: UnitFormat,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    val delta = if (normals != null && todayHighC != null) units.tempDelta(todayHighC - normals.avgHighC) else null

    PixelLiquidGlassCard(cornerRadius = 30.dp, modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
            BentoHeader(iconType = "chart", title = "AVERAGES")
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            delta == null -> MISSING
                            delta > 0 -> "+$delta°"
                            delta < 0 -> "−${abs(delta)}°"
                            else -> "0°"
                        },
                        style = typo.metricValueLarge.copy(fontSize = 30.sp)
                    )
                    Text(
                        text = when {
                            delta == null -> "No comparison yet"
                            delta > 0 -> "above average daily high"
                            delta < 0 -> "below average daily high"
                            else -> "the average daily high"
                        },
                        style = typo.body.copy(color = PixelWeatherPalette.TextPrimary)
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    AverageRow("Today", units.temp(todayHighC))
                    AverageRow("Average", units.temp(normals?.avgHighC))
                }
            }
        }
    }
}

@Composable
private fun AverageRow(label: String, high: String) {
    val typo = PixelTheme.typography
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = label, style = typo.caption, maxLines = 1, modifier = Modifier.width(66.dp))
        Text(text = "H:$high", style = typo.metricValue, maxLines = 1)
    }
}
