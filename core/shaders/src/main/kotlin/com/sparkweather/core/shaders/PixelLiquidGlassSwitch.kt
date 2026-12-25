package com.sparkweather.core.shaders

import android.graphics.RuntimeShader
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Every number behind the switch. The track is the 63 x 28 pt of iOS; the rest is chosen to feel
 * like [PixelLiquidGlassSlider] and [PixelLiquidGlassSegmentedPill].
 */
internal object GlassSwitchStyle {
    val TrackWidth = 63.dp
    val TrackHeight = 28.dp
    val ThumbWidth = 39.dp
    val ThumbHeight = 24.dp
    val TouchHeight = 48.dp

    /** How far the lens stands out of the resting thumb on each side. */
    val LiftX = 9.dp
    val LiftY = 7.dp

    /** Fast motion draws the lens out by this much, and makes it half as much flatter. */
    val Stretch = 3.dp

    /** Room around the track for the lens to be drawn in. */
    val Overhang = 28.dp

    /**
     * How far the thumb can be pulled past an end, in travels: 12 to 13 pt on the iPhone. It gives
     * half as much as the finger asks at first, then less and less.
     */
    const val PullBeyond = 0.64f

    val Off = Color(0x4DA9BBD0)
    /** The green of iOS in sRGB. Every on/off switch has it. */
    val On = Color(0xFF30D158)
    val Thumb = Color(0xFFF7FBFF)
    const val ThumbShade = 0.24f

    val Follow = SpringSpec(38f, 0.9f)
    val Travel = SpringSpec(16f, 0.82f)
    val Lift = SpringSpec(17.5f, 0.75f)
    val Calm = SpringSpec(26f, 1f)

    /** The lens stays up until the thumb is this close to its end. */
    const val LandsAt = 0.14f

    /** Colour split of the lens: held still, and at [FastTravels] thumb travels per second. */
    const val HeldDispersion = 0.06f
    const val FastDispersion = 0.14f
    const val FastTravels = 9f

    /**
     * The track changes colour when the thumb gets to an end, never on the way. On the iPhone it
     * turns on a little before the right end (at 0.85 to 0.92) and off only once the left end is
     * reached or passed (-0.02 to -0.14). Ours needs no pull beyond the end.
     */
    const val TurnsOnAt = 0.9f
    const val TurnsOffAt = 0.02f

    /** The change then runs by the clock, slow at both ends, wherever the thumb goes meanwhile. */
    const val ColourSeconds = 0.3f
}

/** What the finger and the setting ask of the thumb at this moment. */
internal data class SwitchGoal(val target: Float, val isPressed: Boolean, val isDragged: Boolean)

/** Where the thumb is, 0 = off and 1 = on, how far it has lifted into a lens, and the track's colour. */
internal class GlassSwitchMotion(isOn: Boolean) {
    private val place = SpringValue(if (isOn) 1f else 0f)
    private val lift = SpringValue(0f)

    /** The end last reached, which is the one the track has the colour of or is changing to. */
    var isColoured = isOn
        private set
    private var fade = if (isOn) 1f else 0f

    val position: Float get() = place.value
    val lifted: Float get() = lift.value.coerceAtLeast(0f)

    /** The colour of the track, 0 = off and 1 = on. It keeps the one of the end last reached. */
    val colour: Float get() = fade * fade * (3f - 2f * fade)
    val speed: Float get() = (abs(place.velocity) / GlassSwitchStyle.FastTravels).coerceIn(0f, 1f)

    /** False once nothing will change any more, so no further frames are needed. */
    fun advance(target: Float, isPressed: Boolean, isDragged: Boolean, isCalm: Boolean, seconds: Float): Boolean {
        val s = GlassSwitchStyle
        place.advance(target, if (isDragged) s.Follow else if (isCalm) s.Calm else s.Travel, seconds)
        val up = if (isPressed || isDragged || abs(place.value - target) > s.LandsAt) 1f else 0f
        lift.advance(up, if (isCalm) s.Calm else s.Lift, seconds)
        val isFading = recolour(seconds)
        if (!place.isAt(target) || !lift.isAt(up) || isFading) return true
        place.jumpTo(target)
        lift.jumpTo(up)
        return false
    }

