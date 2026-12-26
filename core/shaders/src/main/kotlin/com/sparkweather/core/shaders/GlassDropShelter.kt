package com.sparkweather.core.shaders

import androidx.compose.ui.geometry.Offset
import kotlin.math.min

/**
 * The cards that lie over the water on the glass. They are glass themselves and keep what is on
 * them dry, so a drop is only seen beside them, cut where a card covers it. Behind their frost
 * nothing as small as a drop could be made out.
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
