package com.sunsetweather.app.detail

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
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.runtime.Stable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelTinyIcon
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.shaders.GlassMenuMorph
import com.sunsetweather.core.shaders.GlassMenuMotion
import com.sunsetweather.core.shaders.GlassMenuPlace
import com.sunsetweather.core.shaders.GlassMenuTouch
import com.sunsetweather.core.shaders.LocalAccessibilityStyle
import com.sunsetweather.core.shaders.PixelGlassMenuStage
import com.sunsetweather.core.shaders.rememberGlassMenuLayers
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

/**
 * The glass button a menu grows out of and shrinks back into. While the menu is composed it draws
 * this button itself, so the caller hides its own copy.
 */
internal class MenuTrigger(
    val cornerRadius: Dp,
    val tint: Color,
    /** Laid out at the size of [MenuSpec.anchor]. */
    val glyph: @Composable BoxScope.() -> Unit
)

/** One press that opens a menu, slides on to a row and chooses it. Shared by both ends. */
@Stable
internal class MenuGesture {
    /** The finger that opened the menu, in root coordinates, for as long as it stays down. */
    var finger by mutableStateOf<Offset?>(null)
        internal set

    /** True while the click that may end the press means nothing, as the press opened the menu itself. */
    var hasOpened = false
        internal set
}

/**
 * Lets a press on this element open its menu. A tap is left to the element's own click; held for
 * [GlassMenuMotion.HoldToOpenMs] the menu opens under the finger, which then belongs to the menu.
 */
internal fun Modifier.opensMenu(gesture: MenuGesture, enabled: Boolean = true, onOpen: () -> Unit): Modifier {
    if (!enabled) return this
    var origin = Offset.Zero
    return onGloballyPositioned { origin = it.positionInRoot() }
        .pointerInput(gesture, onOpen) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val isOver = withTimeoutOrNull(GlassMenuMotion.HoldToOpenMs) {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes
                            .firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        // Someone scrolls
                        if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                    }
                    true
                }
                if (isOver == true) return@awaitEachGesture

                gesture.hasOpened = true
                gesture.finger = origin + down.position
                onOpen()
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes
                            .firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) {
                            gesture.finger = null
                            // The element's own click, if any, comes before this pass
                            awaitPointerEvent(PointerEventPass.Final)
                            break
                        }
                        gesture.finger = origin + change.position
                    }
                } finally {
                    gesture.finger = null
                    gesture.hasOpened = false
                }
            }
        }
}

/**
 * Liquid Glass menu that grows out of [MenuSpec.anchor]; taps outside and back close it.
 *
 * It keeps itself on screen until it is back in the anchor and only then calls [onDismiss], so drop
 * it from there. A new [spec] with the same anchor opens it again, even half way back.
 */
@Composable
internal fun GlassMenuOverlay(
    spec: MenuSpec,
    glass: SheetGlass,
    trigger: MenuTrigger? = null,
    gesture: MenuGesture? = null,
    onDismiss: () -> Unit
) = key(spec.anchor) {
    val morph = remember { GlassMenuMorph() }
    val accessibility = LocalAccessibilityStyle.current
    morph.isCalm = accessibility.reduceMotion
    var isClosing by remember(spec) { mutableStateOf(false) }
    val dismiss by rememberUpdatedState(onDismiss)
    BackHandler(enabled = !isClosing) { isClosing = true }

    LaunchedEffect(spec, isClosing) {
        if (isClosing) morph.close() else morph.open()
        var last = withFrameNanos { it }
        var longest = GlassMenuMotion.FirstStepSeconds
        while (!morph.isSettled) {
            withFrameNanos { now ->
                // A frame that took too long is not made up for by a jump
                morph.advance(((now - last) / 1e9f).coerceAtMost(longest))
                last = now
                longest = GlassMenuMotion.LongestStepSeconds
            }
        }
        if (isClosing) dismiss()
    }

    val origin = glass.origin()
    val density = LocalDensity.current.density
    val layers = rememberGlassMenuLayers()
    val touch = remember { GlassMenuTouch() }
    var place by remember { mutableStateOf<GlassMenuPlace?>(null) }
    val choose = { index: Int ->
        isClosing = true
        spec.onSelect(index)
    }

    Layout(
        content = {
            MenuRows(
                spec = spec,
                isEnabled = !isClosing,
                gesture = gesture,
                touch = touch,
                overlayOrigin = origin,
                onChoose = choose,
                modifier = Modifier.width(MenuWidth).recordOnly(layers.rows)
            )
            Box(
                contentAlignment = Alignment.Center,
                content = trigger?.glyph ?: {},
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
                buttonRadiusPx = trigger?.let { it.cornerRadius.value * density },
                buttonTint = trigger?.tint ?: Color.Transparent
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
        val anchor = spec.anchor.translate(-origin)
        val glyph = measurables[1].measure(
            Constraints.fixed(anchor.width.roundToInt(), anchor.height.roundToInt())
        )
        val x = (anchor.right.roundToInt() - rows.width)
            .coerceIn(margin, constraints.maxWidth - rows.width - margin)
        val fitsBelow = anchor.top + rows.height <= constraints.maxHeight - margin
        val y = (if (fitsBelow) anchor.top.roundToInt() else anchor.bottom.roundToInt() - rows.height)
            .coerceIn(margin, constraints.maxHeight - rows.height - margin)
        val bounds = IntSize(constraints.maxWidth, constraints.maxHeight)
        val now = GlassMenuPlace.of(
            button = anchor,
            menu = Rect(Offset(x.toFloat(), y.toFloat()), Size(rows.width.toFloat(), rows.height.toFloat())),
            bounds = bounds,
            cell = glass.pixelSizePx,
            density = density
        )
        if (now != place) place = now
        val stage = measurables[2].measure(Constraints.fixed(now.atlasSize.width, now.atlasSize.height))

        layout(bounds.width, bounds.height) {
            rows.place(now.menu.left.roundToInt(), now.menu.top.roundToInt())
            glyph.place(anchor.left.roundToInt(), anchor.top.roundToInt())
            stage.place(now.stage.left, now.stage.top)
        }
    }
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
    gesture: MenuGesture?,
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

    fun rowAt(position: Offset) = rows.indexOfFirst { it?.contains(position) == true }
    fun hold(position: Offset, announce: Boolean) {
        touch.position = columnOrigin - currentOverlay + position
        val row = rowAt(position)
        if (announce && row != held && row >= 0) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        held = row
    }

    // The press that opened the menu goes on here once it has left where it started
    val slop = with(LocalDensity.current) { SlideSlop.toPx() }
    LaunchedEffect(spec, gesture, isEnabled) {
        if (gesture == null || !isEnabled) return@LaunchedEffect
        var start: Offset? = null
        var hasSlid = false
        snapshotFlow { gesture.finger }.collect { finger ->
            if (finger != null) {
                val from = start ?: finger.also { start = it }
                if (!hasSlid) hasSlid = (finger - from).getDistance() > slop
                if (hasSlid) hold(finger - columnOrigin, announce = true)
            } else {
                if (hasSlid && held >= 0) choose(held)
                start = null
                hasSlid = false
                held = -1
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
                        hold(down.position, announce = false)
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
                                    hold(change.position, announce = true)
                                    change.consume()
                                }
                            }
                        } finally {
                            held = -1
                        }
                    }
                }
            )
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
                Text(text = item.subtitle, style = typo.caption.copy(color = DetailColors.Muted))
            }
        }
    }
}

private val HeldRow = Color(0x26F0F6FF)
private val MenuWidth = 236.dp

/** How far the opening press must move before it starts to choose. */
private val SlideSlop = 14.dp
