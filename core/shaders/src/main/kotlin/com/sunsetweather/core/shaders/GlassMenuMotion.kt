package com.sunsetweather.core.shaders

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Angular frequency in rad/s and damping ratio. */
class SpringSpec(val frequency: Float, val damping: Float)

/**
 * Every number behind the button-to-menu morph. Fitted to frames of iOS 27's Weather, so change
 * them with those frames at hand. "Openness" is the width of the menu, 0 = button and 1 = menu.
 */
object GlassMenuMotion {
    // The droplet. It falls out of the button faster than it grows, and overshoots on the way
    val OpenWidth = SpringSpec(18f, 0.77f)
    val OpenHeight = SpringSpec(16.5f, 0.66f)
    val OpenAcross = SpringSpec(19.5f, 0.81f)
    val OpenDown = SpringSpec(24.5f, 0.61f)
    val CloseWidth = SpringSpec(16.5f, 0.85f)
    val CloseHeight = SpringSpec(18f, 0.85f)
    val CloseAcross = SpringSpec(16f, 0.90f)
    val CloseDown = SpringSpec(14f, 0.80f)

    /** The first frame is already this many seconds in, so a tap is answered at once. */
    const val HeadStartSeconds = 0.006f

    /** The most one frame may move on. The first is often slow, and would swallow the droplet's birth. */
    const val FirstStepSeconds = 1f / 60f
    const val LongestStepSeconds = 1f / 30f

    /** Closing starts with a push away from the button, in menu travels per second. */
    const val ClosePush = 12f

    // The button: swallowed at once, back as soon as the droplet has shrunk to [ButtonReturnsAt]
    val ButtonLeaves = SpringSpec(34f, 1f)
    val ButtonReturns = SpringSpec(42f, 0.85f)
    const val ButtonReturnsAt = 0.41f

    // A wide button is drawn in to a circle first, and spreads out again last
    val WideCollapses = SpringSpec(25f, 0.94f)
    val WideReturns = SpringSpec(13f, 0.795f)

    // Recoil of the button, thrown away from the menu: the difference of two step responses
    val RecoilLoose = SpringSpec(17f, 0.70f)
    val RecoilTight = SpringSpec(18f, 1f)
    const val RecoilDp = 52f

    /** Reach of the liquid neck between the button and the droplet. */
    const val NeckDp = 34f

    /** The button never gets further from the droplet than this part of [NeckDp], or the neck snaps. */
    const val NeckStretch = 0.38f

    /** Size of the droplet inside the button, relative to the button's short side. */
    const val DropletStart = 0.78f

    // Openness at which each layer starts and finishes: first while opening, then while closing
    val RowsOpen = 0.28f..1f
    val RowsClose = 0.52f..1f
    const val RowsCurveOpen = 1.3f
    const val RowsCurveClose = 1.7f
    val SharpenOpen = 0.72f..0.97f
    val SharpenClose = 0.70f..1f
    val FrostOpen = 0.45f..1f
    val FrostClose = 0.84f..1f
    val CornerOpen = 0.72f..1f
    val CornerClose = 0.10f..0.45f

    /** The rim stops bending the rows here. */
    val WarpOpen = 0.95f..1f
    const val WarpClosing = 0.35f

    /** Seconds for the bend to run out once the menu has its size. */
    const val WarpSeconds = 0.018f

    /** The droplet turns from button glass to menu glass. */
    val Platter = 0.05f..0.45f

    /** Without a glass button to come from, the droplet itself appears and dissolves. */
    val Dissolve = 0f..0.25f

    /** Seconds for the opening look to become the closing look, so a reversal does not jump. */
    const val TurnSeconds = 0.012f

    /** Seconds for the pressed button's light to leave the droplet. */
    const val FlushSeconds = 0.022f

    /** Close enough to the end to stop drawing frames. */
    const val Settled = 0.003f

    /** Reduce Motion: a plain crossfade, in seconds. */
    const val CrossfadeSeconds = 0.12f

    // The gesture
    const val HoldToOpenMs = 120L
}