    /** True while the colour is still on its way. */
    private fun recolour(seconds: Float): Boolean {
        if (place.value >= GlassSwitchStyle.TurnsOnAt) isColoured = true
        if (place.value <= GlassSwitchStyle.TurnsOffAt) isColoured = false
        val end = if (isColoured) 1f else 0f
        val step = seconds / GlassSwitchStyle.ColourSeconds
        fade = if (isColoured) min(fade + step, end) else max(fade - step, end)
        return fade != end
    }

    /**
     * Moves after [goal] for as long as it is not cancelled, and takes no frames while there is
     * nothing to move. The goal is read anew in every frame and never starts the loop again: the
     * first frame of a loop only sets its clock, so under a finger that moves in every frame the
     * thumb would stand still.
     */
    suspend fun follow(goal: () -> SwitchGoal, isCalm: Boolean, onFrame: () -> Unit) {
        var reached: SwitchGoal? = null
        while (true) {
            snapshotFlow(goal).first { it != reached }
            var last = withFrameNanos { it }
            var isMoving = true
            while (isMoving) {
                withFrameNanos { now ->
                    val seconds = ((now - last) / 1e9f).coerceAtMost(LONGEST_STEP_S)
                    last = now
                    val next = goal()
                    isMoving = advance(next.target, next.isPressed, next.isDragged, isCalm, seconds)
                    reached = next
                    onFrame()
                }
            }
        }
    }

    companion object {
        /** A frame that took too long is not made up for by a jump. */
        private const val LONGEST_STEP_S = 1f / 24f

        /**
         * What the switch is after a drag. As on the iPhone every touch turns it over, also one that
         * pulls the thumb against its own end or lets it go half way. Only a thumb that has already
         * been to the other end stays with the end it reached last.
         */
        fun letGo(wasOn: Boolean, hasTurned: Boolean, isColoured: Boolean): Boolean =
            if (hasTurned) isColoured else !wasOn

        /** The thumb gives a little past its ends. */
        fun resisted(raw: Float): Float = when {
            raw < 0f -> -beyond(-raw)
            raw > 1f -> 1f + beyond(raw - 1f)
            else -> raw
        }

        private fun beyond(pull: Float): Float =
            GlassSwitchStyle.PullBeyond * (1f - exp(-0.5f * pull / GlassSwitchStyle.PullBeyond))
    }
}

/**
 * An on/off switch. At rest it is a solid thumb on a track, a few plain rectangles without a shader.
 * Touched, dragged or on its way, the thumb lifts into a clear lens that stands proud of the track,
 * makes it narrower inside and stretches it out to the lens' left and right ends. The track takes its
 * new colour as the thumb arrives, also under a finger that has not let go; the setting itself
 * changes once, on release.
 *
 * It takes 48 dp of height for the finger; the track in it is 28 dp high.
 */
