package com.sparkweather.app.detail

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.shaders.PixelLiquidGlassToggle

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        style = SheetText.heading,
        modifier = Modifier.padding(start = HeadingInset, end = SheetMargin, top = 28.dp, bottom = 12.dp)
    )
}

/** The name of a chart and a grey line about it, which give way to a [reading] under the finger. */
@Composable
internal fun ChartTitle(text: String, subtitle: String, reading: (@Composable () -> Unit)?) {
    Box(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Column(
            Modifier
                .padding(start = SheetMargin + 4.dp, end = SheetMargin, top = 12.dp, bottom = 12.dp)
                .visibleWhen { reading == null }
        ) {
            Text(text = text, style = SheetText.heading.copy(fontSize = 19.sp, lineHeight = 24.sp))
            Text(text = subtitle, style = SheetText.subtitle)
        }
        if (reading != null) Box(Modifier.matchParentSize()) { reading() }
    }
}

@Composable
internal fun DetailCard(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    margin: Dp = SheetMargin,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = margin)
            .pixelBackground(DetailColors.Card, 18.dp)
            .padding(padding),
        content = content
    )
}

@Composable
internal fun TextSection(title: String, text: String) {
    SectionTitle(title)
    DetailCard {
        Text(text = withSmallPeriods(text), style = SheetText.body.copy(color = PixelWeatherPalette.TextPrimary))
    }
}

@Composable
internal fun Footnote(text: String) {
    Text(
        text = text,
        style = SheetText.note,
        modifier = Modifier.padding(start = SheetMargin + 5.dp, end = SheetMargin + 8.dp, top = 10.dp)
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
internal fun PixelDot(color: Color, size: Dp = 10.dp) {
    Spacer(modifier = Modifier.size(size).pixelBackground(color, size / 2))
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
        Text(text = label, style = SheetText.row, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        Text(text = value, style = SheetText.row.copy(color = valueColor))
    }
}

/** Two or more exclusive choices in a capsule, with a glass lens to drag between them. */
@Composable
internal fun SegmentedToggle(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val tintAmount = LocalGlassTint.current
    PixelLiquidGlassToggle(
        selectedIndex = selected,
        onSelect = onSelect,
        itemCount = options.size,
        pixelSizePx = LocalPixelCell.current,
        tintAmount = tintAmount,
        trackTint = ToggleTrack.copy(alpha = 0.4f + 0.6f * tintAmount),
        modifier = modifier.fillMaxWidth().padding(horizontal = SheetMargin)
    ) { index ->
        Text(
            text = options[index],
            style = PixelTheme.typography.caption.copy(color = PixelWeatherPalette.TextPrimary),
            maxLines = 1
        )
    }
}

/** Brings the frosted track close to the colour of the cards around it. */
private val ToggleTrack = Color(0xFF3A3D45)

/**
 * Text whose characters roll over individually when they change. A small unit after them stays still:
 * it moves to another place when the number loses a digit, and would leave the line on the way.
 */
@Composable
internal fun RollingText(text: AnnotatedString, style: TextStyle, modifier: Modifier = Modifier) {
    val unitAt = text.spanStyles.minOfOrNull { it.start } ?: text.length
    Row(modifier = modifier) {
        repeat(unitAt) { index ->
            key(index) {
                AnimatedContent(
                    targetState = text.subSequence(index, index + 1),
                    modifier = Modifier.alignByBaseline(),
                    transitionSpec = {
                        val up = targetState.text > initialState.text
                        slideInVertically(tween(90)) { if (up) it else -it } togetherWith
                            slideOutVertically(tween(90)) { if (up) -it else it } using
                            SizeTransform(clip = true) { _, _ -> tween(0) }
                    },
                    label = "digit"
                ) { Text(text = it, style = style, softWrap = false) }
            }
        }
        if (unitAt < text.length) {
            Text(
                text = text.subSequence(unitAt, text.length),
                style = style,
                softWrap = false,
                modifier = Modifier.alignByBaseline()
            )
        }
    }
}

/** A row in the Options card that opens a picker next to itself. */
@Composable
internal fun OptionRow(menus: MenuHost, label: String, value: String, menu: () -> MenuSpec) {
    val trigger = rememberMenuTrigger(menus, menu = menu)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .opensMenu(trigger)
            .clickable(interactionSource = null, indication = null, role = Role.Button) { trigger.open() }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = SheetText.row, modifier = Modifier.weight(1f))
        // Only the value turns into the menu; what it is the value of stays readable beside it
        Row(Modifier.turnsIntoMenu(trigger), verticalAlignment = Alignment.CenterVertically) {
            Text(text = value, style = SheetText.row.copy(color = DetailColors.Muted))
            Spacer(Modifier.width(7.dp))
            PixelTinyIcon(type = "updown", tint = DetailColors.Muted, modifier = Modifier.size(14.dp))
        }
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
