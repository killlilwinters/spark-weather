package com.sparkweather.core.shaders

import android.graphics.RenderEffect
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Lets the glass in [content] refract [layer], a recording of what is on screen under it. For glass
 * that floats above [HoistedBackdropHost] rather than inside it.
 */
@Composable
fun RecordedBackdropProvider(
    layer: GraphicsLayer,
    pixelSizePx: Float,
    tintAmount: Float,
    content: @Composable () -> Unit
) {
    val state = remember(layer, pixelSizePx, tintAmount) {
        LiquidGlassBackdropState(
            skyLowResLayer = layer,
            skyBlurLayer = layer,
            sceneLayer = layer,
            pixelSizePx = pixelSizePx.coerceAtLeast(2f),
            tintAmount = tintAmount,
            isDark = true
        )
    }
    CompositionLocalProvider(LocalGlassBackdrop provides state) {
        if (LocalAccessibilityStyle.current.reduceTransparency) content() else SharedFrost(state, content)
    }
}

/**
 * Records what this element draws into [layer], once per size, for glass elsewhere to refract.
 *
 * The content lives in its own render node (the inner graphicsLayer) and the recording only holds a
 * reference to it. Whatever changes inside updates that node directly, so there is no content key
 * that could go stale and nothing is recorded again.
 */
fun Modifier.recordBackdropOnce(layer: GraphicsLayer): Modifier = this
    .drawWithCache {
        var isRecorded = false
        onDrawWithContent {
            if (!isRecorded) {
                isRecorded = true
                layer.record { this@onDrawWithContent.drawContent() }
            }
            drawLayer(layer)
        }
    }
    .graphicsLayer { }

/**
 * The backdrop behind a group of small controls, blurred once for all of them. On its own each
 * control blurs the backdrop again, and it is the number of blurs that costs the time, not their size.
 */
internal class FrostedBackdrop(
    val backdrop: SoftBackdrop,
    val frostPx: Float,
    /** Where the controls are, in root coordinates. Outlives a change of the frost. */
    val controls: SnapshotStateMap<Any, Rect>
)

/** What has to be blurred for [controls], with [room] for the blur to see past the edges. */
internal fun frostedArea(controls: Collection<Rect>, room: Float): Rect? = controls
    .reduceOrNull { a, b -> Rect(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom)) }
    ?.inflate(room)

internal val LocalFrostedBackdrop = staticCompositionLocalOf<FrostedBackdrop?> { null }

@Composable
private fun SharedFrost(source: LiquidGlassBackdropState, content: @Composable () -> Unit) {
    // Full resolution and the radius the controls would use, so sharing it does not show
    val frostPx = with(LocalDensity.current) {
        (GlassControlStyle.Frost * GlassControlStyle.frost(source.tintAmount)).toPx()
    }
    val soft = rememberSoftBackdrop(shrink = 1f, blur = frostPx)
    val controls = remember { mutableStateMapOf<Any, Rect>() }
    val shared = remember(soft, frostPx) { FrostedBackdrop(soft, frostPx, controls) }
    Box(
        propagateMinConstraints = true,
        modifier = Modifier.drawBehind {
            val area = frostedArea(controls.values, room = 2f * frostPx + 2f) ?: return@drawBehind
            with(soft) { record(source.sceneLayer, source.rootOrigin, area) }
        }
    ) {
        CompositionLocalProvider(LocalFrostedBackdrop provides shared, content = content)
    }
}

/** The finger on a glass control. Its hit area may be larger than the glass, or elsewhere. */
@Stable
class GlassTouchState {
    var isPressed by mutableStateOf(false)
        internal set

    /** In root coordinates; stays where the finger lifted while the glow fades. */
    var position by mutableStateOf(Offset.Zero)
        internal set

    /** How far the finger has moved since it landed. */
    var drag by mutableStateOf(Offset.Zero)
        internal set
}

/** Follows the finger for the glass without consuming anything, so clicks and scrolling still work. */
fun Modifier.trackGlassTouch(state: GlassTouchState): Modifier {
    var origin = Offset.Zero
    return onGloballyPositioned { origin = it.positionInRoot() }
        .pointerInput(state) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                state.position = origin + down.position
                state.drag = Offset.Zero
                state.isPressed = true
                try {
                    while (true) {
                        // After the children and any scrolling parent have had their say
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        state.position = origin + change.position
                        state.drag = change.position - down.position
                    }
                } finally {
                    state.isPressed = false
                    state.drag = Offset.Zero
                }
            }
        }
}