@Composable
fun PixelLiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    pixelSizePxOverride: Float? = null,
    tintAmountOverride: Float? = null
) {
    val backdrop = LocalGlassBackdrop.current
    val cell = (pixelSizePxOverride ?: backdrop?.pixelSizePx ?: 2f).coerceAtLeast(1f)
    val tintAmount = (tintAmountOverride ?: backdrop?.tintAmount ?: 0.5f).coerceIn(0f, 1f)
    val style = LocalAccessibilityStyle.current
    val view = LocalView.current
    val shader = remember { hdrAwareShader(GLASS_SWITCH_AGSL) }
    val brush = remember(shader) { ShaderBrush(shader) }
    val hdr = LocalHdrLight.current

    val stored by rememberUpdatedState(checked)
    val onChange by rememberUpdatedState(onCheckedChange)
    // What the user asked for. The stored value arrives later; the thumb must not go back meanwhile
    var wanted by remember { mutableStateOf(checked) }
    LaunchedEffect(checked) { wanted = checked }
    LaunchedEffect(wanted) {
        if (wanted != stored) {
            delay(600)
            wanted = stored
        }
    }
    fun change(isOn: Boolean) {
        if (isOn == wanted) return
        wanted = isOn
        view.performHapticFeedback(
            when {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> HapticFeedbackConstants.CLOCK_TICK
                isOn -> HapticFeedbackConstants.TOGGLE_ON
                else -> HapticFeedbackConstants.TOGGLE_OFF
            }
        )
        onChange(isOn)
    }

    val motion = remember { GlassSwitchMotion(checked) }
    var frame by remember { mutableIntStateOf(0) }
    var isPressed by remember { mutableStateOf(false) }
    var isDragged by remember { mutableStateOf(false) }
    var held by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(motion, style.reduceMotion) {
        motion.follow(
            goal = { SwitchGoal(if (isDragged) held else if (wanted) 1f else 0f, isPressed, isDragged) },
            isCalm = style.reduceMotion,
            onFrame = { frame++ }
        )
    }

    GlassTouchLight { frame >= 0 && motion.lifted > 0f && !style.reduceTransparency }

    Spacer(
        modifier = modifier
            .toggleable(
                value = wanted,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = ::change
            )
            .then(if (enabled) Modifier else Modifier.alpha(0.4f))
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                val travel = with(GlassSwitchStyle) { (TrackWidth - ThumbWidth - (TrackHeight - ThumbHeight)).toPx() }
                awaitEachGesture {
                    // Nothing is consumed before it is a drag: taps belong to toggleable, scrolling to a parent
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var from = 0f
                    val colouredBefore = motion.isColoured
                    var hasTurned = false
                    isPressed = true
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            if (motion.isColoured != colouredBefore) hasTurned = true
                            val dx = change.position.x - down.position.x
                            if (!isDragged && abs(dx) > viewConfiguration.touchSlop) {
                                // From where the thumb is now, even if it was still on its way
                                from = motion.position - dx / travel
                                held = motion.position
                                isDragged = true
                            }
                            if (isDragged) {
                                if (change.pressed) {
                                    held = GlassSwitchMotion.resisted(from + dx / travel)
                                } else {
                                    change(GlassSwitchMotion.letGo(wanted, hasTurned, motion.isColoured))
                                }
                                change.consume()
                            }
                            if (!change.pressed) break
                        }
                    } finally {
                        isDragged = false
                        isPressed = false
                    }
                }
            }
            .layout { measurable, constraints ->
                // Whole cells, so that the resting thumb lies on the grid at both ends
                val w = cells(GlassSwitchStyle.TrackWidth.toPx(), cell).roundToInt()
                val h = GlassSwitchStyle.TouchHeight.roundToPx()
                val placeable = measurable.measure(Constraints.fixed(w, h))
                layout(w, constraints.constrainHeightTo(h)) { placeable.place(0, 0) }
            }
            .drawBehind {
                frame
                drawSwitch(motion, shader, brush, cell, tintAmount, style, hdr)
            }
    )
}

private fun Constraints.constrainHeightTo(height: Int) = height.coerceIn(minHeight, maxHeight)

private fun cells(length: Float, cell: Float) = (length / cell).roundToInt() * cell

