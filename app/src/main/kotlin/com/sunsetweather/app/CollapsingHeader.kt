package com.sunsetweather.app

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.model.WeatherCondition
import com.sunsetweather.core.model.WeatherSnapshot
import com.sunsetweather.core.model.formatTemp
import com.sunsetweather.core.shaders.CardPinLine
import com.sunsetweather.core.shaders.LocalGlassBackdrop
import com.sunsetweather.core.shaders.PixelQuantizedBox
import kotlin.math.floor
import kotlin.math.roundToInt

/** How the hero turns into the pinned header as the page scrolls. All values are px. */
internal object HeaderCollapse {
    /**
     * How far the title has risen. It moves up by [travel] while the first card covers [distance]
     * on its way to the pin line, and stays there. Whole pixel cells, so the text never shimmers.
     */
    fun titleShift(scroll: Float, distance: Float, travel: Float, cell: Float): Float {
        if (distance <= 0f || cell <= 0f) return 0f
        val progress = (scroll / distance).coerceIn(0f, 1f)
        return floor(progress * travel / cell) * cell
    }

    /** Opacity of something that is gone once [gap], the room left above the card, has closed. */
    fun fade(gap: Float, span: Float): Float = if (span <= 0f) {
        if (gap > 0f) 1f else 0f
    } else {
        (gap / span).coerceIn(0f, 1f)
    }
}

/** Room above and below the hero, so that quantising it clips no glyph or shadow. */
internal val HeroPadding = 4.dp

/** Where the header sits, measured from the top of the screen. */
internal class HeaderPlacement(
    /** Top of the hero at rest. */
    val restTop: Dp,
    /** Top of the title once pinned. */
    val pinnedTop: Dp,
    /** Room between the hero and the first card. */
    val cardGap: Dp
)

/** Heights of the hero's parts. Written during layout, read while drawing. */
private class HeaderHeights {
    var title by mutableIntStateOf(0)
    var temperature by mutableIntStateOf(0)
    var condition by mutableIntStateOf(0)
    var details by mutableIntStateOf(0)
    var compact by mutableIntStateOf(0)

    val hero: Int get() = title + temperature + condition + details
}

/**
 * The hero at the top of a city's page. It is the first item of the scrolling column, and each part
 * moves back against the scroll, so the title stays pinned while the figures under it fade out as
 * the first card reaches them, and one short line takes their place. Everything follows
 * [scrollState] in layer blocks only: scrolling recomposes nothing.
 *
 * [pinLine] is told where the pinned header ends, which is where the cards stop.
 */
