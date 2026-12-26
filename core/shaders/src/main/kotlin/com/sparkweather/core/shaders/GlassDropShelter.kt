package com.sparkweather.core.shaders

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import kotlin.math.min

/**
 * The cards that lie over the water on the glass. They are glass themselves and keep what is on
 * them dry, so a drop is only sharp beside them, cut where a card covers it. What goes on behind
 * their frost is in the blurred sky they show, see [drawWaterBehindFrost].
 *
 * Plain numbers for the shader, in screen pixels from the corner of the city screen: left, top,
 * right and bottom of each card, and the radius of its corners. Places left over have no size.
 */
internal class GlassDropShelter {
    val rects = FloatArray(MOST_CARDS * 4)
    val radii = FloatArray(MOST_CARDS)
    var count = 0
        private set

    /** Takes the cards that are in view of a screen of [width] by [height] whose corner is at [origin]. */
    fun take(cards: Collection<CardWeatherBounds>, origin: Offset, width: Float, height: Float) {
        count = 0
        for (card in cards) {
            val rect = card.rectInRoot
            val left = rect.left - origin.x
            val top = rect.top - origin.y
            val right = rect.right - origin.x
            val bottom = rect.bottom - origin.y
            val isInView = right > left && bottom > top && right > 0f && bottom > 0f && left < width && top < height
            if (!isInView || count == MOST_CARDS) continue
            rects[count * 4] = left
            rects[count * 4 + 1] = top
            rects[count * 4 + 2] = right
            rects[count * 4 + 3] = bottom
            radii[count] = min(card.cornerRadiusPx, min(right - left, bottom - top) * 0.5f)
            count++
        }
        rects.fill(0f, count * 4)
        radii.fill(0f, count)
    }

    companion object {
        /** More than are ever in view, also of two pages side by side in a swipe. */
        const val MOST_CARDS = 24
    }
}

/**
 * The water as it is before the frost of the cards blurs it, onto the small picture of the sky that
 * all cards share, [widthDp] by [heightDp] of screen. The blur is wider than most drops and leaves
 * a soft light that moves with each, so they are drawn plain.
 */
internal fun DrawScope.drawWaterBehindFrost(water: GlassDropSimulation, widthDp: Float, heightDp: Float) {
    if (!water.hasWater || widthDp <= 0f || heightDp <= 0f) return
    scale(size.width / widthDp, size.height / heightDp, pivot = Offset.Zero) {
        for (i in 0 until GlassDropSimulation.MAX_DROPS) {
            val r = water.radius[i]
            if (!water.live[i] || r < SEEN_FROM_DP) continue
            val middle = Offset(water.x[i], water.y[i])
            // Shade on the side of the light, which gathers on the other, as in the drop itself
            drawCircle(FROSTED_SHADE, r * FROSTED_SPREAD, middle - Offset(0f, r * FROSTED_APART))
            drawCircle(FROSTED_LIGHT, r * FROSTED_SPREAD, middle + Offset(0f, r * FROSTED_APART))
        }
        for (i in 0 until GlassDropSimulation.MAX_FLAKES) {
            if (!water.flakeLive[i]) continue
            drawCircle(FROSTED_LIGHT, water.flakeArm[i] * FROSTED_FLAKE, Offset(water.flakeX[i], water.flakeY[i]), alpha = water.flakeIce[i].coerceIn(0f, 1f))
        }
    }
}

/** Smaller drops leave nothing after the blur. */
private const val SEEN_FROM_DP = 1.5f
private const val FROSTED_SPREAD = 1.15f
private const val FROSTED_APART = 0.7f
private const val FROSTED_FLAKE = 0.8f
/** Faint enough that the grey figures on a card can still be read over the largest drop. */
private val FROSTED_SHADE = Color(0x73050A10)
private val FROSTED_LIGHT = Color(0x5CC4DAEE)
