package com.sunsetweather.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelTinyIcon
import com.sunsetweather.core.model.SavedLocation
import com.sunsetweather.core.shaders.LocalAccessibilityStyle

/**
 * The row of glass at the foot of the screen: map, pages and list on a city, the search bar on the
 * list. Measured on the iPhone, so both screens keep it in the same place and at the same height.
 */
internal object Dock {
    val Height = 48.dp
    val Side = 28.dp

    /** From the foot of the window to the dock, given the height of the system's navigation bar. */
    fun bottom(navigationBar: Dp): Dp = (navigationBar + 4.dp).coerceAtLeast(28.dp)

    /** What the dock covers, with a little room above it. */
    fun cover(navigationBar: Dp): Dp = bottom(navigationBar) + Height + 16.dp

    // Pages
    const val MaxPages = 12
    private val Slot = 6.dp
    private val Arrow = 11.dp
    private val SlotGap = 7.dp
    private val Ends = 18.dp

    /** The pages that get a dot: all of them, or [max] around the [current] one. */
    fun shownPages(count: Int, current: Int, max: Int = MaxPages): IntRange {
        if (count <= max) return 0 until count
        val first = (current - max / 2).coerceIn(0, count - max)
        return first until first + max
    }

    /** One page is a round button with just the arrow; every other page makes it longer. */
    fun pagesWidth(dots: Int): Dp = (Ends * 2 + Arrow + (Slot + SlotGap) * dots).coerceAtLeast(Height)

    /** Dots of [locations]; the arrow stands for the user's own place, and is what a tap goes to. */
    @Composable
    fun Pages(locations: List<SavedLocation>, currentPage: Int) {
        val increaseContrast = LocalAccessibilityStyle.current.increaseContrast
        fun tint(isCurrent: Boolean) = when {
            isCurrent -> Color(0xFFF6FAFF)
            increaseContrast -> Color(0xB3DDE7F2)
            else -> Color(0x80DDE7F2)
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(SlotGap),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isHome = locations.getOrNull(currentPage)?.isCurrentLocation ?: true
            PixelTinyIcon(type = "nav", tint = tint(isHome), modifier = Modifier.size(Arrow))
            shownPages(locations.size, currentPage).forEach { index ->
                if (locations[index].isCurrentLocation) return@forEach
                Box(Modifier.size(Slot), contentAlignment = Alignment.Center) {
                    val isCurrent = index == currentPage
                    Box(Modifier.size(if (isCurrent) 6.dp else 5.dp).background(tint(isCurrent)))
                }
            }
        }
    }

    /** Width of the glass that holds [Pages]. */
    fun pagesWidth(locations: List<SavedLocation>, currentPage: Int): Dp =
        pagesWidth(shownPages(locations.size, currentPage).count { !locations[it].isCurrentLocation })
}

/** The data credits under the last city. */
internal object Credits {
    /**
     * They scroll behind the search bar like everything else, but two lines of text through each
     * other are unreadable, so they fade as [bottom] nears [barTop] and are gone when they touch it.
     */
    fun alpha(bottom: Float, barTop: Float, fade: Float): Float = ((barTop - bottom) / fade).coerceIn(0f, 1f)
}
