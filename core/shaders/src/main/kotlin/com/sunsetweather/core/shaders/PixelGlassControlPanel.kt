package com.sunsetweather.core.shaders

import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow

/**
 * Tint of a clear glass button for the user's glass opacity, [tintAmount] in 0..1: almost none when
 * clear, the usual trace in the middle and half solid when frosted.
 */
fun glassButtonTint(tintAmount: Float): Color =
    Color(0xFF263442).copy(alpha = 0.03f + 0.47f * tintAmount.coerceIn(0f, 1f).pow(2.55f))

/** How a [PixelGlassControlPanel] treats what is behind it. */
class ControlPanelGlass(
    /** Blurs the backdrop until text behind it is only a tint, for panels that carry text. */
    val isFrosted: Boolean,
    val tint: Color,
    val maxLuma: Float,
    val foldStrength: Float,
    /** Finger glow, relative to a button's. */
    val glow: Float
)

/** What the content of a [PixelGlassControlPanel] can use of the glass it sits on. */
@Stable
class ControlPanelScope internal constructor(
    internal val raised: GraphicsLayer,
    internal val touch: PanelTouch,
    internal val pixelSizePx: Float,
    internal val tintAmount: Float
)

@Stable
internal class PanelTouch {
    var isPressed by mutableStateOf(false)
    var position by mutableStateOf(Offset.Zero)
    var pull by mutableStateOf(Offset.Zero)

    /** Set by a glass control on the panel whose own glass answers the finger instead. */
    var isClaimed = false
}

/**
 * Liquid Glass that holds other controls: a pill of icons, or a large panel with text.
 *
 * The edges refract [backdropLayer], whose top left corner is at [backdropOrigin] in the root; a
 * finger anywhere on the glass lights it from below, and pulling stretches it while its content
 * keeps its shape. Touches are only observed, so the content handles them as usual, and a
 * [ControlPanelButton] on it answers with its own glass instead.
 *
 * The backdrop is copied to layers no larger than the glass first: an effect runs over everything
 * its source draws, not just the part that ends up visible.
 */