private val PullSpring = spring<Float>(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)

/** Never quite reaches [max], however far the finger goes. */
private fun damp(drag: Offset, max: Float): Offset {
    val distance = hypot(drag.x, drag.y)
    if (distance < 0.001f) return Offset.Zero
    val damped = max * (1f - exp(-distance / (max * 2.1f)))
    return drag * (damped / distance)
}

/**
 * A small glass control: chip, bead or button. It glows under the finger, swells when pressed and
 * stretches a little after a drag; [content] keeps its proportions. The caller puts
 * [trackGlassTouch] and the click on whatever area should react.
 */
@Composable
fun PixelLiquidGlassControl(
    touch: GlassTouchState,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 50.dp,
    customTint: Color = Color(0x2E9FB6CC),
    maxLumaSdr: Float = 0.5f,
    frostRadius: Dp = GlassControlStyle.Frost,
    specularBoost: Float = 1.0f,
    pressGrowth: Float = 0.07f,
    maxPull: Dp = 9.dp,
    customBackdropLayer: GraphicsLayer? = null,
    customBackdropRootOrigin: Offset? = null,
    pixelSizePxOverride: Float? = null,
    tintAmountOverride: Float? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val tint = (tintAmountOverride ?: LocalGlassBackdrop.current?.tintAmount ?: 0.5f).coerceIn(0f, 1f)
    val density = LocalDensity.current
    val maxPullPx = with(density) { maxPull.toPx() }
    // Reduce Motion: the finger still lights the glass, but nothing stretches or swells
    val isStill = LocalAccessibilityStyle.current.reduceMotion
    val target = if (isStill) Offset.Zero else damp(touch.drag, maxPullPx)
    val pullX = animateFloatAsState(target.x, PullSpring, label = "glassPullX")
    val pullY = animateFloatAsState(target.y, PullSpring, label = "glassPullY")
    val swell = animateFloatAsState(
        targetValue = if (touch.isPressed && !isStill) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium),
        label = "glassSwell"
    )
    val light = rememberGlassGlow(touch.isPressed)
    val glow = light.amount
    val shine = rememberContentShine()
    var origin by remember { mutableStateOf(Offset.Zero) }
    val frost = frostRadius * GlassControlStyle.frost(tint)
    val frostPx = with(LocalDensity.current) { frost.toPx() }
    val shared = LocalFrostedBackdrop.current?.takeIf { customBackdropLayer == null && it.frostPx == frostPx }

    if (shared != null) {
        DisposableEffect(shared.controls, touch) { onDispose { shared.controls.remove(touch) } }
    }
    var contentOrigin by remember { mutableStateOf(Offset.Zero) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.onGloballyPositioned {
            origin = it.positionInRoot()
            shared?.controls?.set(touch, Rect(origin, it.size.toSize()))
        }
    ) {
        PixelLiquidGlassSurface(
            cornerRadius = cornerRadius,
            sampleFullScene = true,
            customBackdropLayer = shared?.backdrop?.layer ?: customBackdropLayer,
            customBackdropRootOrigin = if (shared != null) Offset.Zero else customBackdropRootOrigin,
            pixelSizePxOverride = pixelSizePxOverride,
            tintAmountOverride = tint,
            maxLumaSdrOverride = maxLumaSdr,
            isClear = false,
            foldStrength = 0.50f + 0.35f * glow,
            dispersion = 0.02f * glow,
            pressProgress = glow,
            touchReachPx = with(light) { density.reach() },
            contentShines = true,
            // Left alone at rest, so a finger elsewhere on the hit area costs nothing
            touchPos = if (glow > 0f) touch.position - origin else Offset.Zero,
            customTint = customTint.copy(alpha = GlassControlStyle.tintAlpha(customTint.alpha, tint)),
            specularBoost = specularBoost + 0.45f * glow,
            frostRadius = frost,
            isBackdropFrosted = shared != null,
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    val x = pullX.value / maxPullPx
                    val y = pullY.value / maxPullPx
                    val base = 1f + pressGrowth * swell.value
                    scaleX = base * (1f + 0.10f * abs(x) - 0.04f * abs(y))
                    scaleY = base * (1f + 0.10f * abs(y) - 0.04f * abs(x))
                    translationX = pullX.value * 0.24f
                    translationY = pullY.value * 0.24f
                }
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .onPlaced { contentOrigin = it.positionInParent() }
                .graphicsLayer {
                    translationX = pullX.value * 0.3f
                    translationY = pullY.value * 0.3f
                    renderEffect = shine.effect(
                        light.amount, touch.position - origin - contentOrigin, with(light) { reach() }
                    )
                },
            content = content
        )
    }
}

