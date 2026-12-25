package com.sparkweather.core.shaders

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/**
 * How an open menu gives towards the finger. Measured in a film of iOS 27's Weather, in points taken
 * as dp. The whole menu, text and all, is stretched alike: it holds on to the corner at its button,
 * moves towards the finger by [ShiftPerDp] of its side for every dp, and changes length with it.
 */
object GlassMenuStretch {
    /** Of the menu's side, per dp the finger is out. Still as much 410 dp away, the furthest filmed. */
    const val ShiftPerDp = 0.000185f

    /** The pull starts this far inside the edge. */
    const val InsetDp = 35f

    /** Further than this it gives no more. */
    const val FurthestDp = 455f

    /** A moving finger counts as this many seconds further on, so a quick slide inside pulls a little too. */
    const val AheadSeconds = 0.04f
    const val FastestDpPerSecond = 1500f

    /** Seconds over which that speed is averaged. */
    const val SpeedSeconds = 0.03f

    /** The share of a shift by which the menu gets longer when pulled away from its button ... */
    const val GrowAway = 0.9f

    /** ... and shorter when pushed towards it. */
    const val GrowNear = 1.4f

    /** The other side gives way by this power of the change in length. */
    const val SqueezeAway = 1.2f
    const val SqueezeNear = 2.1f

    /** Swings past its place by about a fifth. */
    val Spring = SpringSpec(13f, 0.45f)

    /** The light on the rows, about 70 ms behind the finger. */
    val Light = SpringSpec(27f, 1f)

    /** The most it moves an edge, as a share of the side. With the swing of [Spring]. */
    const val Room = 0.20f

    /** Dp the finger is beyond a side from [low] to [high], negative before it, 0 well inside. */
    fun beyond(at: Float, low: Float, high: Float): Float {
        val inset = min(InsetDp, (high - low) / 3f)
        return when {
            at > high - inset -> at - (high - inset)
            at < low + inset -> at - (low + inset)
            else -> 0f
        }
    }

    /** The shift, as a share of the side, for a finger [beyond] it by so many dp that moves at [speed] dp/s. */
    fun pull(beyond: Float, speed: Float): Float =
        (beyond + AheadSeconds * speed.coerceIn(-FastestDpPerSecond, FastestDpPerSecond))
            .coerceIn(-FurthestDp, FurthestDp) * ShiftPerDp

    /**
     * [menu] pulled by [pull], in shares of its sides, while it holds on to the corner next to
     * [button]. Unsnapped, and equal to [menu] without a pull.
     */
    fun stretched(menu: Rect, button: Rect, pull: Offset): Rect {
        if (pull == Offset.Zero) return menu
        val holdsRight = button.center.x >= menu.center.x
        val holdsTop = button.center.y <= menu.center.y
        val x = if (holdsRight) -pull.x else pull.x
        val y = if (holdsTop) pull.y else -pull.y
        val long = Size(growth(x), growth(y))
        val width = menu.width * long.width * squeeze(y, long.height)
        val height = menu.height * long.height * squeeze(x, long.width)
        val dx = pull.x * menu.width
        val dy = pull.y * menu.height
        val left = if (holdsRight) menu.right + dx - width else menu.left + dx
        val top = if (holdsTop) menu.top + dy else menu.bottom + dy - height
        return Rect(Offset(left, top), Size(width, height))
    }

    /** Where in [menu] a finger at [at] is, when the menu is drawn as [stretched]. */
    fun atRest(at: Offset, menu: Rect, stretched: Rect): Offset = Offset(
        menu.left + (at.x - stretched.left) * menu.width / stretched.width,
        menu.top + (at.y - stretched.top) * menu.height / stretched.height
    )

    private fun growth(away: Float) =
        (1f + (if (away > 0f) GrowAway else GrowNear) * away).coerceIn(0.8f, 1.25f)

    private fun squeeze(away: Float, growth: Float) =
        growth.pow(if (away > 0f) -SqueezeAway else -SqueezeNear)
}

/** The finger on an open menu and what follows it: the pull of the glass and the light on the rows. */
@Stable
class GlassMenuTouch {
    /** Where the finger is or last was, in px of the overlay. */
    var position by mutableStateOf(Offset.Zero)
        private set
    var glow by mutableFloatStateOf(0f)

