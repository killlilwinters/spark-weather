package com.sparkweather.app

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sparkweather.app.detail.NO_VALUE
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.ClimateNormals
import com.sparkweather.core.shaders.PinnedCardColumn
import com.sparkweather.core.shaders.PixelLiquidGlassCard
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

    val delta = if (normals != null && todayHighC != null) units.tempDifference(todayHighC, normals.avgHighC) else null

    val visibility = modifier.onGloballyPositioned {
        // Zero while scrolled out of sight or on a neighbouring city's page
        val bounds = it.boundsInWindow()
        if (!seen && bounds.width > 0f && bounds.height > 0f) seen = true
    }
    val sentence = MetricText.note.copy(lineHeight = 20.sp)
    MetricCard(icon = "chart", title = stringResource(R.string.card_averages_title), modifier = visibility) {
        CardNumber(
            when {
                delta == null -> NO_VALUE
                delta > 0 -> "+$delta°"
                delta < 0 -> "−${abs(delta)}°"
                else -> "0°"
            }
        )
        Text(
            text = stringResource(
                when {
                    delta == null -> if (loading) R.string.card_averages_loading else R.string.card_averages_none
                    delta > 0 -> R.string.card_averages_above
                    delta < 0 -> R.string.card_averages_below
                    else -> R.string.card_averages_same
                }
            ),
            style = sentence,
            maxLines = 2,
            modifier = MetricCardStyle.Inset.snug(sentence)
        )
        Spacer(modifier = Modifier.weight(1f))
        AverageRow(stringResource(R.string.today), units.temp(todayHighC))
        AverageRow(stringResource(R.string.card_averages_row_average), units.temp(normals?.avgHighC))
    }
}

@Composable
private fun AverageRow(label: String, high: String) {
    Row(modifier = MetricCardStyle.Inset.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MetricText.note.copy(color = PixelWeatherPalette.TextFaint),
            maxLines = 1,
            modifier = Modifier.weight(1f).snug(MetricText.note)
        )
        Text(
            text = stringResource(R.string.card_averages_high, high),
            style = MetricText.note,
            maxLines = 1,
            modifier = Modifier.snug(MetricText.note)
        )
    }
}