@Composable
internal fun CollapsingWeatherHeader(
    snapshot: WeatherSnapshot,
    demoOverride: WeatherCondition?,
    useFahrenheit: Boolean,
    scrollState: ScrollState,
    pinLine: CardPinLine,
    placement: HeaderPlacement
) {
    val typo = PixelTheme.typography
    val density = LocalDensity.current
    val cell = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val shadow = Shadow(
        color = PixelWeatherPalette.TextShadow,
        offset = Offset(0f, 3f),
        blurRadius = 2f
    )
    val tempC = demoOverride?.defaultTempC ?: snapshot.current.tempC
    val feelsC = demoOverride?.feelsLikeC ?: snapshot.current.feelsLikeC
    val highC = demoOverride?.highC ?: snapshot.current.highC
    val lowC = demoOverride?.lowC ?: snapshot.current.lowC
    val condLabel = demoOverride?.displayName ?: snapshot.current.conditionLabel
    val temperature = formatTemp(tempC, useFahrenheit)
    val label = if (snapshot.location.isCurrentLocation) "MY LOCATION" else snapshot.location.country.uppercase()
    val spoken = "${if (snapshot.location.isCurrentLocation) "My location" else snapshot.location.country}, " +
        "${snapshot.location.name}. ${spokenTemp(temperature)}, $condLabel. " +
        "Feels like ${spokenTemp(formatTemp(feelsC, useFahrenheit))}. " +
        "High ${spokenTemp(formatTemp(highC, useFahrenheit))}, low ${spokenTemp(formatTemp(lowC, useFahrenheit))}."

    val heights = remember { HeaderHeights() }
    val restTopPx = with(density) { placement.restTop.toPx() }.roundToInt()
    val pinnedTopPx = with(density) { placement.pinnedTop.toPx() }.roundToInt()
    val cardGapPx = with(density) { placement.cardGap.toPx() }.roundToInt()
    val lineGapPx = with(density) { 6.dp.toPx() }
    val travel = (restTopPx - pinnedTopPx).toFloat()

    fun pinLinePx(): Float = pinnedTopPx + heights.title + heights.compact + lineGapPx
    fun updatePinLine() {
        pinLine.linePx = floor(pinLinePx() / cell) * cell
    }

    /** Scroll offset at which the first card reaches the pin line. */
    fun collapseDistance(): Float = restTopPx + heights.hero + cardGapPx - pinLinePx()

    fun shift(): Float = HeaderCollapse.titleShift(scrollState.value.toFloat(), collapseDistance(), travel, cell)

    /** Room between the card's top edge and the bottom of a part [bottom] px down the hero. */
    fun gapBelow(bottom: Int): Float = heights.hero + cardGapPx - scrollState.value - (bottom - shift())

    fun Modifier.follows(alpha: () -> Float = { 1f }) = graphicsLayer {
        translationY = scrollState.value - shift()
        this.alpha = alpha()
    }

    val detailFade = with(density) { 18.dp.toPx() }
    val temperatureFade = with(density) { 36.dp.toPx() }
    val compactFade = with(density) { 24.dp.toPx() }

    // The title is what stays on screen, so it speaks for the whole hero and the rest is silent
    Box(contentAlignment = Alignment.TopCenter, modifier = Modifier.fillMaxWidth().padding(vertical = HeroPadding)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            QuantizedPart(
                onHeight = {
                    heights.title = it
                    updatePinLine()
                },
                modifier = Modifier
                    .follows()
                    .clearAndSetSemantics {
                        heading()
                        contentDescription = spoken
                    }
            ) {
                Text(text = label, style = typo.kicker.copy(shadow = shadow), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(modifier = Modifier.height(2.dp))
                CityName(snapshot.location.name, typo.cityTitle.copy(shadow = shadow))
            }
            QuantizedPart(
                onHeight = { heights.temperature = it },
                modifier = Modifier
                    .follows { HeaderCollapse.fade(gapBelow(heights.title + heights.temperature), temperatureFade) }
                    .clearAndSetSemantics { }
            ) {
                Text(
                    text = temperature,
                    style = typo.heroTemp.copy(shadow = shadow),
                    modifier = Modifier.padding(start = 18.dp)
                )
            }
            // Its own part, so the temperature stays until the card reaches the temperature itself
            QuantizedPart(
                onHeight = { heights.condition = it },
                modifier = Modifier
                    .follows {
                        val bottom = heights.title + heights.temperature + heights.condition
                        HeaderCollapse.fade(gapBelow(bottom), detailFade)
                    }
                    .clearAndSetSemantics { }
            ) {
                Text(text = condLabel, style = typo.heroCondition.copy(shadow = shadow))
            }
            QuantizedPart(
                onHeight = { heights.details = it },
                modifier = Modifier
                    .follows { HeaderCollapse.fade(gapBelow(heights.hero), detailFade) }
                    .clearAndSetSemantics { }
            ) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Feels Like: ${formatTemp(feelsC, useFahrenheit)}",
                    style = typo.heroMeta.copy(shadow = shadow)
                )
                Text(
                    text = "H:${formatTemp(highC, useFahrenheit)}  L:${formatTemp(lowC, useFahrenheit)}",
                    style = typo.heroMeta.copy(shadow = shadow)
                )
            }
        }
        // Takes the temperature's place under the title once that has faded out
        QuantizedPart(
            onHeight = {
                heights.compact = it
                updatePinLine()
            },
            modifier = Modifier
                .graphicsLayer {
                    translationY = heights.title + scrollState.value - shift()
                    // Starts as the card passes the temperature's last line, never over it
                    alpha = HeaderCollapse.fade(-gapBelow(heights.title + heights.temperature), compactFade)
                }
                .clearAndSetSemantics { }
        ) {
            Text(
                text = "$temperature | $condLabel",
                style = typo.heroMeta.copy(
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Medium,
                    color = PixelWeatherPalette.TextSecondary,
                    shadow = shadow
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * One part of the hero, quantised to the pixel grid on its own layer so it can move and fade.
 * [onHeight] reports the height of the content, which is also the room the part takes.
 */
@Composable
private fun QuantizedPart(onHeight: (Int) -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().bleed(HeroPadding).then(modifier)) {
        PixelQuantizedBox(modifier = Modifier.fillMaxWidth()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = HeroPadding)
                    .onSizeChanged { onHeight(it.height) }
            ) {
                content()
            }
        }
    }
}

/** Lets a node draw [room] above and below the space it takes in its parent. */
private fun Modifier.bleed(room: Dp): Modifier = layout { measurable, constraints ->
    val px = room.roundToPx()
    val placeable = measurable.measure(constraints)
    layout(placeable.width, (placeable.height - 2 * px).coerceAtLeast(0)) { placeable.place(0, -px) }
}

/** One line. A name too long for the display size is set smaller, and only then cut short. */
@Composable
private fun CityName(name: String, style: TextStyle) {
    var isLong by remember(name, style.fontFamily) { mutableStateOf(false) }
    Text(
        text = name,
        // The line height stays, so every city's header is the same height
        style = if (isLong) style.copy(fontSize = 25.sp) else style,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!isLong && it.isLineEllipsized(0)) isLong = true }
    )
}

/** "-3°" as a screen reader should say it. */
internal fun spokenTemp(temperature: String): String =
    temperature.replace("-", "minus ").replace("−", "minus ").replace("°", " degrees")