    /** Changes with every frame of the pull; read it to be redrawn. */
    var revision by mutableIntStateOf(0)
        private set

    /** There is something to [advance]. */
    var isMoving by mutableStateOf(false)
        private set

    /** The menu gets longer than its stage has room for. */
    var needsRoom by mutableStateOf(false)
        private set

    /** Reduce Motion: the menu stays as it is and the light jumps. */
    var isCalm = false

    /** Where the menu is without a finger. Set it before the first touch. */
    var place: GlassMenuPlace? = null

    private var finger: Offset? = null
    private var last: Offset? = null
    private var speed = Offset.Zero
    private val x = SpringValue(0f)
    private val y = SpringValue(0f)

    // The light: middle and half height, in px from the top of the menu
    private var row: Rect? = null
    private val middle = SpringValue(0f)
    private val half = SpringValue(0f)

    /** The shift, in shares of the menu's sides. */
    val pull: Offset get() = Offset(x.value, y.value)

    /** The lit part of the menu, in px from its corner at rest. */
    val light: Rect?
        get() = row?.let { Rect(it.left, middle.value - half.value, it.right, middle.value + half.value) }

    /** The finger is at [at], in px of the overlay. */
    fun moveTo(at: Offset) {
        position = at
        finger = at
        isMoving = true
    }

    fun release() {
        if (finger == null) return
        finger = null
        isMoving = true
    }

    /** Lights [target], in px from the corner of the menu at rest. The light glides there if it is on. */
    fun lightUp(target: Rect) {
        val isDark = row == null || glow < 0.02f
        row = target
        if (isDark || isCalm) {
            middle.jumpTo(target.center.y)
            half.jumpTo(target.height / 2f)
            revision++
        } else {
            isMoving = true
        }
    }

    /** [at], in px of the overlay, as if the menu were not pulled. */
    fun atRest(at: Offset): Offset {
        val menu = place?.menu ?: return at
        return GlassMenuStretch.atRest(at, menu, stretched())
    }

    /** The menu as it is pulled now, in px of the overlay. */
    fun stretched(): Rect {
        val now = place ?: return Rect.Zero
        return GlassMenuStretch.stretched(now.menu, now.button, pull)
    }

    fun advance(seconds: Float, density: Float) {
        val m = GlassMenuStretch
        val menu = place?.menu ?: return
        revision++
        val at = finger
        val before = last ?: at
        val moved = if (at == null || before == null) Offset.Zero else (at - before) / (density * seconds.coerceAtLeast(1e-3f))
        last = at
        val kept = exp(-seconds / m.SpeedSeconds)
        speed = if (at == null) Offset.Zero else speed * kept + moved * (1f - kept)
        val target = if (at == null || isCalm) {
            Offset.Zero
        } else {
            Offset(
                m.pull(m.beyond(at.x / density, menu.left / density, menu.right / density), speed.x),
                m.pull(m.beyond(at.y / density, menu.top / density, menu.bottom / density), speed.y)
            )
        }
        if (abs(target.x) > RoomyPull || abs(target.y) > RoomyPull) needsRoom = true
        x.advance(target.x, m.Spring, seconds)
        y.advance(target.y, m.Spring, seconds)
        val lit = row
        if (lit != null) {
            middle.advance(lit.center.y, m.Light, seconds)
            half.advance(lit.height / 2f, m.Light, seconds)
        }
        val isLightThere = lit == null || (middle.isAt(lit.center.y, 0.5f) && half.isAt(lit.height / 2f, 0.5f))
        if (isLightThere && lit != null) {
            middle.jumpTo(lit.center.y)
            half.jumpTo(lit.height / 2f)
        }
        val isStill = abs(speed.x) < 1f && abs(speed.y) < 1f
        if (isStill && isLightThere && x.isAt(target.x, Settled) && y.isAt(target.y, Settled)) {
            x.jumpTo(target.x)
            y.jumpTo(target.y)
            speed = Offset.Zero
            isMoving = false
        }
    }

    private companion object {
        /** A share of the menu's side well below a pixel. */
        const val Settled = 0.0003f

        /** About as far as the margin of the stage goes. */
        const val RoomyPull = 0.02f
    }
}
