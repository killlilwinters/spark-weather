package com.sunsetweather.app.detail

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelTinyIcon
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.shaders.PixelLiquidGlassPanel
import kotlin.math.roundToInt

internal class MenuItem(
    val label: String,
    val subtitle: String? = null,
    val icon: String? = null,
    /** Short text standing in for the icon, such as "°C". */
    val glyph: String? = null,
    /** Starts a new group. */
    val dividerBefore: Boolean = false
)

/** A menu to open beside [anchor] (root coordinates). */
internal class MenuSpec(
    val anchor: Rect,
    val items: List<MenuItem>,
    val selected: Int,
    val onSelect: (Int) -> Unit
)

/** What a piece of glass on the sheet refracts, and the user's glass settings. */
internal class SheetGlass(
    val layer: GraphicsLayer,
    val origin: () -> Offset,
    val pixelSizePx: Float,
    val tintAmount: Float
)

private val SwallowScroll = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available

    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
}

/** Liquid Glass dropdown over the sheet; taps outside and back close it. */
@Composable
internal fun GlassMenuOverlay(spec: MenuSpec, glass: SheetGlass, onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    val appear = remember(spec) { Animatable(0f) }
    LaunchedEffect(spec) { appear.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 600f)) }
    val origin = glass.origin()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(interactionSource = null, indication = null, onClick = onDismiss)
            // Drags on or around the menu must not pull the sheet down underneath it
            .nestedScroll(SwallowScroll)
            .draggable(rememberDraggableState { }, Orientation.Vertical)
    ) {
        val opensUp = remember(spec) { BooleanArray(1) }
        Layout(
            content = {
                Box(
                    modifier = Modifier.graphicsLayer {
                        val t = appear.value
                        alpha = t.coerceIn(0f, 1f)
                        scaleX = 0.6f + 0.4f * t
                        scaleY = 0.6f + 0.4f * t
                        transformOrigin = TransformOrigin(1f, if (opensUp[0]) 1f else 0f)
                    }
                ) { MenuPanel(spec, glass, onDismiss) }
            }
        ) { measurables, constraints ->
            val margin = 12.dp.roundToPx()
            val panel = measurables.single().measure(
                constraints.copy(
                    minWidth = 0,
                    minHeight = 0,
                    maxWidth = constraints.maxWidth - 2 * margin,
                    maxHeight = constraints.maxHeight - 2 * margin
                )
            )
            layout(constraints.maxWidth, constraints.maxHeight) {
                val anchor = spec.anchor.translate(-origin)
                val x = (anchor.right.roundToInt() - panel.width)
                    .coerceIn(margin, constraints.maxWidth - panel.width - margin)
                val fitsBelow = anchor.top + panel.height <= constraints.maxHeight - margin
                opensUp[0] = !fitsBelow
                val y = if (fitsBelow) anchor.top.roundToInt() else anchor.bottom.roundToInt() - panel.height
                panel.place(x, y.coerceIn(margin, constraints.maxHeight - panel.height - margin))
            }
        }
    }
}

@Composable
private fun MenuPanel(spec: MenuSpec, glass: SheetGlass, onDismiss: () -> Unit) {
    PixelLiquidGlassPanel(
        cornerRadius = 32.dp,
        customBackdropLayer = glass.layer,
        customBackdropRootOrigin = glass.origin(),
        pixelSizePxOverride = glass.pixelSizePx,
        tintAmountOverride = glass.tintAmount,
        modifier = Modifier.width(236.dp)
    ) {
        MenuRows(spec) { index ->
            onDismiss()
            spec.onSelect(index)
        }
    }
}

/** The labels alone, without glass, so that they can move apart from it. */
@Composable
private fun MenuRows(spec: MenuSpec, onChoose: (Int) -> Unit) {
    val scroll = rememberScrollState()
    val rows = remember(spec) { arrayOfNulls<Rect>(spec.items.size) }
    var held by remember(spec) { mutableIntStateOf(-1) }
    val choose by rememberUpdatedState(onChoose)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(scroll)
            .pointerInput(spec) {
                fun rowAt(position: Offset) = rows.indexOfFirst { it?.contains(position) == true }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    held = rowAt(down.position)
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                if (held >= 0) choose(held)
                                break
                            }
                            // In a menu too long for the screen a drag scrolls instead
                            if (scroll.maxValue > 0) {
                                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                            } else {
                                held = rowAt(change.position)
                                change.consume()
                            }
                        }
                    } finally {
                        held = -1
                    }
                }
            }
            .padding(vertical = 9.dp)
    ) {
        spec.items.forEachIndexed { index, item ->
            if (item.dividerBefore) {
                Box(Modifier.padding(start = 24.dp, end = 24.dp, top = 5.dp, bottom = 5.dp)) { PixelDivider() }
            }
            MenuRow(
                item = item,
                isSelected = index == spec.selected,
                isHeld = index == held,
                modifier = Modifier
                    // Measured within the column, so the whole width counts as the row
                    .onPlaced { rows[index] = it.boundsInParent() }
                    .semantics(mergeDescendants = true) {
                        role = Role.Button
                        selected = index == spec.selected
                        onClick {
                            choose(index)
                            true
                        }
                    }
            )
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, isSelected: Boolean, isHeld: Boolean, modifier: Modifier = Modifier) {
    val typo = PixelTheme.typography
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 9.dp)
            .then(if (isHeld) Modifier.pixelBackground(HeldRow, 19.dp) else Modifier)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(14.dp)) {
            if (isSelected) PixelTinyIcon("check", modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.width(9.dp))
        if (item.icon != null) {
            PixelTinyIcon(item.icon, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
        } else if (item.glyph != null) {
            Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) {
                Text(text = item.glyph, style = typo.metricValue, color = PixelWeatherPalette.TextPrimary)
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = item.label, style = typo.metricValue, color = PixelWeatherPalette.TextPrimary)
            if (item.subtitle != null) {
                Text(text = item.subtitle, style = typo.caption.copy(color = PixelWeatherPalette.TextMuted))
            }
        }
    }
}

private val HeldRow = Color(0x26F0F6FF)
