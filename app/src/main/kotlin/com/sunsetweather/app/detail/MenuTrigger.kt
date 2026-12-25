package com.sunsetweather.app.detail

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.sunsetweather.core.shaders.GlassMenuMorph
import com.sunsetweather.core.shaders.GlassMenuMotion

/** The rows of a menu. What it grows out of is its [MenuTrigger]. */
internal class MenuSpec(
    val items: List<MenuItem>,
    val selected: Int,
    val onSelect: (Int) -> Unit
)

/** The glass of a button that turns into a menu, as the button itself draws it at rest. */
internal data class TriggerGlass(
    val cornerRadius: Dp,
    val tint: Color,
    val tintAmount: Float,
    val maxLuma: Float = 0.58f,
    /** Blur already in the backdrop of the button, where that is softer than the menu's. */
    val softnessPx: Float = 0f
)

/** A menu on screen, from the first frame it has in place of its button to the last. */
@Stable
internal class OpenMenu(val trigger: MenuTrigger, spec: MenuSpec) {
    var spec by mutableStateOf(spec)
    val morph = GlassMenuMorph()
}

/**
 * The menus of one screen, drawn by [GlassMenus] over everything else there. One at a time is open,
 * but another may still be on its way back into its button.
 */
@Stable
internal class MenuHost {
    val menus = mutableStateListOf<OpenMenu>()

    fun menuOf(trigger: MenuTrigger): OpenMenu? = menus.firstOrNull { it.trigger === trigger }

    /** Opens the menu of [trigger], or turns it round if it is already closing. */
    fun open(trigger: MenuTrigger, spec: MenuSpec) {
        val menu = menuOf(trigger)
        if (menu != null) menu.spec = spec else menus.add(OpenMenu(trigger, spec))
    }

    /** [menu] is back in its button, unless it was opened again since it showed [spec]. */
    fun hasClosed(menu: OpenMenu, spec: MenuSpec) {
        if (menu.spec === spec) menus.remove(menu)
    }

    /** Takes the menu of [trigger] away at once, for a button that is gone itself. */
    fun drop(trigger: MenuTrigger) {
        menus.removeAll { it.trigger === trigger }
    }

    fun clear() {
        if (menus.isNotEmpty()) menus.clear()
    }
}

/**
 * Something that turns into a menu and back: put [turnsIntoMenu] on all of it and call [open] when it
 * is tapped. Its place on screen comes only from [turnsIntoMenu], which also hides it, so no menu can
 * leave its button standing.
 */
@Stable
internal class MenuTrigger(private val host: MenuHost) {
    /** Null for one without glass, such as the value in a list row. */
    var glass by mutableStateOf<TriggerGlass?>(null)
        internal set

    /** What lies on the glass, laid out at the size of the button. The menu draws it while it is out. */
    var content by mutableStateOf<@Composable BoxScope.() -> Unit>({})
        internal set

    /** In root coordinates. */
    var bounds by mutableStateOf(Rect.Zero)
        internal set
    internal var spec: () -> MenuSpec = { MenuSpec(emptyList(), -1) { } }
    val gesture = MenuGesture()
    val menu: OpenMenu? get() = host.menuOf(this)

    /** Answers a tap. The release of a press that has opened the menu itself is not one. */
    fun open() {
        if (!gesture.hasOpened) openNow()
    }

    internal fun openNow() {
        if (!bounds.isEmpty) host.open(this, spec())
    }
}

/** [content] and [glass] may change at any time, also while the menu is out. */
@Composable
internal fun rememberMenuTrigger(
    host: MenuHost,
    glass: TriggerGlass? = null,
    content: @Composable BoxScope.() -> Unit = {},
    menu: () -> MenuSpec
): MenuTrigger {
    val trigger = remember(host) { MenuTrigger(host) }
    trigger.glass = glass
    trigger.content = content
    trigger.spec = menu
    DisposableEffect(trigger) { onDispose { host.drop(trigger) } }
    return trigger
}

/**
 * Marks all of what turns into the menu of [trigger]. It is not drawn while the menu draws it: the
 * two trade places in one recomposition, so every frame has exactly one of them. Without glass, and
 * under Reduce Motion, they fade into each other instead.
 *
 * It keeps its touches, which reopen a closing menu, and its place in the accessibility tree.
 */
@Composable
internal fun Modifier.turnsIntoMenu(trigger: MenuTrigger): Modifier {
    val menu = trigger.menu
    val hasGlass = trigger.glass != null
    return onGloballyPositioned { trigger.bounds = Rect(it.positionInRoot(), it.size.toSize()) }
        // Own render node, so the fade does not record what is around it again
        .graphicsLayer { }
        .drawWithContent {
            val left = if (menu == null) 1f else 1f - menu.morph.coverage(hasGlass)
            if (left >= 1f) {
                drawContent()
            } else if (left > 0f) {
                val canvas = drawContext.canvas
                canvas.withSaveLayer(Rect(Offset.Zero, size).inflate(FadeOverhang.toPx()), Paint().apply { alpha = left }) { drawContent() }
            }
        }
}

/** A pressed button swells past its bounds. */
private val FadeOverhang = 14.dp

/** One press that opens a menu, slides on to a row and chooses it. Shared by both ends. */
@Stable
internal class MenuGesture {
    /** The finger that opened the menu, in root coordinates, for as long as it stays down. */
    var finger by mutableStateOf<Offset?>(null)
        internal set

    /** True while the click that may end the press means nothing, as the press opened the menu itself. */
    var hasOpened = false
        internal set

    /** Where the pressed element is, in root coordinates. */
    internal var origin = Offset.Zero
}

/**
 * Lets a press on this element open the menu of [trigger]. A tap is left to the element's own click;
 * held for [GlassMenuMotion.HoldToOpenMs] the menu opens under the finger, which then belongs to the
 * menu. The element may be only a part of what [turnsIntoMenu].
 */
internal fun Modifier.opensMenu(trigger: MenuTrigger, enabled: Boolean = true): Modifier {
    if (!enabled) return this
    val gesture = trigger.gesture
    return onGloballyPositioned { gesture.origin = it.positionInRoot() }
        .pointerInput(trigger) {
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
                gesture.finger = gesture.origin + down.position
                trigger.openNow()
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
                        gesture.finger = gesture.origin + change.position
                    }
                } finally {
                    gesture.finger = null
                    gesture.hasOpened = false
                }
            }
        }
}

/** Draws the menus of [host]. Put it last in a box that starts at the corner of [glass]. */
@Composable
internal fun GlassMenus(host: MenuHost, glass: SheetGlass) {
    CompositionLocalProvider(LocalPixelCell provides glass.pixelSizePx) {
        host.menus.forEach { menu ->
            val spec = menu.spec
            GlassMenuOverlay(menu, spec, glass) { host.hasClosed(menu, spec) }
        }
    }
}
