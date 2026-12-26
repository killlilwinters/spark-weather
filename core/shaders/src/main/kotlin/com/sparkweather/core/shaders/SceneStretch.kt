package com.sparkweather.core.shaders

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.withoutVisualEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity

/**
 * Android's own stretch at the ends of the city pages, on two layers that have to move as one: the
 * pages, and the rain and snow in front of them. The precipitation lands on cards but is drawn
 * apart from them, so that its frames do not record the pages again. If only the pages stretched,
 * snow caps would hang in the air.
 *
 * The pager and its pages only report their scrolls here; [stretchesPages] draws the result. Each
 * direction has an effect of its own, because a scroll whose effect is still settling takes the
 * next touch at once, whichever way the finger then goes.
 */
@Stable
class SceneStretch internal constructor(factory: OverscrollFactory) {
    internal val sides = TwinStretch(factory.createOverscrollEffect(), factory.createOverscrollEffect())
    internal val ends = TwinStretch(factory.createOverscrollEffect(), factory.createOverscrollEffect())

    /** For the pager. Draws nothing itself. */
    val ofPager: OverscrollEffect = sides.withoutVisualEffect()

    /**
     * For the vertical scroll of one page. Draws nothing itself. Only one page is pulled at a time,
     * and all pull the same stretch, but each page needs an effect of its own: an effect has one node,
     * and Compose crashes when a page that comes back lets go of a node another page has taken over.
     */
    fun ofPage(): OverscrollEffect = ends.withoutVisualEffect()
}

/** Null where nothing may stretch, as under Reduce Motion. */
@Composable
fun rememberSceneStretch(): SceneStretch? {
    val factory = LocalOverscrollFactory.current ?: return null
    return remember(factory) { SceneStretch(factory) }
}

/** On the pager, which must fill the same space as the precipitation. */
fun Modifier.stretchesPages(stretch: SceneStretch?): Modifier =
    if (stretch == null) this else stretched(stretch.ends, stretch.sides)

/** The same stretch for what is drawn in front of the pages, without taking touches from them. */
internal fun Modifier.stretchesWithPages(stretch: SceneStretch?): Modifier =
    if (stretch == null) this else then(TouchThroughElement).stretched(stretch.ends.twin, stretch.sides.twin)

/** Each effect stretches the whole canvas it finds, so each gets one of exactly this size. */
private fun Modifier.stretched(ends: OverscrollEffect, sides: OverscrollEffect): Modifier =
    graphicsLayer { }.overscroll(ends).graphicsLayer { }.overscroll(sides)

/**
 * Two effects that go through the same scroll. One runs inside the other and the content moves once,
 * inside both, so they are pulled, released and drawn in the same frames and stay equal.
 */
internal class TwinStretch(
    private val first: OverscrollEffect,
    val twin: OverscrollEffect
) : OverscrollEffect {
    override val isInProgress: Boolean get() = first.isInProgress
    override val node: DelegatableNode get() = first.node

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset
    ): Offset = first.applyToScroll(delta, source) {
        var consumed = Offset.Zero
        twin.applyToScroll(delta, source) { left -> performScroll(left).also { consumed = it } }
        consumed
    }

    override suspend fun applyToFling(velocity: Velocity, performFling: suspend (Velocity) -> Velocity) {
        first.applyToFling(velocity) {
            var consumed = Velocity.Zero
            twin.applyToFling(velocity) { left -> performFling(left).also { consumed = it } }
            consumed
        }
    }
}

/** An overscroll effect watches the finger. In front of the pages it would keep it from them. */
private data object TouchThroughElement : ModifierNodeElement<TouchThroughNode>() {
    override fun create() = TouchThroughNode()
    override fun update(node: TouchThroughNode) = Unit
    override fun InspectorInfo.inspectableProperties() {
        name = "touchThrough"
    }
}

private class TouchThroughNode : Modifier.Node(), PointerInputModifierNode {
    override fun sharePointerInputWithSiblings() = true
    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) = Unit
    override fun onCancelPointerInput() = Unit
}
