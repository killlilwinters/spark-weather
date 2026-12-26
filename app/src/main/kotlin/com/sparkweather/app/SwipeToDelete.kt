package com.sparkweather.app

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.sparkweather.app.detail.LocalPixelCell
import com.sparkweather.app.detail.pixelBackground
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.shaders.LocalAccessibilityStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The sizes of the bin behind a card, in dp, as measured on the iPhone. */
internal object SwipeBin {
    /** How far the card stands aside while the bin waits for a tap. */
    const val OPEN = 70f
    const val SIZE = 50f

    /** Between the card and the bin. */
    const val GAP = 26f

    /** The bin ends this far outside the row, nearer to the edge of the screen. */
    const val OUTSIDE = 6f

    /** The bin is seen from here on, and then grows until the card is as far as [OPEN]. */
    const val SEEN_FROM = 44f
    const val SMALLEST = 0.35f

    /** With no more of the card than this in the row, letting go deletes the city. */
    const val CARD_LEFT = 16f

    /** A flick faster than this opens or closes the bin by itself, in dp a second. */
    const val FLICK = 300f

    /** The bin's icon from either end, once it says that letting go deletes. */
    const val ICON_FROM_END = 20f

    /** How much of the bin there is, 0 to 1, with the card [shift] aside. */
    fun presence(shift: Float): Float = ((shift - SEEN_FROM) / (OPEN - SEEN_FROM)).coerceIn(0f, 1f)

    /** The bin is round until the card makes room for more. */
    fun width(shift: Float): Float = (shift + OUTSIDE - GAP).coerceAtLeast(SIZE)

    fun deletes(shift: Float, rowWidth: Float): Boolean = rowWidth > 0f && shift >= rowWidth - CARD_LEFT

    /** Whether a card let go of at [shift] stays aside. [speed] is towards the left. */
    fun staysOpen(shift: Float, speed: Float): Boolean = when {
        speed > FLICK -> true
        speed < -FLICK -> false
        else -> shift > OPEN / 2f
    }
}

/** How far one city's card is swiped aside, in dp. Read while measuring and drawing. */
@Stable
internal class CitySwipe(private val scope: CoroutineScope) {
    var shift by mutableFloatStateOf(0f)
        private set
    var rowWidth by mutableFloatStateOf(0f)
    var isHeld = false
        private set
    private var speed = 0f
    private var settling: Job? = null

    val isAside: Boolean get() = shift > 0f
    val deletes: Boolean get() = SwipeBin.deletes(shift, rowWidth)

    fun grab() {
        settling?.cancel()
        isHeld = true
    }

    fun dragBy(leftwards: Float) {
        shift = (shift + leftwards).coerceIn(0f, rowWidth)
    }

    fun letGo(speed: Float) {
        isHeld = false
        this.speed = speed
    }

    fun settle(goal: Float, isCalm: Boolean, then: () -> Unit = {}) {
        settling?.cancel()
        val from = speed
        speed = 0f
        settling = scope.launch {
            if (isCalm) shift = goal
            else animate(shift, goal, from, spring(dampingRatio = 1f, stiffness = STIFFNESS)) { value, _ ->
                shift = value.coerceAtLeast(0f)
            }
            then()
        }
    }

    private companion object {
        const val STIFFNESS = 400f
    }
}

/**
 * A row of the city list that can be swiped to the left to delete its city, with the red bin behind
 * it. [openId] is the one city whose bin is open; whoever changes it opens and closes the others.
 */