@Composable
fun PixelGlassControlPanel(
    cornerRadius: Dp,
    backdropLayer: GraphicsLayer,
    backdropOrigin: () -> Offset,
    pixelSizePx: Float,
    tintAmount: Float,
    style: ControlPanelGlass,
    modifier: Modifier = Modifier,
    /** Painted behind a backdrop that is transparent in places. */
    backdropFill: Color = Color.Transparent,
    content: @Composable ControlPanelScope.() -> Unit
) {
    val density = LocalDensity.current
    val behind = rememberSoftBackdrop(
        shrink = if (style.isFrosted) FROST_SHRINK else 1f,
        blur = if (style.isFrosted) FROST_BLUR else 0f
    )
    val raised = rememberGraphicsLayer()

    val accessibility = LocalAccessibilityStyle.current
    val touch = remember { PanelTouch() }
    // Reduce Motion: the finger still lights the glass, but nothing stretches or swells
    val isStill = accessibility.reduceMotion
    var origin by remember { mutableStateOf(Offset.Zero) }
    val pull by animateOffsetAsState(
        targetValue = if (isStill) Offset.Zero else touch.pull,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
        label = "glassPanelPull"
    )
    val swell = animateFloatAsState(
        targetValue = if (touch.isPressed && !isStill) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "glassPanelSwell"
    )
    val light = rememberGlassGlow(touch.isPressed)
    val press = light.amount
    val shine = rememberContentShine()
    // Icons stand more light than text, and glass with text has more of it than a finger should light
    val reach = if (style.isFrosted) GlassGlow.TextReach else GlassGlow.FarReach
    val pullShare = (pull.getDistance() / with(density) { MAX_PULL.toPx() }).coerceIn(0f, 1f)
    val shift = pull * PULL_SHIFT

    /** Grows by a few dp whatever the size, so a large panel does not swim. */
    fun stretch(along: Float, across: Float, length: Float, growPx: Float): Float =
        if (length <= 0f) 1f else 1f + (abs(along) * 0.55f - abs(across) * 0.22f + growPx * swell.value) / length

    PixelLiquidGlassSurface(
        cornerRadius = cornerRadius,
        customBackdropLayer = behind.layer,
        customBackdropRootOrigin = Offset.Zero,
        pixelSizePxOverride = pixelSizePx,
        tintAmountOverride = tintAmount,
        maxLumaSdrOverride = style.maxLuma,
        isClear = true,
        isCompactPill = !style.isFrosted,
        foldStrength = style.foldStrength + 0.35f * press + 0.10f * pullShare,
        // The iPhone's glass splits no light, neither pressed nor pulled
        dispersion = 0f,
        pressProgress = press * style.glow,
        touchPos = touch.position,
        touchReachPx = with(light) { density.reach(reach) },
        litLuma = if (style.isFrosted) null else GlassGlow.ICON_FILL,
        contentShines = true,
        visualOffset = shift,
        specularBoost = 1f + 0.45f * pullShare,
        blurScale = 0.22f,
        customTint = style.tint,
        modifier = modifier
            .graphicsLayer {
                val grow = SWELL.toPx()
                scaleX = stretch(pull.x, pull.y, size.width, grow)
                scaleY = stretch(pull.y, pull.x, size.height, grow)
                translationX = shift.x
                translationY = shift.y
            }
            .watchPanelTouch(touch)
            .onGloballyPositioned { origin = it.positionInRoot() }
            .drawBehind {
                // Solid glass shows nothing of what is behind it, so there is nothing to copy
                if (accessibility.reduceTransparency) return@drawBehind
                val margin = (if (style.isFrosted) FROST_MARGIN else CLEAR_MARGIN).toPx()
                val panel = Rect(origin, size)
                val isRecorded = behind.run { record(backdropLayer, backdropOrigin(), panel.inflate(margin), backdropFill) }
                // Only buttons on frosted glass look through to it
                if (isRecorded && style.isFrosted) {
                    raised.record(size = behind.layer.size) {
                        drawLayer(behind.layer)
                        drawRect(RaisedLight, panel.topLeft, panel.size, alpha = 0.10f + 0.16f * tintAmount)
                    }
                }
            }
    ) {
        Box(
            modifier = Modifier.graphicsLayer {
                val grow = SWELL.toPx()
                scaleX = 1f / stretch(pull.x, pull.y, size.width, grow)
                scaleY = 1f / stretch(pull.y, pull.x, size.height, grow)
                renderEffect = shine.effect(light.amount * style.glow, touch.position, with(light) { reach(reach) })
            }
        ) {
            remember(raised, touch, pixelSizePx, tintAmount) {
                ControlPanelScope(raised, touch, pixelSizePx, tintAmount)
            }.content()
        }
    }
}

/**
 * Circular glass button for use on a frosted panel. Refracting the panel's own refracted output
 * would be mush, so it looks through to the same soft backdrop the panel uses, lit a little
 * brighter, which is how iOS raises a close button on a sheet of glass.
 */
@Composable
fun ControlPanelScope.ControlPanelButton(
    onClick: () -> Unit,
    size: Dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    PixelLiquidGlassCircleButton(
        onClick = onClick,
        size = size,
        customBackdropLayer = raised,
        customBackdropRootOrigin = Offset.Zero,
        pixelSizePxOverride = pixelSizePx,
        tintAmountOverride = tintAmount,
        customTint = glassButtonTint(tintAmount),
        modifier = modifier.pointerInput(touch) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touch.isClaimed = true
            }
        },
        content = content
    )
}