/** A damped spring advanced in closed form, so its path does not depend on the frame rate. */
class SpringValue(var value: Float, var velocity: Float = 0f) {
    fun advance(target: Float, spec: SpringSpec, seconds: Float) {
        val x = value - target
        val w = spec.frequency
        if (spec.damping < 1f) {
            val a = spec.damping * w
            val b = w * sqrt(1f - spec.damping * spec.damping)
            val e = exp(-a * seconds)
            val c = cos(b * seconds)
            val s = sin(b * seconds)
            value = target + e * (x * c + (velocity + a * x) / b * s)
            velocity = e * (velocity * c - (a * velocity + w * w * x) / b * s)
        } else {
            val e = exp(-w * seconds)
            val v = velocity
            value = target + e * ((1f + w * seconds) * x + seconds * v)
            velocity = e * ((1f - w * seconds) * v - w * w * seconds * x)
        }
    }

    fun isAt(target: Float) = abs(value - target) < GlassMenuMotion.Settled && abs(velocity) < 0.05f

    fun jumpTo(target: Float) {
        value = target
        velocity = 0f
    }
}

/** How far a step of 1 has got after [seconds]. */
private fun SpringSpec.stepResponse(seconds: Float): Float =
    SpringValue(0f).also { it.advance(1f, this, seconds) }.value

