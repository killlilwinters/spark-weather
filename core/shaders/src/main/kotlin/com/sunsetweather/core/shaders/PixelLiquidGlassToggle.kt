package com.sunsetweather.core.shaders

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * The lens of [PixelLiquidGlassSegmentedPill] over text labels, for a selector as wide as a sheet.
 *
 * It lives inside scrolling content, so unlike the pill it only holds on to a finger that moves
 * sideways: a vertical drag that starts on it still scrolls. Once the lens is being dragged it
 * takes every movement, and nothing around it scrolls.
 *
 * Lens motion only replaces the RenderEffect of one layer; it neither recomposes nor re-records.
 */
@Composable
fun PixelLiquidGlassToggle(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    itemCount: Int,
    pixelSizePx: Float,
    tintAmount: Float,
    trackTint: Color,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    label: @Composable (index: Int) -> Unit
) {
    val lensShader = remember { createPixelSegmentedLensShader() }
    val accessibility = LocalAccessibilityStyle.current
    val isStill = accessibility.reduceMotion
    val isSolid = accessibility.reduceTransparency
    val shownTint = if (isSolid) 1f else tintAmount
    val shownTrack = if (isSolid) trackTint.copy(alpha = 1f) else trackTint
    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val lastIndex = itemCount - 1

    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableFloatStateOf(selectedIndex.toFloat()) }

    val lensPosition = animateFloatAsState(
        targetValue = if (isDragging) dragPosition else selectedIndex.toFloat(),
        // Reduce Motion: the lens is simply where it was put
        animationSpec = if (isStill) {
            snap()
        } else if (isDragging) {
            spring(dampingRatio = 0.88f, stiffness = 900f)
        } else {
            spring(dampingRatio = 0.82f, stiffness = 240f, visibilityThreshold = 0.001f)
        },
        label = "toggleLens"
    )
    // Stays lifted while it travels, so a tap refracts the labels it passes over
    val isLifted by remember {
        derivedStateOf { isPressed || isDragging || abs(lensPosition.value - currentSelected) > 0.08f }
    }
    val lift = animateFloatAsState(
        targetValue = if (isLifted && !isStill) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 280f, visibilityThreshold = 0.001f),
        label = "toggleLift"
    )

    var finger by remember { mutableStateOf(Offset.Zero) }
    val glow = animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = tween(durationMillis = if (isPressed) 70 else 220),
        label = "toggleGlow"
    )
    val hdr = LocalHdrLight.current
    GlassTouchLight { glow.value > 0f }
    val glowShader = remember { hdrAwareShader(TOGGLE_GLOW_AGSL) }
    val glowBrush = remember(glowShader) { ShaderBrush(glowShader) }

    // A whole number of cells, so the overhang does not move the pixel grid
    val overhangPx = with(LocalDensity.current) {
        (ceil(OVERHANG.toPx() / pixelSizePx) * pixelSizePx).roundToInt()
    }

    Box(
        modifier = modifier
            .height(height)
            .selectableGroup()
            .pointerInput(itemCount) {
                val inset = TRACK_INSET.toPx()
                val slop = 4.dp.toPx()

                fun segment(): Float = ((size.width - 2f * inset) / itemCount).coerceAtLeast(1f)

                fun positionAt(x: Float): Float = (x - inset) / segment() - 0.5f

                /** Lets the lens be pulled a little past the ends, never out of the track. */
                fun damped(raw: Float): Float {
                    val give = inset / segment()
                    return when {
                        raw < 0f -> -give * (1f - exp(raw * 1.6f))
                        raw > lastIndex -> lastIndex + give * (1f - exp((lastIndex - raw) * 1.6f))
                        else -> raw
                    }
                }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = positionAt(down.position.x).coerceIn(0f, lastIndex.toFloat())
                    val isOnLens = abs(start - currentSelected) < 0.5f
                    val anchor = if (isOnLens) currentSelected.toFloat() else start
                    finger = down.position
                    isPressed = true
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            // The sheet started scrolling
                            if (change.isConsumed) break
                            if (!change.pressed) {
                                change.consume()
                                currentOnSelect((if (isDragging) dragPosition else start).roundToInt().coerceIn(0, lastIndex))
                                break
                            }
                            finger = change.position
                            val moved = change.position - down.position
                            if (!isDragging && abs(moved.x) > slop && abs(moved.x) > abs(moved.y)) isDragging = true
                            if (isDragging) {
                                change.consume()
                                dragPosition = damped(anchor + moved.x / segment())
                            }
                        }
                    } finally {
                        isPressed = false
                        isDragging = false
                    }
                }
            }
            .drawWithContent {
                drawContent()
                if (glow.value <= 0f) return@drawWithContent
                glowShader.setFloatUniform("uSize", size.width, size.height)
                glowShader.setFloatUniform("uPixelSize", pixelSizePx)
                glowShader.setFloatUniform("uDensity", density)
                glowShader.setFloatUniform("uTouch", finger.x, finger.y)
                glowShader.setFloatUniform("uAmount", glow.value)
                glowShader.setShinePeak(hdr, isLit = true)
                drawRect(glowBrush)
            }
    ) {
        key(hdr.layerEpoch) { Row(
            modifier = Modifier
                .layout { measurable, constraints ->
                    val w = constraints.maxWidth
                    val h = constraints.maxHeight
                    val placeable = measurable.measure(Constraints.fixed(w + 2 * overhangPx, h + 2 * overhangPx))
                    layout(w, h) { placeable.place(-overhangPx, -overhangPx) }
                }
                .graphicsLayer {
                    val trackW = size.width - 2f * overhangPx
                    val trackH = size.height - 2f * overhangPx
                    if (trackW <= 0f || trackH <= 0f) return@graphicsLayer
                    val inset = TRACK_INSET.toPx()
                    val segment = (trackW - 2f * inset) / itemCount
                    val up = lift.value
                    val lensX = (inset + segment * lensPosition.value).coerceIn(0f, trackW - segment)
                    with(lensShader) {
                        setFloatUniform("uTrackCenter", size.width * 0.5f, size.height * 0.5f)
                        setFloatUniform("uTrackHalf", trackW * 0.5f, trackH * 0.5f)
                        setFloatUniform("uLensCenter", overhangPx + lensX + segment * 0.5f, size.height * 0.5f)
                        setFloatUniform(
                            "uLensHalf",
                            segment * 0.5f + LIFT_GROW_X.toPx() * up,
                            trackH * 0.5f - inset + LIFT_GROW_Y.toPx() * up
                        )
                        setFloatUniform("uLift", up.coerceIn(0f, 1f))
                        setFloatUniform("uDensity", density)
                        setFloatUniform("uPixelSize", pixelSizePx)
                        setFloatUniform("uIsDark", 1f)
                        setFloatUniform("uTintAmount", shownTint)
                        setFloatUniform("uSpecularBoost", 0.30f)
                        setColorUniform("uCustomTint", shownTrack.toArgb())
                        // The track has its light from the glow above; here it is the lens that shines
                        setFloatUniform("uTouchPos", finger.x + overhangPx, finger.y + overhangPx)
                        setFloatUniform("uShine", glow.value)
                        setShinePeak(hdr, isLit = glow.value > 0f)
                    }
                    // RenderEffect snapshots the uniforms, so a new one is needed per lens move
                    renderEffect = RenderEffect.createRuntimeShaderEffect(lensShader, "uIcons").asComposeRenderEffect()
                    clip = true
                }
                .padding(with(LocalDensity.current) { overhangPx.toDp() })
                .padding(horizontal = TRACK_INSET),
            verticalAlignment = Alignment.CenterVertically
        ) {
            for (i in 0 until itemCount) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics(mergeDescendants = true) {
                            role = Role.Tab
                            selected = i == selectedIndex
                            onClick {
                                currentOnSelect(i)
                                true
                            }
                        }
                ) { label(i) }
            }
        } }
    }
}

