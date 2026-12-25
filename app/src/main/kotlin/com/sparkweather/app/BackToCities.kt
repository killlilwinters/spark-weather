package com.sparkweather.app

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.shaders.FreezableGlassCircleButton
import com.sparkweather.core.shaders.GlassIce

/** Place and size of the button; its middle is level with the "..." of the list it leads to. */
internal object BackButton {
    val Size = 44.dp
    val Side = 16.dp
    val Top = 18.dp
}

/** The glass "<" at the top left of a city that was opened from the list. */
@Composable
internal fun BackToCitiesButton(ice: GlassIce?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FreezableGlassCircleButton(
        ice = ice,
        size = BackButton.Size,
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = "Back to your cities" }
    ) {
        PixelTinyIcon(type = "chevron_down", modifier = Modifier.size(20.dp).rotate(90f))
    }
}

/**
 * Calls [onTouch] when a tap here ends or a drag begins, without taking anything from whatever the
 * finger is on.
 */
@Composable
internal fun Modifier.onTouch(onTouch: () -> Unit): Modifier {
    val current by rememberUpdatedState(onTouch)
    return pointerInput(Unit) {
        awaitEachGesture {
            val start = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.first()
                if (change.pressed && (change.position - start).getDistance() < viewConfiguration.touchSlop) continue
                current()
                break
            }
        }
    }
}
