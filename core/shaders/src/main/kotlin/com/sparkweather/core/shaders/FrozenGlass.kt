package com.sparkweather.core.shaders

import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The ice on one glass button. Whoever knows the weather sets how much there is to see; it is only read
 * while drawing. [hold] is asked when a finger lands: it returns null where the glass is not frozen, and
 * otherwise what to do once the ice is broken.
 */
@Stable
class GlassIce(val seed: Int, private val hold: () -> (() -> Unit)?) {
    /** Shown over each other, each a strength and how opaque it is. One is enough except in a cross-fade. */
    var strength by mutableFloatStateOf(0f)
    var alpha by mutableFloatStateOf(1f)
    var otherStrength by mutableFloatStateOf(0f)
    var otherAlpha by mutableFloatStateOf(0f)

    /** True while the finger on the button pulls at ice and not at glass. */
    internal var isHeld by mutableStateOf(false)
        private set

    /** How far the cracks have run, 0..1. */
    internal var strain by mutableFloatStateOf(0f)
        private set

    /** Progress of the shards, 0..1; negative while there are none. */
    internal var shards by mutableFloatStateOf(-1f)
        private set
    internal var pull = Offset.Zero
        private set
    private var broken: (() -> Unit)? = null
    private var closing: Job? = null

    internal fun touch() {
        closing?.cancel()
        broken = hold()
        isHeld = broken != null
        if (isHeld) strain = 0f
    }

    /** [drag] in dp. */
    internal fun pullAt(drag: Offset) {
        pull = drag
        strain = iceStrain(hypot(drag.x, drag.y))
    }

    internal fun breakNow(scope: CoroutineScope, hasShards: Boolean) {
        val done = broken ?: return
        broken = null
        isHeld = false
        strain = 0f
        done()
        if (hasShards) scope.launch {
            animate(0f, 1f, animationSpec = tween((FrozenGlassStyle.ShardSeconds * 1000).toInt(), easing = LinearEasing)) { value, _ ->
                shards = value
            }
            shards = -1f
        }
    }

    internal fun release(scope: CoroutineScope) {
        broken = null
        isHeld = false
        if (strain > 0f) closing = scope.launch {
            animate(strain, 0f, animationSpec = tween(FrozenGlassStyle.CloseMs)) { value, _ -> strain = value }
        }
    }
}

/**
 * [PixelLiquidGlassCircleButton] that can freeze. The glass is the usual one; frost and cracks lie
 * between it and its icon, and only its give to a pull is less while it is frozen. Pulled hard enough
 * the ice breaks, and under the same finger the glass stretches as it always does. Without [ice] this is
 * the usual button and nothing else.
 */
@Composable
fun FreezableGlassCircleButton(
    ice: GlassIce?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 60.dp,
    width: Dp = size,
    content: @Composable BoxScope.() -> Unit
) {
    if (ice == null) {
        PixelLiquidGlassCircleButton(onClick = onClick, modifier = modifier, size = size, width = width, content = content)
        return
    }
    val density = LocalDensity.current.density
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val isStill = LocalAccessibilityStyle.current.reduceMotion
    val frost = remember(ice) { FrostPictures(ice.seed) }
    val cell = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    val click by rememberUpdatedState(onClick)
    val taps = remember { intArrayOf(0) }
    val tap = remember {
        {
            taps[0]++
            click()
        }
    }

    PixelLiquidGlassCircleButton(
        onClick = tap,
        size = size,
        width = width,
        yieldTo = { drag -> if (ice.isHeld) yielded(drag, density) else drag },
        modifier = modifier
            .drawWithContent {
                drawContent()
                if (ice.shards >= 0f) frost.drawShards(this, ice, cell, size / 2)
            }
            // From outside the glass, whose own coordinates move as it is pulled. Takes nothing away.
            .pointerInput(ice, isStill) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    ice.touch()
                    var strainedSince = -1L
                    var distance = 0f
                    val tapsBefore = taps[0]
                    try {
                        while (true) {
                            val waits = ice.isHeld && distance >= FrozenGlassStyle.BreaksAt
                            // A finger that holds still sends nothing, and the ice still gives in
                            val event = if (waits) {
                                withTimeoutOrNull(FRAME_MS) { awaitPointerEvent(PointerEventPass.Initial) }
                            } else {
                                awaitPointerEvent(PointerEventPass.Initial)
                            }
                            if (event != null) {
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    // The glass itself hears of it before this pass
                                    awaitPointerEvent(PointerEventPass.Final)
                                    if (isMissedTap(ice.isHeld, taps[0] != tapsBefore, distance)) click()
                                    break
                                }
                                if (!ice.isHeld) continue
                                val drag = (change.position - down.position) / density
                                distance = hypot(drag.x, drag.y)
                                val before = ice.strain
                                ice.pullAt(drag)
                                if (ice.strain <= 0f) {
                                    strainedSince = -1L
                                } else if (strainedSince < 0L) {
                                    strainedSince = System.nanoTime()
                                }
                                if (before <= 0f && ice.strain > 0f) {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                }
                            }
                            val strainedMs = if (strainedSince < 0L) 0L else (System.nanoTime() - strainedSince) / 1_000_000L
                            if (ice.isHeld && iceBreaks(distance, strainedMs)) {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                ice.breakNow(scope, hasShards = !isStill)
                            }
                        }
                    } finally {
                        ice.release(scope)
                    }
                }
            }
    ) {
        FrostLayer(Modifier.matchParentSize()) { opacity ->
            val radius = (size / 2).toPx()
            drawFrost(frost, radius, cell, ice.strength, opacity * ice.alpha)
            drawFrost(frost, radius, cell, ice.otherStrength, opacity * ice.otherAlpha)
            if (ice.strain > 0f) frost.drawCracks(this, radius, cell, ice.strain, grows = !isStill)
        }
        content()
    }
}