/** Light under the finger, in the track's stepped capsule and on its rim; Bayer-stepped like all glass. */
internal const val TOGGLE_GLOW_AGSL = """
uniform float2 uSize;
uniform float uPixelSize;
uniform float uDensity;
uniform float2 uTouch;
uniform float uAmount;

float bayer2(float2 a) {
    a = floor(a);
    return fract(a.x * 0.5 + a.y * a.y * 0.75);
}

float bayer8(float2 p) {
    return bayer2(p) + 0.25 * bayer2(0.5 * p) + 0.0625 * bayer2(0.25 * p);
}

$TOUCH_SHINE_AGSL
half4 main(float2 fragCoord) {
    float px = max(uPixelSize, 1.0);
    float2 cell = floor(fragCoord / px);
    float2 at = (cell + 0.5) * px;
    float r = 0.5 * uSize.y;
    float depth = r - length(float2(at.x - clamp(at.x, r, uSize.x - r), at.y - r));
    if (depth < 0.0) return half4(0.0);
    float2 d = (at - uTouch) / (1.5 * r);
    float d2 = dot(d, d);
    float rim = step(depth, max(px * 1.35, uDensity * 0.9));
    float g = 0.07 * exp(-0.5 * d2) + 0.05 * exp(-2.5 * d2) + 0.36 * rim * exp(-0.9 * d2);
    half a = half(floor(g * uAmount * 32.0 + bayer8(cell)) / 32.0);
    half4 o = half4(half3(0.90, 0.96, 1.0) * a, a);
    if (uShinePeak > 1.0) {
        float light = shineLight(at - uTouch, uAmount, uDensity, bayer8(cell)).x;
        o = touchShineOver(o, light, shineEdge(depth, 0.35 * r, 0.6 * rim));
    }
    return o;
}
"""

private val TRACK_INSET = 3.dp
private val LIFT_GROW_X = 10.dp
private val LIFT_GROW_Y = 8.dp
private val OVERHANG = 12.dp
