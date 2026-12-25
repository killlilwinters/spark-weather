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
    val OpenHeight = SpringSpec(15.5f, 0.65f)
    val OpenAcross = SpringSpec(19.5f, 0.81f)
    val OpenDown = SpringSpec(23.25f, 0.55f)
    val CloseWidth = SpringSpec(12.75f, 0.68f)
    val CloseHeight = SpringSpec(15f, 0.80f)
    val CloseAcross = SpringSpec(12.5f, 0.78f)
    val CloseDown = SpringSpec(14f, 0.70f)

    /** The first frame is already this many seconds in, so a tap is answered at once. */
    const val HeadStartSeconds = 0.006f

    /** The most one frame may move on. The first is often slow, and would swallow the droplet's birth. */
    const val FirstStepSeconds = 1f / 60f
    const val LongestStepSeconds = 1f / 30f

    /** Closing starts with a push away from the button, in menu travels per second. */
    const val ClosePush = 12f

    // The button: swallowed at once, back as soon as the droplet has shrunk to [ButtonReturnsAt]
    val ButtonLeaves = SpringSpec(34f, 1f)
    val ButtonReturns = SpringSpec(38f, 1f)
    const val ButtonReturnsAt = 0.48f

    // Its glyph is gone well before the tip it leaves behind, and comes back with it
    val GlyphLeaves = 0.60f..1f
    val GlyphReturns = 0.25f..1f

    // A wide button is drawn in to a circle first, and spreads out again last
    val WideCollapses = SpringSpec(25f, 0.94f)
    val WideReturns = SpringSpec(13f, 0.795f)

    // Recoil of the button, thrown up from a menu below it: the difference of two step responses
    val RecoilLoose = SpringSpec(17f, 0.50f)
    val RecoilTight = SpringSpec(14f, 1f)
    const val RecoilDp = 30f

    /** Until the droplet is swallowed it holds the returning button back by a fifth of the way. */
    const val ButtonHeld = 0.80f

    /** Reach of the liquid neck between the button and the droplet. */
    const val NeckDp = 34f

    /** The share of that reach left when the button is nearly back, so a waist forms. */
    const val NeckWaist = 0.55f

    /**
     * A closing droplet first raises its near corner towards the button. The button is still this
     * small then, and grows out of that corner. By openness, so the first number is where it ends.
     */
    const val BudDp = 2f
    val Bud = 0.45f..0.90f

    /** The button never gets further from the droplet than this part of [NeckDp], or the neck snaps. */
    const val NeckStretch = 0.38f

    /** Size of the droplet inside the button, relative to the button's short side. */
    const val DropletStart = 0.78f

    // Openness at which each layer starts and finishes: first while opening, then while closing
    val RowsOpen = 0.28f..1f
    val RowsClose = 0.55f..1f
    const val RowsCurveOpen = 1.3f
    const val RowsCurveClose = 2f
    val SharpenOpen = 0.72f..0.97f
    val SharpenClose = 0.70f..1f
    val FrostOpen = 0.45f..1f
    val FrostClose = 0.92f..1f
    val CornerOpen = 0.60f..1f
    val CornerClose = -1f..1f

    /** Seconds the corners lag behind the size while opening. */
    const val CornerSeconds = 0.04f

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

    /** The pressed button's light stays in the tip until it is this small. */
    val Flush = 0.30f..0.65f

    /** Seconds for that light to go out if the menu closes first. */
    const val FlushSeconds = 0.022f

    /** Close enough to the end to stop drawing frames. */
    const val Settled = 0.003f

    /** The same for a droplet on its way back: from here on the button covers it. */
    const val Swallowed = 0.012f

    /** Reduce Motion: a plain crossfade, in seconds. With the last frame it stays below 150 ms. */
    const val CrossfadeSeconds = 0.11f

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

    fun isAt(target: Float, within: Float = GlassMenuMotion.Settled) =
        abs(value - target) < within && abs(velocity) < 17f * within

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
    var glyph = 1f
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
        glyph = 0f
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
    private var corner = 0f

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
        corner = target
        flush = 0f
        recoilScale = 0f
    }

    val isSettled: Boolean
        get() {
            val target = if (isClosing) 0f else 1f
            if (isCalm) return fade == target
            val within = if (isClosing) GlassMenuMotion.Swallowed else GlassMenuMotion.Settled
            return size.isAt(target, within) && height.isAt(target, within) &&
                across.isAt(target, within) && down.isAt(target, within) &&
                button.isAt(1f - target) && wide.isAt(1f - target) &&
                (!isClosing || sinceClose > 0.5f)
        }

    /** How far to move on for a frame that came [elapsed] seconds after the one before. */
    fun stepFor(elapsed: Float, isFirst: Boolean): Float = when {
        isCalm && !isFirst -> elapsed // A fade has nothing to skip, so slow frames must not stretch it
        isFirst && !isCalm -> elapsed.coerceAtMost(GlassMenuMotion.FirstStepSeconds)
        else -> elapsed.coerceAtMost(GlassMenuMotion.LongestStepSeconds)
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
        if (isClosing) flush *= exp(-seconds / m.FlushSeconds)
        warp = mix(1f - smooth(m.WarpOpen, size.value), warp, exp(-seconds / m.WarpSeconds))
        corner = if (isClosing) {
            mix(smooth(m.CornerClose, size.value), corner, exp(-seconds / m.TurnSeconds))
        } else {
            mix(smooth(m.CornerOpen, size.value), corner, exp(-seconds / m.CornerSeconds))
        }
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
        // Never rounder than half the short side, or the shape would pop
        frame.dropletRadius = min(half, mix(half, toRadius, corner))

        val recoil = if (recoilScale > 0.01f) {
            (m.RecoilLoose.stepResponse(sinceClose) - m.RecoilTight.stepResponse(sinceClose)) *
                recoilScale * m.RecoilDp * density
        } else {
            0f
        }
        val rest = from.center + Offset(0f, if (from.center.y > to.center.y) recoil else -recoil)

        val left = if (hasGlassButton) button.value.coerceIn(0f, 1.2f) else 0f
        // The last few pixels would only be a speck
        val presence = if (left * short / 2f < 3f * cell) 0f else left
        frame.buttonPresence = presence
        fun shown(range: ClosedFloatingPointRange<Float>) =
            ((presence - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
        frame.glyph = byTurn(shown(m.GlyphLeaves), shown(m.GlyphReturns))
        frame.flush = flush * smooth(m.Flush, presence)
        // The button leaves as a tip on the droplet's near corner and comes back out of it
        val toButton = rest - droplet.center
        val distance = hypot(toButton.x, toButton.y)
        val bud = if (hasGlassButton) turn * (1f - smooth(m.Bud, s)) else 0f
        val radius = max(short / 2f * presence, m.BudDp * density * bud)
        val neckReach = m.NeckDp * density * byTurn(1f, mix(1f, m.NeckWaist, smooth(0.45f..0.85f, presence)))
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
            reach = inside + (radius + m.NeckStretch * neckReach) / max(distance, 1f)
            // It rises from within, or its first trace would be a speck on the rim
            val sunk = 3f * m.BudDp * density * turn * (1f - bud)
            inside = (inside - (0.8f * radius + sunk) / max(distance, 1f)).coerceAtLeast(0f)
        } else {
            inside = 1f
        }
        // Leaving, it is pulled along at once; coming back, it grows where it belongs
        val out = byTurn((presence - 0.35f) / 0.65f, presence * 2.4f).coerceIn(0f, 1f)
        val centre = droplet.center + toButton * min(mix(inside, byTurn(1f, m.ButtonHeld), out), max(reach, inside))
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
        val pulled = neckReach * bud * (1f - smooth(0.40f..0.80f, presence))
        frame.neck = min(neckReach, max(max(2.6f * radius, 2.6f * gap), pulled)) *
            (apart / (0.6f * short)).coerceIn(0f, 1f) * max((presence / 0.12f).coerceIn(0f, 1f), bud)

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
        frame.visibility = if (hasGlassButton) 1f else smooth(m.Dissolve, s)
        if (!isClosing && isSettled) {
            frame.rowShift = Offset.Zero
            frame.buttonPresence = 0f
            frame.glyph = 0f
        }
    }
}
