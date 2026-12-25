package com.sunsetweather.app.detail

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelWeatherPalette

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
        Text(text = sentence, style = SheetText.body.copy(color = PixelWeatherPalette.TextPrimary))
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
    val style = SheetText.note
    Row(verticalAlignment = Alignment.CenterVertically) {
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            // Even a zero keeps room for its label
            val width = maxWidth * (0.34f + 0.66f * fraction.coerceIn(0f, 1f))
            Box(
                modifier = Modifier
                    .width(width)
                    .height(24.dp)
                    .pixelBackground(fill, 6.dp),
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
            style = SheetText.row,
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
        Text(text = sentence, style = SheetText.body.copy(color = PixelWeatherPalette.TextPrimary))
        Spacer(Modifier.height(12.dp))
        PixelDivider()
        Spacer(Modifier.height(4.dp))
        val low = listOfNotNull(today?.first, yesterday?.first, now).minOrNull() ?: 0f
        val high = listOfNotNull(today?.second, yesterday?.second, now).maxOrNull() ?: 1f
        RangeRow("Today", today, low, high, units, now)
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
    labelWidth: Dp = 92.dp,
    height: Dp = 40.dp
) {
    val style = SheetText.row
    Row(
        modifier = Modifier.fillMaxWidth().height(height),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = style, maxLines = 1, modifier = Modifier.width(labelWidth))
        Text(
            text = units.temp(range?.first),
            style = style.copy(color = DetailColors.Muted),
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(44.dp)
        )
        RowBar(Modifier.weight(1f)) {
            if (range != null) {
                val span = (to - from).coerceAtLeast(0.001f)
                span((range.first - from) / span, (range.second - from) / span, color)
                if (now != null) mark((now - from) / span)
            }
        }
        Text(
            text = units.temp(range?.second),
            style = style,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.width(44.dp)
        )
    }
}
