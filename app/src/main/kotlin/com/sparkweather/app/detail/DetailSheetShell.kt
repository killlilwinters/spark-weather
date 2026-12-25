package com.sparkweather.app.detail

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.sparkweather.core.shaders.LocalAccessibilityStyle
import com.sparkweather.core.shaders.drawIn
import com.sparkweather.core.shaders.rememberLightSurface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Position of the sheet. [hidden] is the fraction of its height it is pushed down: 0 = fully open,
 * 1 = gone. It is read only in layout and draw lambdas, so dragging never recomposes.
 */
@Stable
internal class DetailSheetState(private val scope: CoroutineScope) {
    var hidden by mutableFloatStateOf(1f)
        private set

    /** Reduce Motion: opening and closing fade in place. A finger still drags the sheet. */
    var reduceMotion = false

    var isFading by mutableStateOf(false)
        private set

    var heightPx = 1f
    var dismissVelocityPx = 2000f
    var onDismiss: () -> Unit = {}

    private var job: Job? = null
    /** Where the running animation is headed, if one is running. */
    var target: Float? = null
        private set

    val isMoving: Boolean get() = job?.isActive == true

    /** True while nothing of the app behind can be seen except the strip above the sheet. */
    val isCovering: Boolean by derivedStateOf { hidden <= 0f }

    /** Moves with the finger; returns how much of [deltaPx] the sheet used. */
    fun dragBy(deltaPx: Float): Float {
        stop()
        isFading = false
        val before = hidden
        hidden = (before + deltaPx / heightPx).coerceIn(0f, 1f)
        return (hidden - before) * heightPx
    }

    fun stop() {
        job?.cancel()
        job = null
        target = null
    }

    /** Finger up: keep going down on a flick or a long pull, otherwise spring back. */
    fun release(velocityPx: Float) {
        if (hidden <= 0f) return
        val dismiss = velocityPx > dismissVelocityPx ||
            (velocityPx > -dismissVelocityPx && hidden > DISMISS_FRACTION)
        animateTo(if (dismiss) 1f else 0f, velocityPx)
        if (dismiss) onDismiss()
    }

    fun animateTo(goal: Float, velocityPx: Float = 0f, onFinished: () -> Unit = {}) {
        // A close already under way keeps its momentum rather than restarting from rest
        if (target == goal && isMoving && velocityPx == 0f) {
            job?.invokeOnCompletion { cause -> if (cause == null) onFinished() }
            return
        }
        job?.cancel()
        target = goal
        // Only from rest at either end: a sheet already part way down is left to slide
        isFading = reduceMotion && velocityPx == 0f && (hidden <= 0f || hidden >= 1f)
        val spec: AnimationSpec<Float> = if (isFading) {
            tween(FADE_MS)
        } else {
            // The iPhone's sheet, measured opening and closing
            spring(dampingRatio = 1f, stiffness = 324f, visibilityThreshold = 0.0005f)
        }
        job = scope.launch {
            animate(
                initialValue = hidden,
                targetValue = goal,
                initialVelocity = velocityPx / heightPx,
                animationSpec = spec
            ) { value, _ -> hidden = value.coerceIn(0f, 1f) }
            hidden = goal
            onFinished()
        }
    }

    private companion object {
        const val DISMISS_FRACTION = 0.28f
        const val FADE_MS = 180
    }
}

@Composable
internal fun rememberDetailSheetState(onDismiss: () -> Unit): DetailSheetState {
    val scope = rememberCoroutineScope()
    val state = remember { DetailSheetState(scope) }
    val currentDismiss by rememberUpdatedState(onDismiss)
    state.onDismiss = { currentDismiss() }
    state.reduceMotion = LocalAccessibilityStyle.current.reduceMotion
    state.dismissVelocityPx = with(LocalDensity.current) { 750.dp.toPx() }
    return state
}

/**
 * The sheet itself: dimmed backdrop, stepped top edge, and drag to dismiss from the top of whatever
 * scrolls inside it.
 */