private fun smooth(range: ClosedFloatingPointRange<Float>, x: Float): Float {
    val t = ((x - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Signed distance from [p] to this rectangle with corners of [radius]. */
internal fun Rect.outlineDistance(p: Offset, radius: Float): Float {
    val x = abs(p.x - center.x) - width / 2f + radius
    val y = abs(p.y - center.y) - height / 2f + radius
    return hypot(max(x, 0f), max(y, 0f)) + min(max(x, y), 0f) - radius
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

/** What one frame of the morph looks like, in the pixels of its stage. */
class GlassMenuFrame {
    var button = Rect.Zero
    var buttonRadius = 0f
    /** 0 = swallowed, 1 = resting. */
    var buttonPresence = 1f
    var droplet = Rect.Zero
    var dropletRadius = 0f
    var neck = 0f
    /** Rows keep their size and stay centred on the droplet. */
    var rowShift = Offset.Zero
    var rows = 0f
    var rowBlur = 0f
    var warp = 0f
    var frost = 0f
    var platter = 0f
    var flush = 0f
    var visibility = 1f

    internal fun fadeAt(menu: Rect, radius: Float, amount: Float) {
        button = Rect.Zero
        buttonPresence = 0f
        droplet = menu
        dropletRadius = radius
        neck = 0f
        rowShift = Offset.Zero
        rows = 1f
        rowBlur = 0f
        warp = 0f
        frost = 1f
        platter = 1f
        flush = 0f
        visibility = amount
    }
}

/**
 * The state of one button-to-menu morph. [open] and [close] may be called at any moment: every part
 * keeps the speed it has and only its target changes.
 */
@Stable
class GlassMenuMorph {
    private val size = SpringValue(0f)
    private val height = SpringValue(0f)
    private val across = SpringValue(0f)
    private val down = SpringValue(0f)
    private val button = SpringValue(1f)
    private val wide = SpringValue(1f)
    private var turn = 0f
    // Lit from the start: it is drawn once before it opens, in place of a button that was just pressed
    private var flush = 1f
    private var sinceClose = 0f
    private var recoilScale = 0f
    private var warp = 1f
    private var fade = 0f

    /** Reduce Motion: the menu fades in and out where it is. */
    var isCalm = false

    /** Changes with every frame; read it to be redrawn. */
    var revision by mutableIntStateOf(0)
        private set

    var isClosing = true
        private set

    /** 0 = button, 1 = menu; runs a little past 1 while opening. */
    val openness: Float get() = size.value

    /**
     * How much of its button a menu has replaced, 0..1. All of it from the start where the button is
     * glass, as the menu then draws that too; without glass, or in a calm fade, bit by bit.
     */
    fun coverage(hasGlassButton: Boolean): Float {
        if (hasGlassButton && !isCalm) return 1f
        revision
        return if (isCalm) fade else smooth(GlassMenuMotion.Dissolve, size.value)
    }

    fun open() {
        if (!isClosing) return
        revision++
        isClosing = false
        if (size.value < 0.02f) {
            turn = 0f
            advance(GlassMenuMotion.HeadStartSeconds)
            flush = 1f
        }
    }

    fun close() {
        if (isClosing) return
        revision++
        isClosing = true
        val opened = size.value.coerceIn(0f, 1f)
        sinceClose = 0f
        recoilScale = opened
        down.velocity += GlassMenuMotion.ClosePush * opened * opened
    }

    private fun finish() {
        val target = if (isClosing) 0f else 1f
        size.jumpTo(target)
        height.jumpTo(target)
        across.jumpTo(target)
        down.jumpTo(target)
        button.jumpTo(1f - target)
        wide.jumpTo(1f - target)
        turn = 1f - target
        warp = 1f - target
        flush = 0f
        recoilScale = 0f
    }

    val isSettled: Boolean
        get() {
            val target = if (isClosing) 0f else 1f
            if (isCalm) return fade == target
            return size.isAt(target) && height.isAt(target) && across.isAt(target) && down.isAt(target) &&
                button.isAt(1f - target) && wide.isAt(1f - target) &&
                (!isClosing || sinceClose > 0.45f)
        }

    fun advance(seconds: Float) {
        val m = GlassMenuMotion
        revision++
        val step = seconds / m.CrossfadeSeconds
        fade = (fade + if (isClosing) -step else step).coerceIn(0f, 1f)
        if (isCalm) return
        if (isClosing) {
            size.advance(0f, m.CloseWidth, seconds)
            height.advance(0f, m.CloseHeight, seconds)
            across.advance(0f, m.CloseAcross, seconds)
            down.advance(0f, m.CloseDown, seconds)
            val isBack = size.value < m.ButtonReturnsAt
            button.advance(if (isBack) 1f else 0f, if (isBack) m.ButtonReturns else m.ButtonLeaves, seconds)
            wide.advance(if (isBack) 1f else 0f, if (isBack) m.WideReturns else m.WideCollapses, seconds)
            sinceClose += seconds
        } else {
            size.advance(1f, m.OpenWidth, seconds)
            height.advance(1f, m.OpenHeight, seconds)
            across.advance(1f, m.OpenAcross, seconds)
            down.advance(1f, m.OpenDown, seconds)
            button.advance(0f, m.ButtonLeaves, seconds)
            wide.advance(0f, m.WideCollapses, seconds)
            recoilScale *= exp(-20f * seconds)
        }
        turn = mix(if (isClosing) 1f else 0f, turn, exp(-seconds / m.TurnSeconds))
        flush *= exp(-seconds / m.FlushSeconds)
        warp = mix(1f - smooth(m.WarpOpen, size.value), warp, exp(-seconds / m.WarpSeconds))
        if (isSettled) finish()
    }

    /**
     * Fills [frame] for a button at [from] with corners of [fromRadius] and a menu at [to] with
     * corners of [toRadius]. Edges land on whole cells of [cell] px.
     */
    fun shape(
        frame: GlassMenuFrame,
        from: Rect,
        fromRadius: Float,
        to: Rect,
        toRadius: Float,
        hasGlassButton: Boolean,
        cell: Float,
        density: Float
    ) {
        if (isCalm) {
            frame.fadeAt(to, toRadius, fade)
            return
        }
        val m = GlassMenuMotion
        val s = size.value.coerceAtLeast(0f)
        fun snap(v: Float) = (v / cell).roundToInt() * cell
        fun byTurn(opening: Float, closing: Float) = mix(opening, closing, turn)

        val short = min(from.width, from.height)
        val start = short * m.DropletStart
        val w = mix(start, to.width, s)
        val h = mix(start, to.height, height.value.coerceAtLeast(0f))
        val cx = mix(from.center.x, to.center.x, across.value)
        val cy = mix(from.center.y, to.center.y, down.value)
        val droplet = if (!isClosing && isSettled) {
            to
        } else {
            val left = snap(cx - w / 2f)
            val top = snap(cy - h / 2f)
            Rect(left, top, left + max(snap(w), cell), top + max(snap(h), cell))
        }
        frame.droplet = droplet
        val half = min(droplet.width, droplet.height) / 2f
        val corner = byTurn(smooth(m.CornerOpen, s), smooth(m.CornerClose, s))
        // Never rounder than half the short side, or the shape would pop
        frame.dropletRadius = min(half, mix(half, toRadius, corner))

        val recoil = if (recoilScale > 0.01f) {
            (m.RecoilLoose.stepResponse(sinceClose) - m.RecoilTight.stepResponse(sinceClose)) *
                recoilScale * m.RecoilDp * density
        } else {
            0f
        }
        val away = from.center - to.center
        val awayLength = max(hypot(away.x, away.y), 1f)
        val rest = from.center + away * (recoil / awayLength)

        val left = if (hasGlassButton) button.value.coerceIn(0f, 1.2f) else 0f
        // The last few pixels would only be a speck
        val presence = if (left * short / 2f < 3f * cell) 0f else left
        frame.buttonPresence = presence
        // The button leaves as a tip on the droplet's near corner and comes back out of it
        val toButton = rest - droplet.center
        val distance = hypot(toButton.x, toButton.y)
        val radius = short / 2f * presence
        // Where the line from the droplet to the button leaves the droplet
        var inside = 0f
        var outside = 1f
        var reach = 1f
        if (droplet.outlineDistance(rest, frame.dropletRadius) > 0f) {
            repeat(8) {
                val middle = (inside + outside) / 2f
                val at = droplet.center + toButton * middle
                if (droplet.outlineDistance(at, frame.dropletRadius) > 0f) outside = middle else inside = middle
            }
            reach = inside + (radius + m.NeckStretch * m.NeckDp * density) / max(distance, 1f)
            inside = (inside - 0.8f * radius / max(distance, 1f)).coerceAtLeast(0f)
        } else {
            inside = 1f
        }
        // Leaving, it is pulled along at once; coming back, it grows where it belongs
        val out = byTurn((presence - 0.35f) / 0.65f, presence * 1.5f).coerceIn(0f, 1f)
        val centre = droplet.center + toButton * min(mix(inside, 1f, out), max(reach, inside))
        val spread = (from.width - short) / 2f * wide.value
        val spreadDown = (from.height - short) / 2f * wide.value
        frame.button = if (isClosing && isSettled) {
            from
        } else {
            val hw = max(radius + spread * out, 0f)
            val hh = max(radius + spreadDown * out, 0f)
            val left = snap(centre.x - hw)
            val top = snap(centre.y - hh)
            Rect(Offset(left, top), Size(snap(2f * hw), snap(2f * hh)))
        }
        frame.buttonRadius = min(
            min(frame.button.width, frame.button.height) / 2f,
            mix(short / 2f, fromRadius, wide.value.coerceIn(0f, 1f))
        )

        // Long enough to bridge what is between them, gone when one is inside the other
        val apart = hypot(centre.x - droplet.center.x, centre.y - droplet.center.y)
        val gap = droplet.outlineDistance(centre, frame.dropletRadius) - radius
        frame.neck = min(m.NeckDp * density, max(2.6f * radius, 2.6f * gap)) *
            (apart / (0.6f * short)).coerceIn(0f, 1f) * (presence / 0.12f).coerceIn(0f, 1f)

        frame.rowShift = Offset(
            snap(droplet.center.x - to.center.x),
            snap(droplet.center.y - to.center.y)
        )
        fun fade(range: ClosedFloatingPointRange<Float>, curve: Float) =
            ((s - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f).pow(curve)
        frame.rows = byTurn(fade(m.RowsOpen, m.RowsCurveOpen), fade(m.RowsClose, m.RowsCurveClose))
        frame.rowBlur = 1f - byTurn(smooth(m.SharpenOpen, s), smooth(m.SharpenClose, s))
        frame.warp = warp * byTurn(1f, m.WarpClosing)
        frame.frost = byTurn(smooth(m.FrostOpen, s), smooth(m.FrostClose, s))
        frame.platter = smooth(m.Platter, s)
        frame.flush = flush
        frame.visibility = if (hasGlassButton) 1f else smooth(m.Dissolve, s)
        if (!isClosing && isSettled) {
            frame.rowShift = Offset.Zero
            frame.buttonPresence = 0f
        }
    }
}