private fun DrawScope.drawSwitch(
    motion: GlassSwitchMotion,
    shader: RuntimeShader,
    brush: ShaderBrush,
    cell: Float,
    tintAmount: Float,
    style: AccessibilityStyle,
    hdr: HdrLight
) {
    val s = GlassSwitchStyle
    val track = Size(size.width, cells(s.TrackHeight.toPx(), cell))
    val top = cells((size.height - track.height) / 2f, cell)
    val inset = cells((s.TrackHeight - s.ThumbHeight).toPx() / 2f, cell).coerceAtLeast(cell)
    val thumb = Size(cells(s.ThumbWidth.toPx(), cell), track.height - 2f * inset)
    val x = inset + (track.width - 2f * inset - thumb.width) * motion.position

    var fill = lerp(s.Off, s.On, motion.colour)
    // Solid, with an edge that does not depend on what is behind it
    if (style.increaseContrast) fill = fill.compositeOver(Color(0xFF10161F))
    val edge = if (style.increaseContrast) Color.White else Color.Transparent

    val lift = motion.lifted
    if (lift <= 0f) {
        if (style.increaseContrast) {
            drawSteppedBar(SolidColor(edge), Offset(0f, top), track, cell)
            val inner = Size(track.width - 2f * cell, track.height - 2f * cell)
            drawSteppedBar(SolidColor(fill), Offset(cell, top + cell), inner, cell)
        } else {
            drawSteppedBar(SolidColor(fill), Offset(0f, top), track, cell)
        }
        val at = Offset(cells(x, cell), top + inset)
        drawSteppedBar(SolidColor(Color.Black.copy(alpha = s.ThumbShade)), at + Offset(0f, cell), thumb, cell)
        drawSteppedBar(SolidColor(s.Thumb), at, thumb, cell)
        return
    }

    // Without transparency or motion it stays the solid thumb and only swells a little, or not at all
    val swell = if (style.reduceMotion) 0f else if (style.reduceTransparency) 0.35f * lift else lift
    val stretch = if (style.reduceMotion) 0f else s.Stretch.toPx() * motion.speed * min(lift, 1f)
    val glass = if (style.reduceTransparency) 0f else lift.coerceIn(0f, 1f)
    val split = s.HeldDispersion + (s.FastDispersion - s.HeldDispersion) * motion.speed
    shader.setFloatUniform("uTrackCenter", track.width / 2f, top + track.height / 2f)
    shader.setFloatUniform("uTrackHalf", track.width / 2f, track.height / 2f)
    shader.setFloatUniform("uLensCenter", x + thumb.width / 2f, top + track.height / 2f)
    shader.setFloatUniform(
        "uLensHalf",
        thumb.width / 2f + s.LiftX.toPx() * swell + stretch,
        thumb.height / 2f + s.LiftY.toPx() * swell - stretch / 2f
    )
    shader.setFloatUniform("uGlass", glass)
    shader.setShinePeak(hdr, isLit = glass > 0f)
    shader.setFloatUniform("uDispersion", split * glass)
    shader.setFloatUniform("uVeil", 0.02f + 0.10f * tintAmount)
    shader.setFloatUniform("uShade", s.ThumbShade)
    shader.setFloatUniform("uPixelSize", cell)
    shader.setFloatUniform("uDensity", density)
    shader.setColorUniform("uTrack", fill.toArgb())
    shader.setColorUniform("uEdge", edge.toArgb())
    shader.setColorUniform("uThumb", s.Thumb.toArgb())
    val room = cells(s.Overhang.toPx(), cell)
    drawRect(brush, Offset(-room, 0f), Size(size.width + 2f * room, size.height))
}

/**
 * The switch while its thumb is up. It knows its own track, so it needs no recording of what is
 * below. Above and below, the lens samples the track further OUT than where it is seen, which draws the
 * edge inwards; at its left and right ends further IN, which stretches the track out to the rim.
 */