@Composable
internal fun DetailSheetShell(
    state: DetailSheetState,
    interactive: Boolean,
    pixelSizePx: Float,
    surface: Color = DetailColors.Sheet,
    content: @Composable BoxScope.() -> Unit
) {
    val cell = pixelSizePx.coerceAtLeast(1f)
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val connection = remember(state) { sheetScrollConnection(state) }
    val rim = if (LocalAccessibilityStyle.current.increaseContrast) ContrastRim else Rim
    val dragState = rememberDraggableState { state.dragBy(it) }
    val surfaceLayer = rememberLightSurface()

    Box(modifier = Modifier.fillMaxSize()) {
        // Never solid: the sky still shows, darker, above the open sheet
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = SCRIM * (1f - state.hidden)) }
                .then(if (interactive) Modifier.pointerInput(Unit) {} else Modifier)
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = statusBar + SheetTopGap)
                .onSizeChanged { state.heightPx = it.height.toFloat().coerceAtLeast(1f) }
                .graphicsLayer {
                    translationY = if (state.isFading) 0f else (state.hidden * size.height / cell).roundToInt() * cell
                    alpha = if (state.isFading) 1f - state.hidden else 1f
                }
                // Its own surface, so the corners can be erased from it
                .drawIn(surfaceLayer)
                .drawWithCache {
                    val insets = cornerInsets(SheetCorner.toPx(), cell)
                    onDrawWithContent {
                        drawRect(surface)
                        drawContent()
                        insets.forEachIndexed { row, inset ->
                            if (inset <= 0f) return@forEachIndexed
                            val corner = Size(inset, cell)
                            drawRect(Color.Black, Offset(0f, row * cell), corner, blendMode = BlendMode.Clear)
                            drawRect(Color.Black, Offset(size.width - inset, row * cell), corner, blendMode = BlendMode.Clear)
                        }
                        // One-cell highlight along the top edge, stepping down the corners
                        val top = insets.firstOrNull() ?: 0f
                        drawRect(rim, Offset(top, 0f), Size(size.width - 2 * top, cell))
                        for (row in 1..insets.size) {
                            val outer = insets.getOrElse(row) { 0f }
                            val step = insets[row - 1] - outer
                            if (step <= 0f) continue
                            drawRect(rim, Offset(outer, row * cell), Size(step, cell))
                            drawRect(rim, Offset(size.width - outer - step, row * cell), Size(step, cell))
                        }
                    }
                }
                .then(if (interactive) Modifier.stopSettlingOnTouch(state) else Modifier)
                .nestedScroll(connection)
                // Catches drags on the parts of the sheet that do not scroll, such as the header
                .draggable(
                    state = dragState,
                    orientation = Orientation.Vertical,
                    enabled = interactive,
                    onDragStopped = { velocity -> state.release(velocity) }
                )
                .then(if (interactive) Modifier.pointerInput(Unit) {} else Modifier)
        ) {
            CompositionLocalProvider(
                LocalOverscrollFactory provides null,
                LocalPixelCell provides cell
            ) {
                content()
            }
        }
    }
}

/**
 * A finger landing on a moving sheet catches it. If it lifts without having dragged, the sheet
 * carries on to where it was going; a drag is released by whichever gesture moved it.
 */
private fun Modifier.stopSettlingOnTouch(state: DetailSheetState): Modifier = pointerInput(state) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val goal = state.target.takeIf { state.isMoving }
        state.stop()
        val caughtAt = state.hidden
        do {
            val event = awaitPointerEvent(PointerEventPass.Final)
        } while (event.changes.any { it.pressed })
        if (state.hidden == caughtAt && caughtAt > 0f && !state.isMoving) state.animateTo(goal ?: 0f)
    }
}

private fun sheetScrollConnection(state: DetailSheetState) = object : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && state.hidden > 0f && available.y != 0f) {
            Offset(0f, state.dragBy(available.y))
        } else {
            Offset.Zero
        }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        // Only a finger pulls the sheet down; a fling reaching the top just stops
        if (source == NestedScrollSource.UserInput && available.y > 0f) {
            Offset(0f, state.dragBy(available.y))
        } else {
            Offset.Zero
        }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (state.hidden <= 0f) return Velocity.Zero
        state.release(available.y)
        return available
    }
}

/** How far the app behind an open sheet is darkened, as on the iPhone. */
private const val SCRIM = 0.45f
private val SheetTopGap = 8.dp
private val SheetCorner = 34.dp

/**
 * Behind an open sheet only the strip above it can be seen, so only that much of the app is drawn
 * while [isCovered], from [statusBar] down to the end of the sheet's rounded corners.
 */
internal fun Modifier.drawnAboveSheet(statusBar: Dp, isCovered: () -> Boolean): Modifier = drawWithContent {
    if (isCovered()) {
        clipRect(bottom = (statusBar + SheetTopGap + SheetCorner).toPx()) { this@drawWithContent.drawContent() }
    } else {
        drawContent()
    }
}

private val Rim = Color(0x30FFFFFF)
private val ContrastRim = Color(0x99FFFFFF)