/**
 * Thick glass that carries text: menus, result lists and drawers. The backdrop is frosted before it
 * is refracted and its brightness is capped, so colours and shapes come through and bend at the rim
 * while white text stays easy to read anywhere on it.
 */
@Composable
fun PixelLiquidGlassPanel(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 32.dp,
    touchGlow: Boolean = true,
    frostRadius: Dp? = null,
    customBackdropLayer: GraphicsLayer? = null,
    customBackdropRootOrigin: Offset? = null,
    pixelSizePxOverride: Float? = null,
    tintAmountOverride: Float? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    val touch = remember { GlassTouchState() }
    val light = rememberGlassGlow(touch.isPressed)
    val glow = light.amount
    var origin by remember { mutableStateOf(Offset.Zero) }
    val tint = (tintAmountOverride ?: LocalGlassBackdrop.current?.tintAmount ?: 0.5f).coerceIn(0f, 1f)

    PixelLiquidGlassSurface(
        cornerRadius = cornerRadius,
        sampleFullScene = true,
        customBackdropLayer = customBackdropLayer,
        customBackdropRootOrigin = customBackdropRootOrigin,
        pixelSizePxOverride = pixelSizePxOverride,
        tintAmountOverride = tint,
        maxLumaSdrOverride = GlassPanelStyle.maxLuma(tint),
        isClear = false,
        isCompactPill = false,
        foldStrength = GlassPanelStyle.Fold,
        dispersion = GlassPanelStyle.HeldDispersion * glow,
        // Only the area under the finger, and gently: this glass is large and mostly text
        pressProgress = 0.5f * GlassPanelStyle.Glow * glow,
        touchReachPx = with(light) { density.reach(GlassGlow.TextReach) },
        touchPos = if (glow > 0f) touch.position - origin else Offset.Zero,
        customTint = GlassPanelStyle.tint(tint),
        specularBoost = 0.8f,
        frostRadius = frostRadius ?: GlassPanelStyle.frost(tint),
        modifier = modifier
            .onGloballyPositioned { origin = it.positionInRoot() }
            .then(if (touchGlow) Modifier.trackGlassTouch(touch) else Modifier),
        content = content
    )
}

/** What makes panel glass thicker than a button's. */
object GlassPanelStyle {
    const val Fold = 0.62f
    const val HeldDispersion = 0.01f
    const val Glow = 0.7f

    /**
     * The user's transparency setting, 0 = clear to 1 = frosted, moves the frost, the ceiling and the
     * tint together over its whole range. All three start from values that keep white text readable.
     */
    fun frost(tintAmount: Float) = 5.dp + 8.dp * tintAmount
    fun maxLuma(tintAmount: Float) = 0.39f - 0.07f * tintAmount
    fun tint(tintAmount: Float) = Color(0xFF232932).copy(alpha = 0.18f + 0.44f * tintAmount)
}

/**
 * How the transparency setting moves clear glass: round buttons, capsules and the page indicator.
 * 0 is crystal, 0.5 a little soft and pale, 1 milk with only colours behind it. White icons stay readable
 * all the way, as the brightness of the glass is capped.
 */
object GlassClearStyle {
    /** How strongly a resting button bends what lies under its rim: letters curl along it, as on the iPhone. */
    const val FOLD = 0.60f

    /** How far the four soft taps of the shader reach, in dp, and [softness], their share. */
    const val SOFT_DP = 1f
    const val BLUR_SCALE = SOFT_DP / 3.6f

