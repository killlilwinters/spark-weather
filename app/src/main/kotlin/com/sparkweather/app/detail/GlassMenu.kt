package com.sparkweather.app.detail

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.shaders.GlassMenuMotion
import com.sparkweather.core.shaders.GlassMenuPlace
import com.sparkweather.core.shaders.GlassMenuTouch
import com.sparkweather.core.shaders.LocalAccessibilityStyle
import com.sparkweather.core.shaders.MenuButtonGlass
import com.sparkweather.core.shaders.PixelGlassMenuStage
import com.sparkweather.core.shaders.rememberGlassMenuLayers
import kotlin.math.max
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

/**
 * Liquid Glass menu that grows out of the trigger of [menu]; taps outside and back close it.
 *
 * It keeps itself on screen until it is back in the trigger and only then calls [onDismiss], so drop
 * it from there. A new [spec] opens it again, even half way back.
 */
@Composable
internal fun GlassMenuOverlay(
    menu: OpenMenu,
    spec: MenuSpec,
    glass: SheetGlass,
    onDismiss: () -> Unit
) = key(menu) {
    val trigger = menu.trigger
    val button = trigger.glass
    val morph = menu.morph
    val accessibility = LocalAccessibilityStyle.current
    morph.isCalm = accessibility.reduceMotion
    var isClosing by remember(spec) { mutableStateOf(false) }
    val dismiss by rememberUpdatedState(onDismiss)
    BackHandler(enabled = !isClosing) { isClosing = true }

    LaunchedEffect(spec, isClosing) {
        if (isClosing) morph.close() else morph.open()
        var last = withFrameNanos { it }
        var isFirst = true
        while (!morph.isSettled) {
            withFrameNanos { now ->
                // A frame that took too long is not made up for by a jump
                morph.advance(morph.stepFor((now - last) / 1e9f, isFirst))
                last = now
                isFirst = false
            }
        }
        if (isClosing) dismiss()
    }

    val origin = glass.origin()
    val density = LocalDensity.current.density
    val layers = rememberGlassMenuLayers()
    val touch = remember { GlassMenuTouch() }
    touch.isCalm = accessibility.reduceMotion
    LaunchedEffect(touch, density) {
        snapshotFlow { touch.isMoving }.collect { isMoving ->
            if (!isMoving) return@collect
            var last = withFrameNanos { it }
            while (touch.isMoving) {
                withFrameNanos { now ->
                    touch.advance(((now - last) / 1e9f).coerceAtMost(GlassMenuMotion.LongestStepSeconds), density)
                    last = now
                }
            }
        }
    }
    var place by remember { mutableStateOf<GlassMenuPlace?>(null) }
    val held = remember { HeldPlace() }
    val choose = { index: Int ->
        isClosing = true
        spec.onSelect(index)
    }

    val closeMenuCd = stringResource(R.string.menu_close_cd)
    Layout(
        content = {
            MenuRows(
                spec = spec,
                isEnabled = !isClosing,
                gesture = trigger.gesture,
                touch = touch,
                overlayOrigin = origin,
                onChoose = choose,
                modifier = Modifier.width(MenuWidth).recordOnly(layers.rows)
            )
            Box(
                contentAlignment = Alignment.Center,
                content = trigger.content,
                modifier = Modifier.clearAndSetSemantics { }.recordOnly(layers.glyph)
            )
            PixelGlassMenuStage(
                morph = morph,
                // Set while measuring and read while drawing, so the first frame already has it
                place = { place },
                layers = layers,
                touch = touch,
                backdrop = glass.layer,
                pixelSizePx = glass.pixelSizePx,
                tintAmount = glass.tintAmount,
                button = button?.let {
                    MenuButtonGlass(it.cornerRadius.value * density, it.tint, it.tintAmount, it.maxLuma, it.softnessPx)
                }
            )
        },
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isClosing) {
                    // On its way out it is only a picture
                    Modifier
                } else {
                    Modifier
                        .semantics { contentDescription = closeMenuCd }
                        .clickable(interactionSource = null, indication = null) { isClosing = true }
                        // Drags on or around the menu must not pull the sheet down underneath it
                        .nestedScroll(SwallowScroll)
                        .draggable(rememberDraggableState { }, Orientation.Vertical)
                }
            )
    ) { measurables, constraints ->
        val margin = 12.dp.roundToPx()
        // Every row is measured before the first frame, so the droplet knows where it is going
        val rows = measurables[0].measure(
            constraints.copy(
                minWidth = 0,
                minHeight = 0,
                maxWidth = constraints.maxWidth - 2 * margin,
                maxHeight = constraints.maxHeight - 2 * margin
            )
        )
        val anchor = trigger.bounds.translate(-origin)
        val glyph = measurables[1].measure(
            Constraints.fixed(anchor.width.roundToInt(), anchor.height.roundToInt())
        )
        if (!isClosing) {
            val x = (anchor.right.roundToInt() - rows.width)
                .coerceIn(margin, constraints.maxWidth - rows.width - margin)
            val fitsBelow = anchor.top + rows.height <= constraints.maxHeight - margin
            val y = (if (fitsBelow) anchor.top.roundToInt() else anchor.bottom.roundToInt() - rows.height)
                .coerceIn(margin, constraints.maxHeight - rows.height - margin)
            held.fromCorner = Offset(x.toFloat(), y.toFloat()) - anchor.topRight
        }
        val bounds = IntSize(constraints.maxWidth, constraints.maxHeight)
        val now = GlassMenuPlace.of(
            button = anchor,
            menu = Rect(anchor.topRight + held.fromCorner, Size(rows.width.toFloat(), rows.height.toFloat())),
            bounds = bounds,
            cell = glass.pixelSizePx,
            density = density,
            isPulled = touch.needsRoom
        )
        touch.place = now
        if (now != place) place = now
        val stage = measurables[2].measure(Constraints.fixed(now.atlasSize.width, now.atlasSize.height))

        layout(bounds.width, bounds.height) {
            // While it closes only their picture is needed, and they would take the touches of the button
            // below, which open the menu again
            rows.place(if (isClosing) -2 * rows.width else now.menu.left.roundToInt(), now.menu.top.roundToInt())
            glyph.place(anchor.left.roundToInt(), anchor.top.roundToInt())
            stage.place(now.stage.left, now.stage.top)
        }
    }
}

