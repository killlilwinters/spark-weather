package com.sparkweather.app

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
import androidx.compose.ui.res.stringResource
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
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSnapshot
import com.sparkweather.core.model.formatTemp
import com.sparkweather.core.shaders.CardPinLine
import com.sparkweather.core.shaders.FinePixels
import com.sparkweather.core.shaders.LocalGlassBackdrop
import com.sparkweather.core.shaders.PixelQuantizedBox
import com.sparkweather.core.shaders.cellUpTo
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

internal object HeaderText {
    /** From this difference on it matters more how it feels than what the sky does. */
    private const val FELT_DIFFERENCE_C = 3

    const val NO_TEMPERATURE = "--°"

    /** The line under the big temperature: how it feels when that is well off, else the condition. */
    fun second(tempC: Int?, feelsC: Int?, condition: String, useFahrenheit: Boolean, strings: AppStrings): String =
        if (tempC != null && feelsC != null && abs(tempC - feelsC) >= FELT_DIFFERENCE_C) {
            strings.get(R.string.header_feels_like, formatTemp(feelsC, useFahrenheit))
        } else {
            condition
        }

    /** A figure that is not known shows as dashes. */
    fun temperature(tempC: Int?, useFahrenheit: Boolean): String =
        tempC?.let { formatTemp(it, useFahrenheit) } ?: NO_TEMPERATURE
}

/** Room above and below each part of the hero, so that quantising it clips no glyph or shadow. */
private val HeroPadding = 4.dp

/**
 * Where the hero rests: the sky is given a little more than half of the window, as on the iPhone,
 * and the hero sits in the middle of it. All lengths are in the same unit, from the window's top.
 */
internal object HeroGeometry {
    const val CardTop = 0.55f

    class Place(val heroTop: Float, val cardTop: Float)

