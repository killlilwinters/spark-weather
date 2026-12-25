package com.sparkweather.core.shaders

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Arithmetic of a card passing under a pinned header. All values are px. */
object CardPinMath {
    /** How much of the card's top is above the line and so not drawn. */
    fun cut(cardTop: Float, cardHeight: Float, line: Float): Float = (line - cardTop).coerceIn(0f, cardHeight.coerceAtLeast(0f))

    /**
     * How far the card's own header has moved down inside it to stay below the line. It stops once
     * only [headerRegion] of the card is left, and leaves with the card from there.
     */
    fun headerShift(cut: Float, cardHeight: Float, headerRegion: Float): Float =
        cut.coerceAtMost((cardHeight - headerRegion).coerceAtLeast(0f))

    /** Fades the card once what is left of it is shorter than its header. */
    fun alpha(cut: Float, cardHeight: Float, headerRegion: Float): Float {
        val region = minOf(headerRegion, cardHeight)
        if (cut <= 0f || region <= 0f) return 1f
        return ((cardHeight - cut) / region).coerceIn(0f, 1f)
    }
}

/**
 * The line in a scrolling page under which cards may draw, so that none shows through the header
 * pinned above it. [linePx] is measured from the top of the scrolling viewport.
 */
@Stable
class CardPinLine(private val scrollPx: () -> Int) {
    var linePx by mutableFloatStateOf(0f)

    /** The scrolled content, set as it is placed. Cards measure themselves against it. */
    var content: LayoutCoordinates? = null

    val scroll: Int get() = scrollPx()
}

/** Set by a page with a pinned header; elsewhere cards are never cut. */
val LocalCardPinLine = staticCompositionLocalOf<CardPinLine?> { null }

/**
 * Where one card is against the [CardPinLine]. Its position is kept in content coordinates, which
 * scrolling does not change, so [cut] follows the scroll offset in the same frame. Read it only in
 * layer and draw lambdas.
 */
@Stable
class CardPinState internal constructor(private val line: CardPinLine?) {
    private var contentTop by mutableFloatStateOf(0f)
    private var heightPx by mutableFloatStateOf(0f)
    internal var headerHeightPx by mutableFloatStateOf(0f)

    /** The space above and below the header in the strip a card folds to, taken together. */
    internal var headerPadding by mutableStateOf(HeaderPadding)

    val cut: Float by derivedStateOf {
        if (line == null || heightPx <= 0f) 0f else CardPinMath.cut(contentTop - line.scroll, heightPx, line.linePx)
    }

    internal fun headerShift(padding: Float): Float =
        CardPinMath.headerShift(cut, heightPx, headerHeightPx + padding)

    internal fun alpha(padding: Float): Float = CardPinMath.alpha(cut, heightPx, headerHeightPx + padding)

    internal fun place(coordinates: LayoutCoordinates) {
        val content = line?.content?.takeIf { it.isAttached } ?: return
        contentTop = content.localPositionOf(coordinates, Offset.Zero).y
        heightPx = coordinates.size.height.toFloat()
    }
}

internal val LocalCardPin = staticCompositionLocalOf<CardPinState?> { null }

/** Whether the card this is in has begun to slide under the page's header. */
@Composable
fun rememberIsCardPinned(): State<Boolean> {
    val pin = LocalCardPin.current
    return remember(pin) { derivedStateOf { pin != null && pin.cut > 0f } }
}

private val HeaderPadding = 32.dp

/** A rounded rectangle whose top has been moved down to [top]. */
private data class CutShape(val top: Float, val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val bottom = size.height.coerceAtLeast(top)
        val r = with(density) { radius.toPx() }.coerceAtMost(minOf(size.width, bottom - top) / 2f)
        return Outline.Rounded(RoundRect(0f, top, size.width, bottom, CornerRadius(r)))
    }
}

/**
 * Rounds the element's corners and cuts it at the pin line. A rounded-rect outline, so it stays a
 * hardware clip, and touches above the line miss.
 */
internal fun Modifier.cutAtPinLine(pin: CardPinState, cornerRadius: Dp): Modifier {
    val whole = RoundedCornerShape(cornerRadius)
    return graphicsLayer {
        val cut = pin.cut
        shape = if (cut > 0f) CutShape(cut, cornerRadius) else whole
        clip = true
        alpha = pin.alpha(pin.headerPadding.toPx())
    }
}

/** [cutAtPinLine] for something on the page that is not a glass card. */
@Composable
fun Modifier.cutUnderPinnedHeader(cornerRadius: Dp): Modifier {
    val line = LocalCardPinLine.current ?: return this
    val pin = remember(line) { CardPinState(line) }
    return onGloballyPositioned(pin::place).cutAtPinLine(pin, cornerRadius)
}

/** Keeps a card's header row below the pin line while the card scrolls under it. */
@Composable
private fun Modifier.pinnedCardHeader(): Modifier {
    val pin = LocalCardPin.current ?: return this
    return onSizeChanged { pin.headerHeightPx = it.height.toFloat() }
        .graphicsLayer { translationY = pin.headerShift(pin.headerPadding.toPx()) }
}

/** Cuts the rest of the card at the bottom of its pinned header. */
@Composable
private fun Modifier.belowPinnedCardHeader(): Modifier {
    val pin = LocalCardPin.current ?: return this
    return graphicsLayer {
        val shift = pin.headerShift(pin.headerPadding.toPx())
        clip = shift > 0f
        shape = if (shift > 0f) BelowShape(shift) else RoundedCornerShape(0.dp)
    }
}

private data class BelowShape(val top: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rectangle(Rect(0f, top, size.width, size.height.coerceAtLeast(top)))
}

/**
 * The column inside a glass card: [header] stays in view while [body] scrolls under it.
 * [fillBody] gives the body the rest of a fixed-height card. [headerPadding] is the space above and
 * below the header, taken together, in the strip the card folds to.
 */
@Composable
fun PinnedCardColumn(
    header: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    fillBody: Boolean = false,
    headerPadding: Dp = HeaderPadding,
    body: @Composable ColumnScope.() -> Unit
) {
    val pin = LocalCardPin.current
    SideEffect { pin?.headerPadding = headerPadding }
    Column(modifier = modifier) {
        Box(modifier = Modifier.fillMaxWidth().pinnedCardHeader()) { header() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (fillBody) Modifier.weight(1f) else Modifier)
                .belowPinnedCardHeader(),
            content = body
        )
    }
}
