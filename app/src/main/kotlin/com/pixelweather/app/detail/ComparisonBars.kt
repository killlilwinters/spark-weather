package com.pixelweather.app.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pixelweather.core.designsystem.PixelTheme
import com.pixelweather.core.designsystem.PixelWeatherPalette
import kotlin.math.floor

/** "Daily Comparison": the sentence, then today's and yesterday's figures as two bars. */
@Composable
internal fun ComparisonSection(
    sentence: String,
    today: Float?,
    yesterday: Float?,
    format: (Float?) -> String
) {
    SectionTitle("Daily Comparison")
    DetailCard {
        Text(text = sentence, style = PixelTheme.typography.body.copy(color = PixelWeatherPalette.TextPrimary))
        Spacer(Modifier.height(12.dp))
        val top = maxOf(today ?: 0f, yesterday ?: 0f).coerceAtLeast(0.001f)
        ComparisonBar("Today", (today ?: 0f) / top, format(today), Color(0xFFF4F8FF), Color(0xFF12161C))
        Spacer(Modifier.height(8.dp))
        ComparisonBar(
            "Yesterday",
            (yesterday ?: 0f) / top,
            format(yesterday),
            DetailColors.CardRaised,
            PixelWeatherPalette.TextPrimary
        )
    }
}

@Composable
private fun ComparisonBar(label: String, fraction: Float, value: String, fill: Color, textColor: Color) {
    val style = PixelTheme.typography.caption
    Row(verticalAlignment = Alignment.CenterVertically) {
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            // Even a zero keeps room for its label
            val width = maxWidth * (0.34f + 0.66f * fraction.coerceIn(0f, 1f))
            Box(
                modifier = Modifier
                    .width(width)
                    .height(24.dp)
                    .clip(pixelRounded(6.dp))
                    .background(fill),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = label,
                    style = style.copy(color = textColor),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }
        Text(
            text = value,
            style = PixelTheme.typography.metricValue,
            maxLines = 1,
            modifier = Modifier.padding(start = 10.dp)
        )
    }
}

/** The temperature version: each day's low-to-high span on a shared scale. */
@Composable
internal fun RangeComparisonSection(
    sentence: String,
    today: Pair<Float, Float>?,
    yesterday: Pair<Float, Float>?,
    units: UnitFormat,
    now: Float?
) {
    SectionTitle("Daily Comparison")
    DetailCard {
        Text(text = sentence, style = PixelTheme.typography.body.copy(color = PixelWeatherPalette.TextPrimary))
        Spacer(Modifier.height(10.dp))
        PixelDivider()
        Spacer(Modifier.height(10.dp))
        val low = listOfNotNull(today?.first, yesterday?.first, now).minOrNull() ?: 0f
        val high = listOfNotNull(today?.second, yesterday?.second, now).maxOrNull() ?: 1f
        RangeRow("Today", today, low, high, units, now)
        Spacer(Modifier.height(8.dp))
        RangeRow("Yesterday", yesterday, low, high, units, null)
    }
}

/** A labelled low-to-high span inside [from]..[to]; also used for monthly averages. */
@Composable
internal fun RangeRow(
    label: String,
    range: Pair<Float, Float>?,
    from: Float,
    to: Float,
    units: UnitFormat,
    now: Float? = null,
    color: Color = DetailColors.Accent,
    labelWidth: androidx.compose.ui.unit.Dp = 92.dp
) {
    val style = PixelTheme.typography.metricValue
    val cell = LocalPixelCell.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = style, maxLines = 1, modifier = Modifier.width(labelWidth))
        Text(
            text = units.temp(range?.first),
            style = style.copy(color = DetailColors.Muted),
            maxLines = 1,
            modifier = Modifier.width(44.dp)
        )
        Canvas(modifier = Modifier.weight(1f).height(8.dp).padding(horizontal = 6.dp)) {
            val height = floor(size.height / cell / 1.5f).coerceAtLeast(2f) * cell
            val y = floor((size.height - height) / 2f / cell) * cell
            drawRect(PixelWeatherPalette.TrackBg, Offset(0f, y), Size(size.width, height))
            if (range != null) {
                val span = (to - from).coerceAtLeast(0.001f)
                val x0 = floor((range.first - from) / span * size.width / cell) * cell
                val x1 = floor((range.second - from) / span * size.width / cell) * cell
                drawRect(color, Offset(x0, y), Size((x1 - x0).coerceAtLeast(cell * 3), height))
                if (now != null) {
                    val x = floor(((now - from) / span).coerceIn(0f, 1f) * (size.width - cell * 3) / cell) * cell
                    drawRect(Color(0xFF12161C), Offset(x - cell, y - cell), Size(cell * 5, height + cell * 2))
                    drawRect(Color.White, Offset(x, y), Size(cell * 3, height))
                }
            }
        }
        Text(text = units.temp(range?.second), style = style, maxLines = 1, modifier = Modifier.width(44.dp))
    }
}
