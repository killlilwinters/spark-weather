package com.sparkweather.app.detail

import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.core.designsystem.PixelWeatherPalette

/** "Daily Comparison": the sentence, then today's and yesterday's figures as two bars. */
@Composable
internal fun ComparisonSection(
    sentence: String,
    today: Float?,
    yesterday: Float?,
    format: (Float?) -> String
) {
    ComparisonCard(sentence) {
        val style = SheetText.row
        val measurer = rememberTextMeasurer()
        val figures = listOf(format(today), format(yesterday))
        // Figures that read the same get bars of the same length
        val before = if (figures[0] == figures[1]) today else yesterday
        val top = maxOf(today ?: 0f, before ?: 0f).coerceAtLeast(0.001f)
        // The longest bar leaves room for its own figure, so a figure always follows its bar
        val room = with(LocalDensity.current) {
            remember(figures, style) { figures.maxOf { measurer.measure(it, style, maxLines = 1).size.width } }.toDp()
        } + 6.dp
        Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(vertical = 16.dp)) {
            ComparisonBar(stringResource(R.string.today_short), (today ?: 0f) / top, figures[0], room, Color.White, DetailColors.Sheet)
            ComparisonBar(
                stringResource(R.string.yesterday), (before ?: 0f) / top, figures[1], room, DetailColors.CardRaised,
                PixelWeatherPalette.TextPrimary
            )
        }
    }
}

/** The sentence over a rule across the whole card, and the figures under it. */
@Composable
private fun ComparisonCard(sentence: String, figures: @Composable ColumnScope.() -> Unit) {
    SectionTitle(stringResource(R.string.detail_section_daily_comparison))
    DetailCard(padding = 0.dp) {
        Text(
            text = sentence,
            style = SheetText.body.copy(color = PixelWeatherPalette.TextPrimary),
            modifier = Modifier.padding(16.dp)
        )
        PixelDivider()
        Column(Modifier.padding(horizontal = 16.dp), content = figures)
    }
}

@Composable
private fun ComparisonBar(label: String, fraction: Float, value: String, room: Dp, fill: Color, textColor: Color) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Even a zero keeps room for its label
        val width = ((maxWidth - room) * fraction.coerceIn(0f, 1f)).coerceAtLeast(84.dp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.width(width).height(27.dp).pixelBackground(fill, 5.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    text = label,
                    style = SheetText.note.copy(color = textColor),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 7.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(text = value, style = SheetText.row, maxLines = 1, softWrap = false)
        }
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
    ComparisonCard(sentence) {
        val low = listOfNotNull(today?.first, yesterday?.first, now).minOrNull() ?: 0f
        val high = listOfNotNull(today?.second, yesterday?.second, now).maxOrNull() ?: 1f
        Column(Modifier.padding(vertical = 8.dp)) {
            RangeRow(stringResource(R.string.today_short), today, low, high, units, now)
            RangeRow(stringResource(R.string.yesterday), yesterday, low, high, units, null)
        }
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
    labelWidth: Dp = 92.dp,
    height: Dp = 42.dp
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
                val (start, end) = spanColors(range.first, range.second)
                span((range.first - from) / span, (range.second - from) / span, start, end)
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

/** A bar takes the colour of its middle temperature, leaning a little towards either end. */
internal fun spanColors(lowC: Float, highC: Float): Pair<Color, Color> {
    val middle = (lowC + highC) / 2f
    val lean = (highC - lowC) / 8f
    return Color(temperatureColor(middle - lean)) to Color(temperatureColor(middle + lean))
}
