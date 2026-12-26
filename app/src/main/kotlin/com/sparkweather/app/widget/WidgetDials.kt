package com.sparkweather.app.widget

import com.sparkweather.app.PressureGauge
import com.sparkweather.app.SunCard
import com.sparkweather.app.WindCompass
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.cos

/*
 * The round instruments of the cards, in whole dots. The numbers are those of the cards on a city's page,
 * so a widget and the card it came from always agree.
 */

/** Degrees that a ring leaves open at its foot, for an icon or a unit. */
private const val RING_GAP_DEG = 84f
private const val RING_SWEEP = 360f - RING_GAP_DEG

/** The share of the ring at [deg], clockwise from straight up; outside 0..1 in the gap. */
internal fun ringShare(deg: Float): Float = (deg + RING_SWEEP / 2f) / RING_SWEEP

/**
 * An open ring like Apple's round gauges: [color] gives the tone at each share of it, on a dark bed
 * where it gives null, and a dot stands at [fraction].
 */
internal fun WidgetCanvas.ring(
    centreX: Int,
    centreY: Int,
    radius: Int,
    thick: Int,
    fraction: Float?,
    color: (share: Float, column: Int, row: Int) -> Int?
) {
    val dot = fine
    val r = radius / dot * dot
    val left = centreX - r
    val top = centreY - r
    val middle = r - thick / 2f
    val markDeg = fraction?.let { (it.coerceIn(0f, 1f) - 0.5f) * RING_SWEEP }
    val markX = markDeg?.let { r + middle * sin(it.rad) }
    val markY = markDeg?.let { r - middle * cos(it.rad) }
    shape(left, top, 2 * r, 2 * r) { x, y, column, row ->
        val dx = x - r
        val dy = y - r
        val from = hypot(dx, dy)
        val toMark = if (markX != null && markY != null) hypot(x - markX, y - markY) else Float.MAX_VALUE
        val share = ringShare(atan2(dx, -dy) * 180f / PI.toFloat())
        when {
            toMark <= thick * 0.62f -> ink.primary
            // The ring stands back from its mark
            toMark <= thick * 0.62f + 1.3f * dot -> 0
            from > r || from < r - thick || share !in 0f..1f -> 0
            else -> color(share, column, row) ?: ink.track
        }
    }
}

/** The compass of the Wind card, [card] pixels to its full width. Without a direction the ring stands alone. */
internal fun WidgetCanvas.compass(centreX: Int, centreY: Int, card: Float, fromDeg: Float?) {
    val dot = fine
    val half = ((WindCompass.DOT + WindCompass.DOT_RADIUS) * card / dot).roundToInt() + 1
    val head = WindCompass.headDeg(fromDeg ?: 0f).rad
    val shaftHalf = max(card * 0.0065f, 0.95f * dot)
    shape(centreX - half * dot, centreY - half * dot, 2 * half * dot, 2 * half * dot) { x, y, _, _ ->
        val dx = x - half * dot
        val dy = y - half * dot
        val along = dx * sin(head) - dy * cos(head)
        val across = abs(dx * cos(head) + dy * sin(head))
        fun arrow(grow: Float): Boolean {
            if (fromDeg == null) return false
            val u = along / card
            val onShaft = across <= shaftHalf + grow &&
                (u in WindCompass.SHAFT_INNER..WindCompass.NOTCH || -u in WindCompass.SHAFT_INNER..WindCompass.DOT)
            val barbHalf = max(WindCompass.BARB_HALF * card, 2.6f * dot)
            val toTip = (WindCompass.TIP * card + grow - along) / ((WindCompass.TIP - WindCompass.BARB) * card)
            val onHead = toTip >= 0f && across <= toTip * barbHalf + grow && u >= WindCompass.BARB - grow / card
            val onDot = hypot(along + WindCompass.DOT * card, across) <= max(WindCompass.DOT_RADIUS * card, 1.6f * dot) + grow
            return onShaft || onHead || onDot
        }
        val r = hypot(dx, dy) / card
        when {
            arrow(0f) -> ink.primary
            r < WindCompass.INNER || r > WindCompass.OUTER || arrow(1.5f * dot) -> 0
            else -> {
                val deg = atan2(dx, -dy) * 180f / PI.toFloat()
                // A small dial has no room for a tick every five degrees
                val step = listOf(5, 10, 15).first { it.toFloat().rad * WindCompass.INNER * card >= 2.6f * dot || it == 15 }
                val tick = ((deg / step).roundToInt() * step + 360) % 360
                val isMajor = tick % WindCompass.MAJOR_STEP_DEG == 0
                val off = abs(sin((deg - tick).rad)) * r * card
                when {
                    off > if (isMajor) 0.95f * dot else 0.55f * dot -> 0
                    else -> WidgetCanvas.faded(ink.primary, if (isMajor) 150 else 84)
                }
            }
        }
    }
}

