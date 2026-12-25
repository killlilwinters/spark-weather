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
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.model.WeatherCondition
import com.sunsetweather.core.model.WeatherSceneState
import com.sunsetweather.core.model.WeatherSnapshot
import com.sunsetweather.core.model.formatTemp
import com.sunsetweather.core.shaders.CardPinLine
import com.sunsetweather.core.shaders.LocalGlassBackdrop
import com.sunsetweather.core.shaders.PixelQuantizedBox
import kotlin.math.abs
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

/** Room above and below each part of the hero, so that quantising it clips no glyph or shadow. */
private val HeroPadding = 4.dp

/**
 * Where the hero rests. The sky is given a little more than half of the window, as on the iPhone:
 * the city sits about a quarter of the way down and the first card starts just past the middle.
 * All lengths are in the same unit, measured from the top of the window.
 */
internal object HeroGeometry {
    const val CardTop = 0.55f
    const val TitleCenter = 0.24f

    // The sun or moon the sky shader draws, as fractions of the window height
    private const val DiscHigh = 0.185f
    private const val DiscLow = 0.32f
    private const val DiscRadius = 0.056f

    class Place(val heroTop: Float, val cardTop: Float)

    /**
     * [titleCenter], [titleTop] (where the city's glyphs start) and [temperatureBottom] are offsets
     * from the top of the hero. [minTop] is as high as the hero may go and [minGap] the least room
     * above the first card. [clearance] is kept between text and the disc.
     *
     * The disc never moves; the text does. A high disc is passed under: the city starts below it. A
     * low one, at sunrise and sunset, sits where the figures would, so the hero rises until the
     * city and the temperature are above it.
     */
    fun place(
        window: Float,
        heroHeight: Float,
        titleCenter: Float,
        titleTop: Float,
        temperatureBottom: Float,
        minTop: Float,
        minGap: Float,
        clearance: Float,
        sunSitsLow: Boolean
    ): Place {
        val asOnIphone = window * TitleCenter - titleCenter
        val clearOfDisc = if (sunSitsLow) {
            minOf(asOnIphone, window * (DiscLow - DiscRadius) - clearance - temperatureBottom)
        } else {
            maxOf(asOnIphone, window * (DiscHigh + DiscRadius) + clearance - titleTop)
        }
        val cardTop = window * CardTop
        // In a short window, or with large text, the hero moves up before the card moves down
        val heroTop = maxOf(minTop, minOf(clearOfDisc, cardTop - minGap - heroHeight))
        return Place(heroTop, maxOf(cardTop, heroTop + heroHeight + minGap))
    }

    /**
     * The text scale for the hero: the user's [fontScale], unless the hero would then not fit in
     * [room] and would push the first card off the screen. [textPerScale] is its text's height at
     * a scale of 1, and [fixed] the rest of its height.
     */
    fun fontScale(fontScale: Float, textPerScale: Float, fixed: Float, room: Float): Float {
        if (textPerScale <= 0f) return fontScale
        return minOf(fontScale, maxOf(MinFontScale, (room - fixed) / textPerScale))
    }

    private const val MinFontScale = 0.6f
}

/**
 * Whether the sky draws its sun or moon low, behind where the hero's figures go. Follows the disc's
 * position in the sky shader.
 */
internal fun sunSitsLow(scene: WeatherSceneState): Boolean {
    val condition = scene.condition
    val storm = ((if (condition.isStorm) 0.95f else 0f) +
        scene.precipIntensity * 0.72f * scene.cloudCover * (if (condition.isSnow) 0f else 1f)).coerceIn(0f, 1f)
    val hidden = scene.cloudCover >= 0.62f || scene.precipIntensity >= 0.12f || storm >= 0.35f || condition.isSnow
    if (hidden) return false
    val sunset = (1f - smoothstep(10f, 26f, abs(scene.solarElevationDeg - 4f))) *
        (1f - smoothstep(0.55f, 0.85f, scene.cloudCover))
    // By day, away from the horizon, the disc stays high
    val highByDay = scene.solarElevationDeg > 0f && !condition.isFog && sunset < 0.4f && storm < 0.5f
    return !highByDay && sunset >= 0.4f
}

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** What the hero needs to know about the screen it sits on. */
internal class HeaderPlacement(
    val windowHeightPx: Int,
    /** Where the scrolling column starts its content, which is as high as the hero may go. */
    val columnTop: Dp,
    /** Top of the title once pinned. */
    val pinnedTop: Dp,
    /** What the dock and the navigation bar cover at the foot of the window. */
    val bottomCover: Dp,
    val sunSitsLow: Boolean
)

