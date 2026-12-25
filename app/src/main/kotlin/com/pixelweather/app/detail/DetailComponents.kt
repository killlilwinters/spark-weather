package com.pixelweather.app.detail

import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelweather.core.designsystem.PixelTheme
import com.pixelweather.core.designsystem.PixelTinyIcon
import com.pixelweather.core.designsystem.PixelWeatherPalette
import kotlin.math.roundToInt

@Composable
internal fun SectionTitle(text: String, subtitle: String? = null) {
    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 9.dp)) {
        Text(text = text, style = PixelTheme.typography.metricValueLarge)
        if (subtitle != null) {
            Text(text = subtitle, style = PixelTheme.typography.caption.copy(color = DetailColors.Muted))
        }
    }
}

@Composable
internal fun DetailCard(
    modifier: Modifier = Modifier,
    padding: androidx.compose.ui.unit.Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(pixelRounded(18.dp))
            .background(DetailColors.Card)
            .padding(padding),
        content = content
    )
}

@Composable
internal fun TextSection(title: String, text: String) {
    SectionTitle(title)
    DetailCard {
        Text(text = text, style = PixelTheme.typography.body.copy(color = PixelWeatherPalette.TextPrimary))
    }
}

@Composable
internal fun Footnote(text: String) {
    Text(
        text = text,
        style = PixelTheme.typography.caption.copy(color = DetailColors.Muted),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
    )
}

@Composable
internal fun PixelDivider() {
    val cell = LocalPixelCell.current
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(with(androidx.compose.ui.platform.LocalDensity.current) { cell.toDp() })
            .background(DetailColors.Divider)
    )
}

@Composable
internal fun PixelDot(color: Color, size: androidx.compose.ui.unit.Dp = 10.dp) {
    Spacer(modifier = Modifier.size(size).clip(pixelRounded(size / 2)).background(color))
}

/** Label on the left, value on the right, with the label wrapping if it has to. */
@Composable
internal fun ValueRow(
    label: String,
    value: String,
    dot: Color? = null,
    valueColor: Color = PixelWeatherPalette.TextPrimary
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dot != null) {
            PixelDot(dot)
            Spacer(Modifier.width(9.dp))
        }
        Text(text = label, style = PixelTheme.typography.metricValue, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        Text(text = value, style = PixelTheme.typography.metricValue.copy(color = valueColor))
    }
}

/** Two or more exclusive choices in a capsule, with the selection sliding between them. */
@Composable
internal fun SegmentedToggle(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val position by animateFloatAsState(
        targetValue = selected.toFloat(),
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 500f),
        label = "segment"
    )
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .height(36.dp)
            .clip(pixelRounded(18.dp))
            .background(DetailColors.Card)
            .padding(3.dp)
    ) {
        val segment = maxWidth / options.size
        Box(
            modifier = Modifier
                .offset { IntOffset((position * segment.toPx()).roundToInt(), 0) }
                .width(segment)
                .fillMaxHeight()
                .clip(pixelRounded(15.dp))
                .background(DetailColors.CardRaised)
        )
        Row {
            options.forEachIndexed { index, label ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(interactionSource = null, indication = null) { onSelect(index) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = PixelTheme.typography.caption.copy(color = PixelWeatherPalette.TextPrimary),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/** Text whose characters roll over individually when they change. */
@Composable
internal fun RollingText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    Row(modifier = modifier) {
        text.forEachIndexed { index, char ->
            key(index) {
                AnimatedContent(
                    targetState = char,
                    transitionSpec = {
                        val up = targetState > initialState
                        slideInVertically(tween(90)) { if (up) it else -it } togetherWith
                            slideOutVertically(tween(90)) { if (up) -it else it } using
                            SizeTransform(clip = true) { _, _ -> tween(0) }
                    },
                    label = "digit"
                ) { Text(text = it.toString(), style = style, softWrap = false) }
            }
        }
    }
}

/** A row in the Options card that opens a picker next to itself. */
@Composable
internal fun OptionRow(label: String, value: String, onClick: (Rect) -> Unit) {
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = Rect(it.positionInRoot(), it.size.toSize()) }
            .clickable(interactionSource = null, indication = null) { onClick(bounds) }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = PixelTheme.typography.metricValue, modifier = Modifier.weight(1f))
        Text(text = value, style = PixelTheme.typography.metricValue.copy(color = DetailColors.Muted))
        Spacer(Modifier.width(7.dp))
        PixelTinyIcon(type = "updown", tint = DetailColors.Muted, modifier = Modifier.size(14.dp))
    }
}

/** Draws nothing and takes no room while keeping the node, so showing it again costs no layout. */
internal fun Modifier.visibleWhen(visible: () -> Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { if (visible()) placeable.place(0, 0) }
}

internal val HeadlineStyle
    @Composable get() = PixelTheme.typography.metricValueLarge.copy(fontSize = 30.sp, lineHeight = 36.sp)

/** Open-Meteo's data is CC BY 4.0, which asks for this credit and link. */
@Composable
internal fun DataCredit() {
    val uri = LocalUriHandler.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .height(48.dp)
            // A phone without a browser has nothing to open the link with
            .clickable(interactionSource = null, indication = null) {
                runCatching { uri.openUri("https://open-meteo.com/") }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Weather data by Open-Meteo.com",
            style = PixelTheme.typography.caption.copy(color = DetailColors.Muted),
            textDecoration = TextDecoration.Underline
        )
    }
}
