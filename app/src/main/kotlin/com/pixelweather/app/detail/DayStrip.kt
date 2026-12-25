package com.pixelweather.app.detail

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.pixelweather.core.designsystem.PixelTheme
import com.pixelweather.core.designsystem.PixelWeatherPalette
import com.pixelweather.core.model.DetailDay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

private const val VISIBLE_DAYS = 7

/** Yesterday and the forecast days, seven at a time, with the selected one ringed. */
@Composable
internal fun DayStrip(days: List<DetailDay>, selected: Int, onSelect: (Int) -> Unit) {
    val scroll: ScrollState = rememberScrollState()
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val itemWidth = maxWidth / VISIBLE_DAYS
        val itemPx = with(density) { itemWidth.toPx() }
        // Keep the selection on screen, without moving the strip while it already is
        LaunchedEffect(selected, itemPx) {
            val left = selected * itemPx
            val viewport = itemPx * VISIBLE_DAYS
            if (left < scroll.value - 1f) {
                scroll.animateScrollTo(left.roundToInt())
            } else if (left + itemPx > scroll.value + viewport + 1f) {
                scroll.animateScrollTo((left + itemPx - viewport).roundToInt())
            }
        }
        Row(modifier = Modifier.horizontalScroll(scroll)) {
            days.forEachIndexed { index, day ->
                DayCell(day, index == selected, Modifier.width(itemWidth)) { onSelect(index) }
            }
        }
    }
}

@Composable
private fun DayCell(day: DetailDay, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val date = runCatching { LocalDate.parse(day.date) }.getOrNull()
    val isToday = day.dayOffset == 0
    val past = day.dayOffset < 0
    Column(
        modifier = modifier.clickable(interactionSource = null, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = date?.dayOfWeek?.getDisplayName(TextStyle.NARROW, Locale.US) ?: "",
            style = PixelTheme.typography.caption.copy(color = PixelWeatherPalette.TextPrimary)
        )
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(pixelRounded(18.dp))
                .background(
                    when {
                        !selected -> Color.Transparent
                        isToday -> DetailColors.Accent
                        else -> Color(0xFFF4F8FF)
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = date?.dayOfMonth?.toString() ?: NO_VALUE,
                style = PixelTheme.typography.metricValue.copy(
                    color = when {
                        selected -> Color(0xFF12161C)
                        isToday -> DetailColors.Accent
                        past -> DetailColors.Faint
                        else -> PixelWeatherPalette.TextPrimary
                    }
                ),
                maxLines = 1
            )
        }
    }
}

internal fun fullDate(isoDate: String): String = runCatching {
    LocalDate.parse(isoDate).format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.US))
}.getOrDefault(isoDate)