/** The barometer of the Pressure card: ticks that light up around the needle. */
internal fun WidgetCanvas.barometer(centreX: Int, centreY: Int, card: Float, needleDeg: Float?) {
    val dot = fine
    val half = (PressureGauge.NEEDLE_OUTER * card / dot).roundToInt() + 1
    val step = listOf(6f, 9f, 14f).first { it.rad * PressureGauge.INNER * card >= 2.2f * dot || it == 14f }
    val ticks = (PressureGauge.HALF_SWEEP_DEG / step).toInt()
    val needleHalf = max(card * 0.0125f, 1.05f * dot)
    shape(centreX - half * dot, centreY - half * dot, 2 * half * dot, 2 * half * dot) { x, y, _, _ ->
        val dx = x - half * dot
        val dy = y - half * dot
        val r = hypot(dx, dy) / card
        val deg = atan2(dx, -dy) * 180f / PI.toFloat()
        fun across(target: Float) = abs(sin((deg - target).rad)) * r * card
        val tick = (deg / step).roundToInt().coerceIn(-ticks, ticks) * step
        when {
            r < PressureGauge.NEEDLE_INNER || r > PressureGauge.NEEDLE_OUTER -> 0
            needleDeg != null && abs(deg - needleDeg) < 30f && across(needleDeg) <= needleHalf -> ink.primary
            r < PressureGauge.INNER || r > PressureGauge.OUTER || across(tick) > 0.55f * dot -> 0
            needleDeg != null && abs(tick - needleDeg) < step * 0.8f -> 0
            else -> WidgetCanvas.faded(ink.primary, (56 + 178 * (needleDeg?.let { PressureGauge.glow(tick, it) } ?: 0f)).roundToInt())
        }
    }
}

/** Rising, falling or steady, as in the middle of the barometer. */
internal fun WidgetCanvas.trendSign(centreX: Int, centreY: Int, halfDp: Float, trend: String?) {
    val half = dots(halfDp)
    val bar = 2 * fine
    when (trend) {
        "Rising", "Falling" -> {
            rect(centreX - fine, centreY - half, bar, 2 * half, ink.primary)
            for (i in 0 until half / fine) {
                val y = if (trend == "Rising") centreY - half + i * fine else centreY + half - (i + 1) * fine
                rect(centreX - fine - i * fine, y, bar, fine, ink.primary)
                rect(centreX - fine + i * fine, y, bar, fine, ink.primary)
            }
        }
        "Steady" -> for (side in listOf(-1, 1)) rect(centreX - half, centreY + side * 2 * fine - fine, 2 * half, bar, ink.primary)
    }
}

/**
 * The sun's way over the day, from edge to edge, with the horizon and the sun where it is. Returns where the horizon lies.
 *
 * @param fade where the way ends in the open instead of at an edge, it comes and goes over so many pixels.
 * @param hasHorizon whether the horizon is drawn too, as wide as the way.
 */
internal fun WidgetCanvas.sunPath(area: Area, card: SunCard, fade: Int = 0, hasHorizon: Boolean = true): Int {
    val dot = fine
    val thick = dots(3.2f)
    val sun = sunSize()
    val amplitude = (area.height - sun) / 2f
    fun level(x: Float) = area.top + sun / 2 + amplitude * (1f - card.height((x - area.left) / area.width))
    val horizon = (area.top + sun / 2 + amplitude * (1f - card.horizon)).roundToInt()
    val sunX = sunX(area, card, sun)
    val sunY = level(sunX)
    val columns = area.width / dot
    var last = level(area.left.toFloat())
    for (column in 0 until columns) {
        val x = area.left + column * dot
        val now = level(x + dot / 2f)
        val from = ((min(last, now) - thick / 2) / dot).roundToInt() * dot
        val to = max(((max(last, now) + thick / 2) / dot).roundToInt() * dot, from + thick)
        // In steps, like every other light
        val seen = if (fade == 0) 1f else ceil(min(x + dot - area.left, area.right - x).toFloat() / fade * 5f).coerceIn(1f, 5f) / 5f
        var y = from
        while (y < to) {
            val toSun = hypot(x + dot / 2f - sunX, y + dot / 2f - sunY)
            if (toSun > sun / 2f + 1.5f * dot) rect(x, y, dot, dot, WidgetCanvas.faded(ink.primary, ((if (y < horizon) 190 else 80) * seen).roundToInt()))
            y += dot
        }
        if (hasHorizon && (abs(x + dot / 2f - sunX) > sun / 2f + 1.5f * dot || abs(horizon - sunY) > sun / 2f + 1.5f * dot)) {
            rect(x, horizon, dot, dot, WidgetCanvas.faded(ink.primary, 140))
        }
        last = now
    }
    val left = ((sunX - sun / 2f) / dot).roundToInt() * dot
    val top = ((sunY - sun / 2f) / dot).roundToInt() * dot
    disc(left, top, sun, if (card.isUp) ink.shade(WidgetParts.SUN_COLOR) else WidgetCanvas.faded(ink.primary, 110), ink.primary)
    return horizon
}

/** The columns the sun of [sunPath] takes from the horizon, none when it stands clear of it. */
internal fun WidgetCanvas.sunSpan(area: Area, card: SunCard, horizon: Int): IntRange {
    val sun = sunSize()
    val x = sunX(area, card, sun)
    val y = area.top + sun / 2 + (area.height - sun) / 2f * (1f - card.height((x - area.left) / area.width))
    val reach = sun / 2f + 1.5f * fine
    return if (abs(horizon - y) > reach) IntRange.EMPTY else (x - reach - fine / 2f).roundToInt()..(x + reach - fine / 2f).roundToInt()
}

private fun WidgetCanvas.sunSize() = dots(10f).let { if (it / fine % 2 == 0) it else it + fine }

private fun sunX(area: Area, card: SunCard, sun: Int) = (area.left + card.now * area.width).coerceIn(area.left + sun / 2f, area.right - sun / 2f)

/** A round spot of [size] pixels with a rim one dot wide. */
internal fun WidgetCanvas.disc(left: Int, top: Int, size: Int, fill: Int, rim: Int = fill) {
    val r = size / 2f
    shape(left, top, size, size) { x, y, _, _ ->
        val d = hypot(x - r, y - r)
        if (d > r) 0 else if (d > r - fine) rim else fill
    }
}

internal val Float.rad: Float get() = this * PI.toFloat() / 180f