@Composable
internal fun SwipeToDelete(
    cityId: String,
    name: String,
    isEnabled: Boolean,
    openId: String?,
    onOpen: (String?) -> Unit,
    onDelete: () -> Unit,
    pixelSizePx: Float,
    modifier: Modifier = Modifier,
    row: @Composable (Modifier) -> Unit
) {
    val scope = rememberCoroutineScope()
    val swipe = remember(cityId) { CitySwipe(scope) }
    val density = LocalDensity.current.density
    val isCalm = LocalAccessibilityStyle.current.reduceMotion
    val view = LocalView.current
    val isOpen = openId == cityId
    LaunchedEffect(swipe, isOpen) {
        if (swipe.isHeld) return@LaunchedEffect
        if (isOpen) swipe.settle(SwipeBin.OPEN, isCalm) else if (swipe.isAside) swipe.settle(0f, isCalm)
    }
    fun delete() = swipe.settle(swipe.rowWidth + CityCardSidePadding.value, isCalm) {
        onOpen(null)
        onDelete()
    }

    Box(
        modifier = modifier
            .draggable(
                state = rememberDraggableState { delta ->
                    val before = swipe.deletes
                    swipe.dragBy(-delta / density)
                    if (swipe.deletes != before) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                },
                orientation = Orientation.Horizontal,
                enabled = isEnabled,
                onDragStarted = {
                    swipe.grab()
                    onOpen(cityId)
                },
                onDragStopped = { velocity ->
                    val speed = -velocity / density
                    swipe.letGo(speed)
                    when {
                        swipe.deletes -> delete()
                        SwipeBin.staysOpen(swipe.shift, speed) -> swipe.settle(SwipeBin.OPEN, isCalm)
                        else -> {
                            onOpen(null)
                            swipe.settle(0f, isCalm)
                        }
                    }
                }
            )
            .layout { measurable, constraints ->
                swipe.rowWidth = constraints.maxWidth / density
                val box = measurable.measure(constraints)
                layout(box.width, box.height) { box.place(0, 0) }
            }
    ) {
        val isAside by remember(swipe) { derivedStateOf { swipe.isAside } }
        if (isAside) Bin(swipe, name, pixelSizePx, onClick = ::delete)
        row(Modifier.graphicsLayer { translationX = -swipe.shift * density })
    }
}

@Composable
private fun Bin(swipe: CitySwipe, name: String, pixelSizePx: Float, onClick: () -> Unit) {
    val deleteCd = stringResource(R.string.locations_delete_cd, name)
    val deletes by remember(swipe) { derivedStateOf { swipe.deletes } }
    // 0 in the middle, 1 at the left end
    val iconAt by animateFloatAsState(if (deletes) 1f else 0f, spring(dampingRatio = 0.85f, stiffness = 600f), label = "bin icon")
    CompositionLocalProvider(LocalPixelCell provides pixelSizePx) {
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val width = SwipeBin.width(swipe.shift).dp.roundToPx()
                    val height = SwipeBin.SIZE.dp.roundToPx()
                    val bin = measurable.measure(Constraints.fixed(width, height))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        val right = constraints.maxWidth + SwipeBin.OUTSIDE.dp.roundToPx()
                        bin.placeWithLayer(right - width, (constraints.maxHeight - height) / 2) {
                            val presence = SwipeBin.presence(swipe.shift)
                            alpha = presence
                            scaleX = SwipeBin.SMALLEST + (1f - SwipeBin.SMALLEST) * presence
                            scaleY = scaleX
                        }
                    }
                }
                .pixelBackground(BinRed, (SwipeBin.SIZE / 2).dp)
                .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = deleteCd }
        ) {
            Box(
                Modifier.fillMaxSize().layout { measurable, constraints ->
                    val icon = measurable.measure(Constraints())
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        val middle = constraints.maxWidth / 2f
                        val x = middle + (SwipeBin.ICON_FROM_END.dp.toPx() - middle) * iconAt
                        icon.place((x - icon.width / 2f).roundToInt(), (constraints.maxHeight - icon.height) / 2)
                    }
                }
            ) {
                PixelTinyIcon(type = "trash", tint = Color.White, modifier = Modifier.size(22.dp))
            }
        }
    }
}

private val BinRed = Color(0xFFEE4046)