    /**
     * On the iPhone clear glass softens text, too: thin lines nearly disappear in it, letters do not.
     * The coarser the pixels, the less of it, as [cellDp] wide ones are soft enough and letters would
     * run into one another.
     */
    fun softness(tintAmount: Float, cellDp: Float): Float {
        val fine = ((COARSE_CELL_DP - cellDp) / (COARSE_CELL_DP - FINE_CELL_DP)).coerceIn(0f, 1f)
        return 0.04f + 0.28f * tintAmount + 0.41f * (1f - tintAmount) * fine
    }

    private const val FINE_CELL_DP = 0.6f
    private const val COARSE_CELL_DP = 1.4f

    /** A real blur: none in the clear third, just felt at 0.5, as strong as a menu's at 1. */
    fun frost(tintAmount: Float) = 13.dp * ((tintAmount - 0.35f) / 0.65f).coerceIn(0f, 1f).pow(1.5f)
    fun milk(tintAmount: Float) = 0.85f * tintAmount.coerceIn(0f, 1f).pow(1.8f)
    fun maxLuma(given: Float, tintAmount: Float) = given * (0.93f - 0.03f * tintAmount)
    fun tint(given: Color, tintAmount: Float) =
        given.copy(alpha = GlassControlStyle.tintAlpha(given.alpha, tintAmount))
}

/** How the transparency setting moves small controls. Their given values are what 0.5 shows. */
object GlassControlStyle {
    val Frost = 5.dp

    fun frost(tintAmount: Float) = 0.5f + tintAmount

    /** Pale tints change a lot; the strong ones that carry meaning, such as red, hardly do. */
    fun tintAlpha(alpha: Float, tintAmount: Float) = alpha.pow(1.6f.pow(1f - 2f * tintAmount))
}

/**
 * A slider whose thumb is a solid bead at rest. Touched, it lifts into a clear lens like the
 * segmented pill's: the bar keeps its size in the middle and flares out to a rainbow at the caps.
 *
 * It may lie in scrolling content: until the finger has moved sideways or lifted nothing is reported,
 * and if a parent starts to scroll the thumb goes back to where it was.
 */
