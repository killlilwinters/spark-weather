package com.sparkweather.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.sparkweather.core.shaders.LocalAccessibilityStyle
import kotlin.math.roundToInt

/**
 * How far the city list has gone into edit mode, for all that changes with it: the cards get lower
 * and make room at both sides, the controls come in from the edges of the screen, and "..." turns
 * into a check mark. Measured on the iPhone. Read it while measuring and drawing, not in composition.
 */
@Stable
internal class EditMotion {
    private val progress = Animatable(0f)
    private var isCalm by mutableStateOf(false)
    private var isWanted by mutableStateOf(false)

    /** 0 is the plain list, 1 is edit mode. */
    val shown: Float get() = progress.value

    /** The same for what takes up room. Under Reduce Motion nothing moves, and only the controls fade. */
    val room: Float get() = if (isCalm) (if (isWanted) 1f else 0f) else progress.value

    val hasControls: Boolean get() = isWanted || room > 0f

    /** [isSeen]: out of sight the list is simply as it should be. */
    suspend fun goTo(isEditing: Boolean, isCalm: Boolean, isSeen: Boolean) {
        this.isCalm = isCalm
        isWanted = isEditing
        val goal = if (isEditing) 1f else 0f
        when {
            !isSeen -> progress.snapTo(goal)
            isCalm -> progress.animateTo(goal, tween(CALM_MS))
            else -> progress.animateTo(goal, spring(dampingRatio = 1f, stiffness = STIFFNESS))
        }
    }

    companion object {
        /** Fitted to the recording: two thirds of the way after 0.1 s, there after a quarter of a second. */
        private const val STIFFNESS = 580f
        private const val CALM_MS = 180

        /** Low enough for the name, the time and the temperature, and nothing below them. */
        val CardHeight = 70.dp

        /** What a card gives up at each side. */
        val Room = 36.dp

        /** Where the controls come from, beside their place: just outside the screen. */
        val Slide = 48.dp
    }
}

@Composable
internal fun rememberEditMotion(isEditing: Boolean, isSeen: () -> Boolean): EditMotion {
    val motion = remember { EditMotion() }
    val isCalm = LocalAccessibilityStyle.current.reduceMotion
    LaunchedEffect(isEditing, isCalm) { motion.goTo(isEditing, isCalm, isSeen()) }
    return motion
}

/** The height of a city's row, on its way between the whole card and the low one of edit mode. */
internal fun Modifier.cityRowHeight(motion: EditMotion): Modifier = layout { measurable, constraints ->
    val height = lerp(CityCardHeight, EditMotion.CardHeight, motion.room).roundToPx()
    val row = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
    layout(row.width, height) { row.place(0, 0) }
}

/**
 * The room a control takes beside a card. The control itself is larger, for the finger: it reaches
 * from the card to the edge of the screen.
 */
internal fun Modifier.editSlot(motion: EditMotion, isAtStart: Boolean): Modifier = layout { measurable, constraints ->
    val full = EditControlWidth.roundToPx()
    val side = CityCardSidePadding.roundToPx()
    val control = measurable.measure(constraints.copy(minWidth = full, maxWidth = full))
    val room = (EditMotion.Room.toPx() * motion.room).roundToInt()
    layout(room, control.height) {
        val slide = (EditMotion.Slide.toPx() * (1f - motion.room)).roundToInt()
        control.placeWithLayer(if (isAtStart) -side - slide else room + side + slide - full, 0) {
            alpha = motion.shown
        }
    }
}