/** Heights of the hero's parts. Written during layout, read while drawing. */
private class HeaderHeights {
    var title by mutableIntStateOf(0)
    var temperature by mutableIntStateOf(0)
    var condition by mutableIntStateOf(0)
    var details by mutableIntStateOf(0)
    var compact by mutableIntStateOf(0)

    // Where the hero and the first card rest, set while the header is measured
    var restTop by mutableIntStateOf(0)
    var cardTop by mutableIntStateOf(0)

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
    val columnTopPx = with(density) { placement.columnTop.toPx() }.roundToInt()
    val pinnedTopPx = with(density) { placement.pinnedTop.toPx() }.roundToInt()
    val lineGapPx = with(density) { 6.dp.toPx() }
    val minGapPx = with(density) { MinCardGap.toPx() }

    // The hero's text, which large font settings must not let grow past the window
    val titleLines = typo.kicker.lineHeight.value + typo.cityTitle.lineHeight.value
    val figureLines = typo.heroTemp.lineHeight.value + typo.heroCondition.lineHeight.value +
        2 * typo.heroMeta.lineHeight.value
    val fontScale = with(density) {
        HeroGeometry.fontScale(
            fontScale = density.fontScale,
            textPerScale = (titleLines + figureLines) * density.density,
            fixed = 4.dp.toPx(),
            room = placement.windowHeightPx - placement.bottomCover.toPx() - columnTopPx - minGapPx
        )
    }

    fun pinLinePx(): Float = pinnedTopPx + heights.title + heights.compact + lineGapPx
    fun updatePinLine() {
        pinLine.linePx = floor(pinLinePx() / cell) * cell
    }

    /** Scroll offset at which the first card reaches the pin line. */
    fun collapseDistance(): Float = heights.cardTop - pinLinePx()

    fun shift(): Float = HeaderCollapse.titleShift(
        scroll = scrollState.value.toFloat(),
        distance = collapseDistance(),
        travel = (heights.restTop - pinnedTopPx).toFloat(),
        cell = cell
    )

    /** Room between the card's top edge and the bottom of a part [bottom] px down the hero. */
    fun gapBelow(bottom: Int): Float = heights.cardTop - heights.restTop - scrollState.value - (bottom - shift())

    fun Modifier.follows(alpha: () -> Float = { 1f }) = graphicsLayer {
        translationY = scrollState.value - shift()
        this.alpha = alpha()
    }

    val detailFade = with(density) { 18.dp.toPx() }
    val temperatureFade = with(density) { 36.dp.toPx() }
    val compactFade = with(density) { 24.dp.toPx() }

    // Takes all the room down to the first card, and sets the hero in it
    val placing = Modifier.fillMaxWidth().layout { measurable, constraints ->
        val hero = measurable.measure(constraints.copy(minHeight = 0))
        val scaled = Density(density.density, fontScale)
        fun TextStyle.line() = with(scaled) { lineHeight.toPx() }
        val cityTop = typo.kicker.line() + 2.dp.toPx()
        val cityLine = typo.cityTitle.line()
        val place = HeroGeometry.place(
            window = placement.windowHeightPx.toFloat(),
            heroHeight = hero.height.toFloat(),
            titleCenter = cityTop + cityLine / 2,
            // Capitals and ascenders start a little way into the line
            titleTop = cityTop + cityLine * 0.18f,
            temperatureBottom = cityTop + cityLine + typo.heroTemp.line(),
            minTop = columnTopPx + HeroPadding.toPx(),
            minGap = minGapPx,
            clearance = 4.dp.toPx(),
            sunSitsLow = placement.sunSitsLow
        )
        heights.restTop = place.heroTop.roundToInt()
        heights.cardTop = place.cardTop.roundToInt()
        layout(hero.width, heights.cardTop - columnTopPx) { hero.place(0, heights.restTop - columnTopPx) }
    }

    // The title is what stays on screen, so it speaks for the whole hero and the rest is silent
    Box(modifier = placing) {
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
            Box(contentAlignment = Alignment.TopCenter, modifier = Modifier.fillMaxWidth()) {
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
    }
}

/** The least room between the hero and the first card. */
private val MinCardGap = 18.dp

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