/** From the button's top right corner to the menu. A closing menu follows a button that scrolls away. */
private class HeldPlace {
    var fromCorner = Offset.Zero
}

/** Draws into [layer] instead of on screen. */
private fun Modifier.recordOnly(layer: GraphicsLayer) = drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
}

/** The labels alone, without glass. They are drawn by the glass, which bends them while it moves. */
@Composable
private fun MenuRows(
    spec: MenuSpec,
    isEnabled: Boolean,
    gesture: MenuGesture,
    touch: GlassMenuTouch,
    overlayOrigin: Offset,
    onChoose: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scroll = rememberScrollState()
    val rows = remember(spec) { arrayOfNulls<Rect>(spec.items.size) }
    var held by remember(spec) { mutableIntStateOf(-1) }
    var columnOrigin by remember { mutableStateOf(Offset.Zero) }
    val choose by rememberUpdatedState(onChoose)
    val currentOverlay by rememberUpdatedState(overlayOrigin)
    val view = LocalView.current
    val lightInset = with(LocalDensity.current) { RowInset.toPx() }
    val endPadding = with(LocalDensity.current) { EndPadding.toPx() }

    /** The row at [position], or the nearest one over a gap: the light never goes out on its way down. */
    fun rowAt(position: Offset): Int {
        val menu = touch.place?.menu ?: return -1
        if (!menu.contains(position)) return -1
        val y = position.y - (columnOrigin - currentOverlay).y
        return rows.indices.minByOrNull { rows[it]?.let { row -> max(row.top - y, y - row.bottom) } ?: Float.MAX_VALUE } ?: -1
    }

    /** The finger is at [position], in px of the overlay. */
    fun hold(position: Offset, announce: Boolean) {
        touch.moveTo(position)
        // Rows are found where they are seen, so in a stretched menu they lie elsewhere
        val row = rowAt(touch.atRest(position))
        if (announce && row != held && row >= 0) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        val bounds = rows.getOrNull(row)
        val menu = touch.place?.menu
        if (row != held && bounds != null && menu != null) {
            touch.lightUp(bounds.translate(columnOrigin - currentOverlay - menu.topLeft).deflated(across = lightInset))
        }
        held = row
    }
    fun letGo() {
        touch.release()
        held = -1
    }

    // The press that opened the menu goes on here once it has left where it started
    val slop = with(LocalDensity.current) { SlideSlop.toPx() }
    LaunchedEffect(spec, gesture, isEnabled) {
        if (!isEnabled) {
            touch.release()
            return@LaunchedEffect
        }
        var start: Offset? = null
        var hasSlid = false
        snapshotFlow { gesture.finger }.collect { finger ->
            if (finger != null) {
                val from = start ?: finger.also { start = it }
                if (!hasSlid) hasSlid = (finger - from).getDistance() > slop
                if (hasSlid) hold(finger - currentOverlay, announce = true)
            } else {
                if (hasSlid && held >= 0) choose(held)
                start = null
                hasSlid = false
                letGo()
            }
        }
    }

    val glow by animateFloatAsState(
        targetValue = if (held >= 0) 1f else 0f,
        animationSpec = tween(durationMillis = if (held >= 0) 70 else 220),
        label = "menuGlow"
    )
    LaunchedEffect(touch) { snapshotFlow { glow }.collect { touch.glow = it } }

    Column(
        modifier = modifier
            .verticalScroll(scroll)
            .onGloballyPositioned { columnOrigin = it.positionInRoot() }
            .then(
                if (!isEnabled) Modifier else Modifier.pointerInput(spec) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        hold(columnOrigin - currentOverlay + down.position, announce = false)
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
                                    hold(columnOrigin - currentOverlay + change.position, announce = true)
                                    change.consume()
                                }
                            }
                        } finally {
                            letGo()
                        }
                    }
                }
            )
            .padding(vertical = EndPadding)
    ) {
        spec.items.forEachIndexed { index, item ->
            if (item.dividerBefore) {
                Box(Modifier.padding(start = 24.dp, end = 24.dp, top = 5.dp, bottom = 5.dp)) { PixelDivider() }
            }
            MenuRow(
                item = item,
                isSelected = index == spec.selected,
                modifier = Modifier
                    // Measured within the column, so the whole width counts as the row. Its parent starts
                    // below the padding, the finger and the light above it
                    .onPlaced { rows[index] = it.boundsInParent().translate(0f, endPadding) }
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
private fun MenuRow(item: MenuItem, isSelected: Boolean, modifier: Modifier = Modifier) {
    val typo = PixelTheme.typography
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = RowInset + 11.dp, vertical = 9.dp),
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
                Text(text = item.subtitle, style = typo.caption.copy(color = DetailColors.Muted))
            }
        }
    }
}

private fun Rect.deflated(across: Float) = Rect(left + across, top, right - across, bottom)

/** From the edge of the menu to the light on a row. */
private val RowInset = 9.dp

/** Above the first row and below the last. */
private val EndPadding = 9.dp
private val MenuWidth = 236.dp

/** How far the opening press must move before it starts to choose. */
private val SlideSlop = 14.dp