@Composable
fun PixelLiquidGlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 28.dp,
    trackColor: Color = Color(0x5C05090E),
    startColor: Color = Color(0xFF5DC4FF),
    endColor: Color = Color(0xFF7CD4FF),
    pixelSizePxOverride: Float? = null
) {
    val pixelSizePx = pixelSizePxOverride ?: LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val shader = remember { createPixelSegmentedLensShader() }
    val style = LocalAccessibilityStyle.current
    val bar = when {
        style.increaseContrast -> Color(0xFF6B7C8F)
        style.reduceTransparency -> Color(0xFF0D1620)
        else -> trackColor
    }
    // The bead stays solid without transparency, and where it is without motion
    val canLift = !style.reduceTransparency && !style.reduceMotion
    val onChange by rememberUpdatedState(onValueChange)
    val current by rememberUpdatedState(value)
    var isHeld by remember { mutableStateOf(false) }
    var held by remember { mutableFloatStateOf(value) }
    // The stored value arrives late; the thumb must not wait for it
    val shown = animateFloatAsState(
        targetValue = if (isHeld) held else value.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 1400f, visibilityThreshold = 0.0005f),
        label = "sliderValue"
    )
    val lift = animateFloatAsState(
        targetValue = if (isHeld && canLift) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 300f, visibilityThreshold = 0.001f),
        label = "sliderLift"
    )
    val hdr = LocalHdrLight.current
    GlassTouchLight { lift.value > 0f }
    val overhangPx = with(LocalDensity.current) { (ceil(12.dp.toPx() / pixelSizePx) * pixelSizePx).roundToInt() }

    Box(
        modifier = modifier
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { goal ->
                    onChange(goal.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val inset = SliderThumbWidth.toPx() / 2f
                    val usable = (size.width - 2f * inset).coerceAtLeast(1f)
                    val fingerValue = (down.position.x - inset) / usable
                    // Taken by the thumb it moves with the finger; elsewhere it comes to the finger
                    val grab = if (abs(fingerValue - current) * usable < inset * 1.4f) current - fingerValue else 0f
                    held = (fingerValue + grab).coerceIn(0f, 1f)
                    isHeld = true
                    var isDragging = false
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            val moved = change.position - down.position
                            if (abs(moved.x) > viewConfiguration.touchSlop / 2f && abs(moved.x) > abs(moved.y)) {
                                isDragging = true
                            }
                            if (isDragging) held = ((change.position.x - inset) / usable + grab).coerceIn(0f, 1f)
                            if (isDragging || !change.pressed) {
                                change.consume()
                                onChange(held)
                            }
                            if (!change.pressed) break
                        }
                    } finally {
                        isHeld = false
                    }
                }
            }
    ) {
        key(hdr.layerEpoch) { Spacer(
            modifier = Modifier
                .layout { measurable, constraints ->
                    val w = constraints.maxWidth
                    val h = height.roundToPx()
                    val placeable = measurable.measure(Constraints.fixed(w + 2 * overhangPx, h + 2 * overhangPx))
                    layout(w, h) { placeable.place(-overhangPx, -overhangPx) }
                }
                .graphicsLayer {
                    val trackW = size.width - 2f * overhangPx
                    if (trackW <= 0f) return@graphicsLayer
                    val thumbW = SliderThumbWidth.toPx()
                    val up = lift.value
                    val x = overhangPx + thumbW / 2f + (trackW - thumbW) * shown.value
                    shader.setFloatUniform("uTrackCenter", size.width * 0.5f, size.height * 0.5f)
                    // No track of its own: the bar arrives as content
                    shader.setFloatUniform("uTrackHalf", 0f, 0f)
                    shader.setFloatUniform("uLensCenter", x, size.height * 0.5f)
                    shader.setFloatUniform(
                        "uLensHalf",
                        thumbW / 2f + 9.dp.toPx() * up,
                        SliderThumbHeight.toPx() / 2f + 7.dp.toPx() * up
                    )
                    shader.setFloatUniform("uLift", up.coerceIn(0f, 1f))
                    shader.setFloatUniform("uDensity", density)
                    shader.setFloatUniform("uPixelSize", pixelSizePx)
                    shader.setFloatUniform("uIsDark", 1f)
                    shader.setFloatUniform("uTintAmount", 0f)
                    shader.setFloatUniform("uSpecularBoost", 0f)
                    shader.setFloatUniform("uBackdropDrop", 0f)
                    shader.setFloatUniform("uTouchPos", x, size.height * 0.5f)
                    shader.setFloatUniform("uPressProgress", 0f)
                    shader.setFloatUniform("uShine", 1f)
                    shader.setShinePeak(hdr, isLit = up > 0f)
                    shader.setFloatUniform("uBody", 1f)
                    shader.setColorUniform("uCustomTint", 0)
                    renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "uIcons").asComposeRenderEffect()
                    clip = true
                }
                .drawBehind {
                    val cell = pixelSizePx
                    val barH = (7.dp.toPx() / cell).roundToInt() * cell
                    val left = overhangPx + (6.dp.toPx() / cell).roundToInt() * cell
                    val top = ((size.height - barH) / 2f / cell).roundToInt() * cell
                    val width = size.width - 2f * left
                    drawSteppedBar(SolidColor(bar), Offset(left, top), Size(width, barH), cell)
                    val thumb = SliderThumbWidth.toPx()
                    val end = overhangPx + thumb / 2f + (size.width - 2f * overhangPx - thumb) * shown.value
                    val fill = ((end - left) / cell).roundToInt() * cell
                    drawSteppedBar(
                        Brush.horizontalGradient(listOf(startColor, endColor), startX = left, endX = left + width),
                        Offset(left, top),
                        Size(fill.coerceAtLeast(barH), barH),
                        cell
                    )
                }
        ) }
    }
}

/** A pill in whole cells: its ends step instead of being smoothed. */
internal fun DrawScope.drawSteppedBar(brush: Brush, topLeft: Offset, size: Size, cell: Float) {
    val rows = (size.height / cell).roundToInt()
    val r = min(size.height, size.width) / 2f
    for (row in 0 until rows) {
        val dy = r - (row + 0.5f) * cell
        val inset = ((r - sqrt((r * r - dy * dy).coerceAtLeast(0f))) / cell).roundToInt() * cell
        drawRect(brush, topLeft + Offset(inset, row * cell), Size(size.width - 2 * inset, cell))
    }
}

private val SliderThumbWidth = 30.dp
private val SliderThumbHeight = 20.dp