    /**
     * Centres the hero between [skyTop], the foot of the status bar, and the first card. [minTop]
     * is as high as the hero may go and [minGap] the least room above the card.
     */
    fun place(window: Float, heroHeight: Float, skyTop: Float, minTop: Float, minGap: Float): Place {
        val cardTop = window * CardTop
        val centred = skyTop + (cardTop - skyTop - heroHeight) / 2
        // In a short window, or with large text, the hero moves up before the card moves down
        val heroTop = maxOf(minTop, centred)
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

/** What the hero needs to know about the screen it sits on. */
internal class HeaderPlacement(
    val windowHeightPx: Int,
    /** Where the scrolling column starts its content, which is as high as the hero may go. */
    val columnTop: Dp,
    /** Top of the title once pinned. */
    val pinnedTop: Dp,
    /** What the dock and the navigation bar cover at the foot of the window. */
    val bottomCover: Dp,
    /** Foot of the status bar, where the open sky starts. */
    val skyTop: Dp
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
    var roomBelow by mutableIntStateOf(0)

    val hero: Int get() = title + temperature + condition + details
}

/**
 * The hero at the top of a city's page. It is the first item of the scrolling column, and each part
 * moves back against the scroll, so the title stays pinned while the figures under it fade out as
 * the first card reaches them, and one short line takes their place. Everything follows
 * [scrollState] in layer blocks only: scrolling recomposes nothing.
 *
 * [missing] says why there are no figures yet; "--" stands in for them.
 *
 * [pinLine] is told where the pinned header ends, which is where the cards stop.
 */
@Composable
internal fun CollapsingWeatherHeader(
    snapshot: WeatherSnapshot,
    demoOverride: WeatherCondition?,
    missing: String?,
    showLandmark: Boolean,
    pageAlpha: () -> Float,
    useFahrenheit: Boolean,
    scrollState: ScrollState,
    pinLine: CardPinLine,
    placement: HeaderPlacement
) {
    val typo = PixelTheme.typography
    val strings = rememberAppStrings()
    val density = LocalDensity.current
    val cell = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    // The small line above the city's name needs finer pixels than the name
    val splitsTitle = density.cellUpTo(cell, FinePixels.SmallText) < cell
    val shadow = Shadow(
        color = PixelWeatherPalette.TextShadow,
        offset = Offset(0f, 3f),
        blurRadius = 2f
    )
    val tempC = demoOverride?.defaultTempC ?: snapshot.current.tempC
    val feelsC = demoOverride?.feelsLikeC ?: snapshot.current.feelsLikeC
    val highC = demoOverride?.highC ?: snapshot.current.highC
    val lowC = demoOverride?.lowC ?: snapshot.current.lowC
    val condLabel = demoOverride?.let { stringResource(it.stringRes()) }
        ?: strings.displayCondition(snapshot.current.conditionLabel)
    val temperature = HeaderText.temperature(tempC.takeIf { missing == null }, useFahrenheit)
    val underLine = missing ?: HeaderText.second(tempC, feelsC, condLabel, useFahrenheit, strings)
    val high = HeaderText.temperature(highC.takeIf { missing == null }, useFahrenheit)
    val low = HeaderText.temperature(lowC.takeIf { missing == null }, useFahrenheit)
    val range = stringResource(R.string.header_high_low, high, low)
    val metaStyle = typo.heroMeta.copy(
        fontSize = 20.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Medium,
        color = PixelWeatherPalette.TextPrimary,
        shadow = shadow
    )
    val label = if (snapshot.location.isCurrentLocation) {
        stringResource(R.string.my_location_kicker)
    } else {
        snapshot.location.country.uppercase(strings.locale)
    }
    val cityName = strings.displayLocationName(snapshot.location)
    val spokenPlace = if (snapshot.location.isCurrentLocation) {
        stringResource(R.string.my_location)
    } else {
        snapshot.location.country
    }
    val spoken = when {
        missing != null -> stringResource(R.string.header_spoken_missing, spokenPlace, cityName, missing)
        feelsC != null -> stringResource(
            R.string.header_spoken_with_feels,
            spokenPlace,
            cityName,
            strings.spokenTemperature(temperature),
            condLabel,
            strings.spokenTemperature(formatTemp(feelsC, useFahrenheit)),
            strings.spokenTemperature(high),
            strings.spokenTemperature(low)
        )
        else -> stringResource(
            R.string.header_spoken_no_feels,
            spokenPlace,
            cityName,
            strings.spokenTemperature(temperature),
            condLabel,
            strings.spokenTemperature(high),
            strings.spokenTemperature(low)
        )
    }

    val heights = remember { HeaderHeights() }
    val columnTopPx = with(density) { placement.columnTop.toPx() }.roundToInt()
    val pinnedTopPx = with(density) { placement.pinnedTop.toPx() }.roundToInt()
    val lineGapPx = with(density) { 6.dp.toPx() }
    val minGapPx = with(density) { MinCardGap.toPx() }

    // The hero's text, which large font settings must not let grow past the window
    val titleLines = typo.kicker.lineHeight.value + typo.cityTitle.lineHeight.value
    val figureLines = typo.heroTemp.lineHeight.value + 2 * metaStyle.lineHeight.value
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
    val scenery = if (showLandmark) {
        cityLandmark(snapshot, demoOverride, cell, pageAlpha, { heights.roomBelow }, { scrollState.value - shift() })
    } else Modifier
    val placing = Modifier.fillMaxWidth().then(scenery).layout { measurable, constraints ->
        val hero = measurable.measure(constraints.copy(minHeight = 0))
        val place = HeroGeometry.place(
            window = placement.windowHeightPx.toFloat(),
            heroHeight = hero.height.toFloat(),
            skyTop = placement.skyTop.toPx(),
            minTop = columnTopPx + HeroPadding.toPx(),
            minGap = minGapPx
        )
        heights.restTop = place.heroTop.roundToInt()
        heights.cardTop = place.cardTop.roundToInt()
        heights.roomBelow = heights.cardTop - heights.restTop - hero.height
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
                        coarsest = if (splitsTitle) null else Dp.Infinity,
                        modifier = Modifier
                            .follows()
                            .clearAndSetSemantics {
                                heading()
                                contentDescription = spoken
                            }
                    ) {
                        val country = @Composable {
                            Text(text = label, style = typo.kicker.copy(shadow = shadow), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        val name = @Composable { CityName(cityName, typo.cityTitle.copy(shadow = shadow)) }
                        if (splitsTitle) {
                            QuantizedLine(FinePixels.SmallText, country)
                            Spacer(modifier = Modifier.height(2.dp))
                            QuantizedLine(Dp.Infinity, name)
                        } else {
                            country()
                            Spacer(modifier = Modifier.height(2.dp))
                            name()
                        }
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
                        coarsest = FinePixels.SmallText,
                        modifier = Modifier
                            .follows {
                                val bottom = heights.title + heights.temperature + heights.condition
                                HeaderCollapse.fade(gapBelow(bottom), detailFade)
                            }
                            .clearAndSetSemantics { }
                    ) {
                        Text(text = underLine, style = metaStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    QuantizedPart(
                        onHeight = { heights.details = it },
                        coarsest = FinePixels.SmallText,
                        modifier = Modifier
                            .follows { HeaderCollapse.fade(gapBelow(heights.hero), detailFade) }
                            .clearAndSetSemantics { }
                    ) {
                        Text(
                            text = range,
                            style = metaStyle
                        )
                    }
                }
                // Takes the temperature's place under the title once that has faded out
                QuantizedPart(
                    onHeight = {
                        heights.compact = it
                        updatePinLine()
                    },
                    coarsest = FinePixels.SmallText,
                    modifier = Modifier
                        .graphicsLayer {
                            translationY = heights.title + scrollState.value - shift()
                            // Starts as the card passes the temperature's last line, never over it
                            alpha = HeaderCollapse.fade(-gapBelow(heights.title + heights.temperature), compactFade)
                        }
                        .clearAndSetSemantics { }
                ) {
                    Text(
                        text = "$temperature | $underLine",
                        style = metaStyle.copy(lineHeight = 26.sp, color = PixelWeatherPalette.TextSecondary),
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
 * [onHeight] reports the height of the content, which is also the room the part takes. Its pixels
 * grow up to [coarsest]; null leaves quantising to the lines in it.
 */
@Composable
private fun QuantizedPart(
    onHeight: (Int) -> Unit,
    modifier: Modifier,
    coarsest: Dp? = Dp.Infinity,
    content: @Composable () -> Unit
) {
    Box(modifier = Modifier.fillMaxWidth().bleed(HeroPadding).then(modifier)) {
        val column = @Composable {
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
        if (coarsest == null) column() else PixelQuantizedBox(Modifier.fillMaxWidth(), coarsest) { column() }
    }
}

/** A line in a [QuantizedPart] with pixels of its own size. */
@Composable
private fun QuantizedLine(coarsest: Dp, content: @Composable () -> Unit) {
    PixelQuantizedBox(Modifier.fillMaxWidth().bleed(HeroPadding), coarsest) {
        Box(Modifier.fillMaxWidth().padding(vertical = HeroPadding), contentAlignment = Alignment.Center) { content() }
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
internal fun spokenTemp(temperature: String, strings: AppStrings): String =
    strings.spokenTemperature(temperature)