/** Frost on the edges of a card, over all of it: [strength] is read while drawing. See [FrozenGlassStyle.OnCards]. */
@Composable
fun FrostOnCard(seed: Int, cornerRadius: Dp, strength: () -> Float, modifier: Modifier = Modifier) {
    val frost = remember(seed) { FrostPictures(seed) }
    val cell = LocalGlassBackdrop.current?.pixelSizePx ?: 2f
    FrostLayer(modifier) { opacity ->
        drawFrost(frost, cornerRadius.toPx(), cell, strength(), opacity * FrozenGlassStyle.CardOpacity)
    }
}

@Composable
private fun FrostLayer(
    modifier: Modifier,
    draw: DrawScope.(opacity: Float) -> Unit
) {
    val opacity = if (LocalAccessibilityStyle.current.increaseContrast) FrozenGlassStyle.ContrastOpacity else FrozenGlassStyle.Opacity
    // The glass ends within its last cells, and so does what lies on it
    Spacer(modifier.drawBehind { clipRect { draw(opacity) } })
}

private const val FRAME_MS = 16L

private fun yielded(drag: Offset, density: Float): Offset {
    val distance = hypot(drag.x, drag.y)
    return if (distance < 0.001f) Offset.Zero else drag * (frozenGive(distance / density) * density / distance)
}

private fun DrawScope.drawFrost(frost: FrostPictures, radius: Float, cell: Float, strength: Float, alpha: Float) {
    if (strength <= 0f || alpha <= 0f) return
    val picture = frost.at(strength, size, cell, radius, density) ?: return
    drawImage(
        image = picture,
        srcSize = IntSize(picture.width, picture.height),
        dstSize = IntSize((picture.width * cell).roundToInt(), (picture.height * cell).roundToInt()),
        alpha = alpha.coerceAtMost(1f),
        filterQuality = FilterQuality.None
    )
}

/**
 * The frost of one piece of glass as small pictures, a pixel for each cell. Each step of strength is
 * drawn when it is first seen, and again only for another size or pixel size.
 */
internal class FrostPictures(private val seed: Int) {
    private var field: FrostField? = null
    private var cracks: IceCracks? = null
    private val steps = arrayOfNulls<ImageBitmap>(FrozenGlassStyle.Steps + 1)
    private val pieces = IceShards(seed)

    private fun fieldFor(size: Size, cell: Float, radius: Float, density: Float): FrostField? {
        if (size.width < 2f || size.height < 2f) return null
        val known = field
        if (known != null && known.cells.width == size.width && known.cells.height == size.height &&
            known.cells.cell == cell && known.cells.density == density
        ) return known
        steps.fill(null)
        cracks = null
        return FrostField(GlassCells(size.width, size.height, cell, radius, density), seed).also { field = it }
    }

    fun at(strength: Float, size: Size, cell: Float, radius: Float, density: Float): ImageBitmap? {
        val field = fieldFor(size, cell, radius, density) ?: return null
        val step = stepOf(strength)
        return steps[step] ?: Bitmap.createBitmap(
            field.colours(step / FrozenGlassStyle.Steps.toFloat()),
            field.cells.columns, field.cells.rows, Bitmap.Config.ARGB_8888
        ).asImageBitmap().also { steps[step] = it }
    }

