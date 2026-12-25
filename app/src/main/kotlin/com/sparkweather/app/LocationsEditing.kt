package com.sparkweather.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.LocationList
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.shaders.GlassTouchState
import com.sparkweather.core.shaders.PixelLiquidGlassControl
import com.sparkweather.core.shaders.trackGlassTouch

/** Width of the delete button and of the drag handle beside a card in edit mode. */
internal val EditControlWidth = 44.dp

/**
 * A card being dragged to a new position. While the finger is down the order lives here, so that
 * each swap takes effect at once; it is committed when the finger lifts.
 */
@Stable
internal class ReorderState(private val listState: LazyListState) {
    var draggingId by mutableStateOf<String?>(null)
        private set
    var order by mutableStateOf<List<SavedLocation>?>(null)
        private set

    /** How far the dragged card is from its slot, in pixels. */
    var offsetPx by mutableFloatStateOf(0f)
        private set

    /** Distance from one card to the next. */
    var slotPx = 1f

    fun start(id: String, locations: List<SavedLocation>) {
        draggingId = id
        order = locations
        offsetPx = 0f
    }

    fun dragBy(deltaPx: Float) {
        offsetPx += deltaPx
        while (true) {
            val list = order ?: return
            val index = list.indexOfFirst { it.id == draggingId }
            val step = when {
                offsetPx > slotPx / 2 -> 1
                offsetPx < -slotPx / 2 -> -1
                else -> return
            }
            val moved = LocationList.move(list, index, index + step)
            if (moved === list) {
                // At an end of the list the card only gives a little
                offsetPx = offsetPx.coerceIn(-slotPx / 2, slotPx / 2)
                return
            }
            // Without this the list would follow the first visible card to its new place
            listState.requestScrollToItem(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            order = moved
            offsetPx -= step * slotPx
        }
    }

    /** Ends the drag and returns the order to keep. */
    fun finish(): List<SavedLocation>? {
        val result = order
        draggingId = null
        order = null
        offsetPx = 0f
        return result
    }

    /** Scrolls the list while a card is held against its top or bottom. */
    suspend fun autoScroll(stepPx: Float) {
        while (true) {
            withFrameNanos { }
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.key == draggingId } ?: continue
            val top = item.offset + offsetPx
            val delta = when {
                top < 0f -> -stepPx
                top + item.size > info.viewportEndOffset - info.afterContentPadding -> stepPx
                else -> continue
            }
            val scrolled = listState.scrollBy(delta)
            if (scrolled != 0f) dragBy(scrolled)
        }
    }
}

@Composable
internal fun rememberReorderState(listState: LazyListState): ReorderState {
    val state = remember(listState) { ReorderState(listState) }
    val stepPx = with(LocalDensity.current) { 6.dp.toPx() }
    LaunchedEffect(state.draggingId) {
        if (state.draggingId != null) state.autoScroll(stepPx)
    }
    return state
}

/** The handle that drags a card. Screen readers get "move up" and "move down" instead. */
@Composable
internal fun DragHandle(
    location: SavedLocation,
    locations: List<SavedLocation>,
    reorder: ReorderState,
    onCommit: (List<SavedLocation>) -> Unit
) {
    val latest by rememberUpdatedState(locations)
    val commit by rememberUpdatedState(onCommit)
    val strings = rememberAppStrings()
    val displayName = strings.displayLocationName(location)
    val reorderCd = stringResource(R.string.locations_reorder_cd, displayName)
    val moveUpLabel = stringResource(R.string.locations_move_up)
    val moveDownLabel = stringResource(R.string.locations_move_down)
    fun moveBy(step: Int): Boolean {
        val index = latest.indexOfFirst { it.id == location.id }
        commit(LocationList.move(latest, index, index + step))
        return true
    }
    Box(
        modifier = Modifier
            .width(EditControlWidth)
            .fillMaxHeight()
            .semantics {
                contentDescription = reorderCd
                customActions = listOf(
                    CustomAccessibilityAction(moveUpLabel) { moveBy(-1) },
                    CustomAccessibilityAction(moveDownLabel) { moveBy(1) }
                )
            }
            .pointerInput(location.id) {
                detectDragGestures(
                    onDragStart = { reorder.start(location.id, latest) },
                    onDragEnd = { reorder.finish()?.let { commit(it) } },
                    onDragCancel = { reorder.finish()?.let { commit(it) } }
                ) { change, amount ->
                    change.consume()
                    reorder.dragBy(amount.y)
                }
            },
        contentAlignment = Alignment.CenterEnd
    ) {
        PixelTinyIcon(type = "drag", tint = PixelWeatherPalette.TextSecondary, modifier = Modifier.size(22.dp))
    }
}

/** What the edit controls refract: they stand on the list, so not the scene that contains them. */
internal class ListBackdrop(val layer: GraphicsLayer, val pixelSizePx: Float, val tintAmount: Float)

/** Asks to delete; a second tap on the red bin that appears does it. */
@Composable
internal fun RemoveButton(name: String, backdrop: ListBackdrop, onClick: () -> Unit) {
    val touch = remember { GlassTouchState() }
    val removeCd = stringResource(R.string.locations_remove_cd, name)
    Box(
        modifier = Modifier
            .width(EditControlWidth)
            .fillMaxHeight()
            .trackGlassTouch(touch)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .semantics { contentDescription = removeCd },
        contentAlignment = Alignment.CenterStart
    ) {
        DeleteGlass(touch, backdrop, Modifier.size(28.dp)) {
            PixelTinyIcon(type = "minus", tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
internal fun ConfirmDeleteButton(name: String, backdrop: ListBackdrop, onClick: () -> Unit) {
    val touch = remember { GlassTouchState() }
    val deleteCd = stringResource(R.string.locations_delete_cd, name)
    Box(
        modifier = Modifier
            .width(EditControlWidth)
            .fillMaxHeight()
            .trackGlassTouch(touch)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .semantics { contentDescription = deleteCd },
        contentAlignment = Alignment.CenterEnd
    ) {
        DeleteGlass(touch, backdrop, Modifier.size(38.dp)) {
            PixelTinyIcon(type = "trash", tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

/** Red all the way through: only the rim, the light in it and its give say that it is glass. */
@Composable
private fun DeleteGlass(
    touch: GlassTouchState,
    backdrop: ListBackdrop,
    modifier: Modifier,
    content: @Composable BoxScope.() -> Unit
) = PixelLiquidGlassControl(
    touch = touch,
    customTint = DeleteRed,
    maxLumaSdr = 0.42f,
    frostRadius = 0.dp,
    specularBoost = 1.5f,
    pressGrowth = 0.12f,
    customBackdropLayer = backdrop.layer,
    customBackdropRootOrigin = Offset.Zero,
    pixelSizePxOverride = backdrop.pixelSizePx,
    tintAmountOverride = backdrop.tintAmount,
    modifier = modifier,
    content = content
)

private val DeleteRed = Color(0xE6EE4046)
