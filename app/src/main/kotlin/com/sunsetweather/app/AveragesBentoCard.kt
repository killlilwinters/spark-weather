package com.sunsetweather.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunsetweather.app.detail.NO_VALUE
import com.sunsetweather.app.detail.UnitFormat
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.model.ClimateNormals
import com.sunsetweather.core.shaders.PinnedCardColumn
import com.sunsetweather.core.shaders.PixelLiquidGlassCard
import kotlin.math.abs

/**
 * How today's high compares with the usual one for the date.
 *
 * [onShown] is called once the card is actually scrolled into view, and again when [refreshKey]
 * changes: the history behind it is too expensive to download for a card nobody looks at.
 */
@Composable
internal fun AveragesBentoCard(
    normals: ClimateNormals?,
    todayHighC: Float?,
    units: UnitFormat,
    loading: Boolean,
    onShown: () -> Unit,
    refreshKey: Any,
    modifier: Modifier = Modifier
) {
    var seen by remember { mutableStateOf(false) }
    if (seen) LaunchedEffect(refreshKey) { onShown() }

    val typo = PixelTheme.typography
    val delta = if (normals != null && todayHighC != null) units.tempDelta(todayHighC - normals.avgHighC) else null

    val visibility = modifier.onGloballyPositioned {
        // Zero while scrolled out of sight or on a neighbouring city's page
        val bounds = it.boundsInWindow()
        if (!seen && bounds.width > 0f && bounds.height > 0f) seen = true
    }
    PixelLiquidGlassCard(cornerRadius = 30.dp, modifier = visibility.fillMaxWidth()) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "chart", title = "AVERAGES") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            delta == null -> NO_VALUE
                            delta > 0 -> "+$delta°"
                            delta < 0 -> "−${abs(delta)}°"
                            else -> "0°"
                        },
                        style = typo.metricValueLarge.copy(fontSize = 30.sp)
                    )
                    Text(
                        text = when {
                            delta == null -> if (loading) "Reading past years…" else "No comparison yet"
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