    fun drawCracks(scope: DrawScope, radius: Float, cell: Float, strain: Float, grows: Boolean) = with(scope) {
        val field = fieldFor(size, cell, radius, density) ?: return@with
        val lines = cracks ?: IceCracks(field.cells, seed + 1).also { cracks = it }
        val square = Size(cell, cell)
        val alpha = if (grows) 1f else strain
        for (pass in 0..1) for (i in 0 until lines.count) {
            if (grows && lines.opensAt[i] > strain) break
            val x = lines.columns[i] * cell
            val y = lines.rows[i] * cell
            // A thin shade beside each crack, away from the light, or it would be lost on pale frost
            if (pass == 0) drawRect(FrozenGlassStyle.CrackShade, Offset(x + SHADE * cell, y + SHADE * cell), square, alpha)
            else drawRect(FrozenGlassStyle.CrackTone, Offset(x, y), square, alpha)
        }
    }

    fun drawShards(scope: DrawScope, ice: GlassIce, cell: Float, cornerRadius: Dp) = with(scope) {
        val field = fieldFor(size, cell, cornerRadius.toPx(), density) ?: return@with
        pieces.draw(this, field.cells, ice.shards, ice.pull)
    }

    companion object {
        private const val SHADE = 0.5f

        /** The least frost is still one step: a city just below zero shows that it is. */
        fun stepOf(strength: Float): Int = (strength * FrozenGlassStyle.Steps).roundToInt().coerceIn(1, FrozenGlassStyle.Steps)
    }
}

/** What falls when ice breaks. Every piece knows its whole way, so nothing is kept from frame to frame. */
private class IceShards(seed: Int) {
    private class Shard(val along: Float, val out: Float, val up: Float, val side: Float, val shape: Int, val tone: Color, val lasts: Float)

    private val shards = Random(seed + 2).let { random ->
        Array(FrozenGlassStyle.Shards) { i ->
            Shard(
                along = (i + 0.8f * random.nextFloat()) / FrozenGlassStyle.Shards,
                out = 14f + 38f * random.nextFloat(),
                up = 20f + 60f * random.nextFloat(),
                side = (random.nextFloat() - 0.5f) * 36f,
                shape = random.nextInt(SHAPES.size),
                tone = if (random.nextInt(3) == 0) Color(0xFFF4FBFF) else Color(0xFFC3DFF3),
                lasts = 0.6f + 0.4f * random.nextFloat()
            )
        }
    }

    /** [pull] in dp: the pieces fly a little to where the finger went. */
    fun draw(scope: DrawScope, cells: GlassCells, progress: Float, pull: Offset) = with(scope) {
        val seconds = progress * FrozenGlassStyle.ShardSeconds
        val cell = cells.cell
        val length = max(1f, hypot(pull.x, pull.y))
        // About as large at any pixel size
        val bit = max(cell, floor(SHARD_CELL_DP * density / cell) * cell)
        for (shard in shards) {
            val left = 1f - progress / shard.lasts
            if (left <= 0f) continue
            cells.edgeAt(shard.along * cells.edge)
            val x = cells.x - cells.outX * 3f * density +
                (cells.outX * shard.out + shard.side + pull.x / length * 45f) * density * seconds
            val y = cells.y - cells.outY * 3f * density +
                (cells.outY * shard.out - shard.up + pull.y / length * 25f + GRAVITY * seconds / 2f) * density * seconds
            // Fades in whole steps, like everything else here
            val alpha = floor(left.coerceAtMost(0.6f) / 0.6f * 4f + 0.99f) / 4f * 0.9f
            val shape = SHAPES[shard.shape]
            for (i in shape.indices step 2) {
                drawRect(
                    shard.tone,
                    Offset((floor(x / cell)) * cell + shape[i] * bit, (floor(y / cell)) * cell + shape[i + 1] * bit),
                    Size(bit, bit),
                    alpha
                )
            }
        }
    }

    private companion object {
        const val GRAVITY = 420f
        const val SHARD_CELL_DP = 1.8f

        /** Splinters: pairs of column and row. */
        val SHAPES = arrayOf(
            intArrayOf(0, 0),
            intArrayOf(0, 0, 1, 1),
            intArrayOf(0, 0, 1, 0, 1, 1),
            intArrayOf(0, 0, 0, 1, 1, 1, 1, 2),
            intArrayOf(0, 1, 1, 0)
        )
    }
}