internal const val GLASS_SWITCH_AGSL = """
uniform float2 uTrackCenter;  // Local px, like all lengths here
uniform float2 uTrackHalf;
uniform float2 uLensCenter;
uniform float2 uLensHalf;
uniform float uGlass;         // 0 = solid thumb, 1 = clear lens
uniform float uDispersion;    // 0.06 held .. 0.14 in fast motion
uniform float uVeil;          // Milkiness of the lens, from the transparency setting
uniform float uShade;         // Shadow under the solid thumb
uniform float uPixelSize;
uniform float uDensity;
layout(color) uniform half4 uTrack;
layout(color) uniform half4 uEdge;
layout(color) uniform half4 uThumb;
$ROUND_BOX_SDF_AGSL
float bayer2(float2 a) {
    a = floor(a);
    return fract(a.x * 0.5 + a.y * a.y * 0.75);
}

float bayer8(float2 p) {
    return bayer2(p) + 0.25 * bayer2(0.5 * p) + 0.0625 * bayer2(0.25 * p);
}

$TOUCH_SHINE_AGSL
half4 track(float2 pos) {
    float2 q = (floor(pos / uPixelSize) + 0.5) * uPixelSize;
    float d = sdRoundBoxGrad(q - uTrackCenter, uTrackHalf, uTrackHalf.y).x;
    half4 c = half4(uTrack.rgb * uTrack.a, uTrack.a);
    c = mix(c, half4(uEdge.rgb, 1.0), uEdge.a * half(step(-uPixelSize, d)));
    return c * half(step(d, 0.0));
}

half4 main(float2 fragCoord) {
    float px = uPixelSize;
    float2 cell = floor(fragCoord / px);
    float2 at = (cell + 0.5) * px;
    float2 p = at - uLensCenter;
    float R = min(uLensHalf.x, uLensHalf.y);
    float3 shape = sdRoundBoxGrad(p, uLensHalf, R);
    float depth = -shape.x;
    half solid = half(1.0 - uGlass);

    if (depth < 0.0) {
        half4 o = track(at);
        float below = sdRoundBoxGrad(p - float2(0.0, px), uLensHalf, R).x;
        // Under the solid thumb a shadow, around the lens one dark cell
        half shade = max(half(uShade * step(below, 0.0)) * solid, half(0.30 * uGlass * step(-depth, px * 1.25)));
        return half4(o.rgb * (1.0 - shade), o.a + (1.0 - o.a) * shade);
    }

    // The control is lower than 44 dp: a full bevel from both sides would leave no middle
    float bevel = 0.72 * R;
    float2 n = shape.yz;
    float u = 1.0 - clamp(depth / bevel, 0.0, 1.0);
    float shift = 0.8 * R * uGlass * u * sqrt(u);
    // 0 above and below, 1 at the ends, where the lens reaches in as the selector and the sliders do
    float sideways = 1.0 - n.y * n.y * n.y * n.y;
    float bend = shift * mix(1.0, -0.35, sideways);
    // The outermost cells reach in all the way round: a line of the track's colour that runs out of
    // the end with the track under it, along the rim, for as far as there is track further in
    float rimLine = step(depth, max(px * 1.35, uDensity * 0.9));
    bend = mix(bend, -0.45 * R * uGlass, rimLine);
    // Wavelengths part by no more than the bend itself, so there is no colour where nothing bends, and
    // none is ever bent the other way. As on the segmented pill only the caps split light, blue
    // leading at the top left and bottom right.
    float2 q = p / uLensHalf;
    float side = clamp(-3.0 * q.x * q.y, -1.0, 1.0) * n.x * n.x;
    float delta = clamp(6.0 * uDispersion * shift * side, -abs(bend), abs(bend));
    half4 r = track(at + n * (bend - delta));
    half4 g = track(at + n * bend);
    half4 b = track(at + n * (bend + delta));
    half4 rg = track(at + n * (bend - 0.5 * delta));
    half4 gb = track(at + n * (bend + 0.5 * delta));
    // Five samples, so that the colours run into each other
    half3 cover = half3(0.6 * r.a + 0.4 * rg.a, 0.4 * g.a + 0.3 * (rg.a + gb.a), 0.6 * b.a + 0.4 * gb.a);
    half3 light = half3(0.6 * r.r + 0.4 * rg.r, 0.4 * g.g + 0.3 * (rg.g + gb.g), 0.6 * b.b + 0.4 * gb.b);
    half hi = max(cover.r, max(cover.g, cover.b));
    half lo = min(cover.r, min(cover.g, cover.b));
    // Where they disagree show light, not a missing channel
    light = mix(light, cover, 0.6 * (hi - lo));
    half4 o = half4(light, max((cover.r + cover.g + cover.b) / 3.0, lo));

    half veil = half(uVeil * uGlass);
    o = half4(half3(0.80, 0.90, 1.0) * veil, veil) + o * (1.0 - veil);

    // Light from the top left, and a weaker answer at the bottom right
    float lobe = pow(max(dot(n, float2(-0.70710678)), 0.0), 5.0) + 0.6 * pow(max(dot(n, float2(0.70710678)), 0.0), 5.0);
    float lit = floor(lobe * 4.0 + bayer8(cell)) / 4.0;
    float c0 = rimLine;
    float c1 = step(depth, max(px * 2.6, uDensity * 1.8)) - c0;
    half rim = half((c0 * (0.24 + 0.56 * lit) + c1 * 0.18 * lit) * uGlass);
    o = half4(half3(0.95, 0.98, 1.0) * rim, rim) + o * (1.0 - rim);
    if (uShinePeak > 1.0) {
        // The lens is under the finger or has just left it
        float light = floor(uGlass * 32.0 + bayer8(cell)) / 32.0;
        o = touchShineOver(o, light, lensEdge(depth, R, c0, lit));
    }

    return half4(uThumb.rgb, 1.0) * solid + o * (1.0 - solid);
}
"""