private fun Modifier.watchPanelTouch(touch: PanelTouch): Modifier = pointerInput(touch) {
    val maxPull = MAX_PULL.toPx()
    awaitEachGesture {
        // After the content, which may claim the touch
        val down = awaitFirstDown(requireUnconsumed = false)
        if (touch.isClaimed) {
            touch.isClaimed = false
            return@awaitEachGesture
        }
        fun inside(p: Offset) = Offset(p.x.coerceIn(0f, size.width.toFloat()), p.y.coerceIn(0f, size.height.toFloat()))
        touch.position = inside(down.position)
        touch.isPressed = true
        try {
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                val isUsedByContent = change.isConsumed
                awaitPointerEvent(PointerEventPass.Final)
                // Something around the panel, such as a scrolling sheet, took the finger over
                if (change.isConsumed && !isUsedByContent) break
                touch.position = inside(change.position)
                // Dragging a slider or a list on the panel must not drag the panel too
                touch.pull = if (isUsedByContent) Offset.Zero else damped(change.position - down.position, maxPull)
            }
        } finally {
            touch.isPressed = false
            touch.pull = Offset.Zero
        }
    }
}

private fun damped(drag: Offset, maxPull: Float): Offset {
    val distance = drag.getDistance()
    if (distance < 0.001f) return Offset.Zero
    return drag * (maxPull * (1f - exp(-distance / (maxPull * 2.2f))) / distance)
}

/**
 * A softened copy of part of a backdrop, for glass to refract. It is blurred once, at a fraction of
 * the resolution, however many pieces of glass draw [layer], and follows its source without being
 * recorded again.
 */
@Stable
class SoftBackdrop internal constructor(
    private val copy: GraphicsLayer,
    private val blurred: GraphicsLayer,
    /** In root coordinates; it ends where the recorded area does. */
    val layer: GraphicsLayer,
    private val shrink: Float,
    private val isBlurred: Boolean
) {
    /** Copies what [source], whose top left corner is at [sourceOrigin], has under [area] of the root. */
    fun DrawScope.record(
        source: GraphicsLayer,
        sourceOrigin: Offset,
        area: Rect,
        fill: Color = Color.Transparent
    ): Boolean {
        // Nothing is drawn past the edges of the source, and blurring that in would darken the rim
        val left = floor(maxOf(area.left, sourceOrigin.x))
        val top = floor(maxOf(area.top, sourceOrigin.y))
        val right = ceil(minOf(area.right, sourceOrigin.x + source.size.width))
        val bottom = ceil(minOf(area.bottom, sourceOrigin.y + source.size.height))
        if (right - left < 1f || bottom - top < 1f) return false

        val copySize = IntSize(ceil((right - left) / shrink).toInt(), ceil((bottom - top) / shrink).toInt())
        copy.record(size = copySize) {
            if (fill.alpha > 0f) drawRect(fill)
            scale(1f / shrink, 1f / shrink, Offset.Zero) {
                translate(sourceOrigin.x - left, sourceOrigin.y - top) { drawLayer(source) }
            }
        }
        if (isBlurred) blurred.record(size = copySize) { drawLayer(copy) }
        layer.record(size = IntSize(right.toInt().coerceAtLeast(1), bottom.toInt().coerceAtLeast(1))) {
            translate(left, top) {
                scale(shrink, shrink, Offset.Zero) { drawLayer(if (isBlurred) blurred else copy) }
            }
        }
        return true
    }
}

/** [blur] is in pixels of the copy, which is [shrink] times smaller than the screen. */
@Composable
fun rememberSoftBackdrop(shrink: Float, blur: Float): SoftBackdrop {
    val copy = rememberGraphicsLayer()
    val blurred = rememberGraphicsLayer()
    val layer = rememberGraphicsLayer()
    return remember(copy, blurred, layer, shrink, blur) {
        copy.clip = true
        copy.renderEffect = if (blur > 0f) {
            RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP).asComposeRenderEffect()
        } else {
            null
        }
        // Kept as a texture, so drawing it several times blurs it once
        blurred.compositingStrategy = CompositingStrategy.Offscreen
        SoftBackdrop(copy, blurred, layer, shrink, isBlurred = blur > 0f)
    }
}

private val MAX_PULL = 12.dp
private val SWELL = 2.dp
private const val PULL_SHIFT = 0.24f

/** The frost is blurred at a quarter of the resolution: a wide blur there is nearly free. */
private const val FROST_SHRINK = 4f
private const val FROST_BLUR = 10f
private val FROST_MARGIN = 24.dp
private val CLEAR_MARGIN = 4.dp

private val RaisedLight = Color(0xFFDCEBFA)
