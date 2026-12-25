package com.sparkweather.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.sparkweather.core.model.WeatherSnapshot
import com.sparkweather.core.shaders.FrostOnCard
import com.sparkweather.core.shaders.FrozenGlassStyle
import com.sparkweather.core.shaders.GlassIce
import com.sparkweather.core.shaders.frostBetween
import com.sparkweather.core.shaders.frostStrength
import com.sparkweather.core.shaders.frostTowards
import kotlinx.coroutines.flow.first

/** The glass buttons that belong to a city's screen. The dock is shared by all cities, their ice is not. */
internal enum class FreezingButton { MAP, PAGES, LIST, BACK }

/** The ice that has been broken: per city and button, until the app is started anew. */
@Stable
internal class ThawedGlass {
    private val thawed = mutableStateMapOf<Pair<String, FreezingButton>, Unit>()

    fun isThawed(cityId: String, button: FreezingButton): Boolean = (cityId to button) in thawed

    fun thaw(cityId: String, button: FreezingButton) {
        thawed[cityId to button] = Unit
    }

    /** Freezes again all that was broken in the lab, whose cold is not a city's own. */
    fun refreezeLab() {
        thawed.keys.removeAll { (city, _) -> city.startsWith(LAB) }
    }

    companion object {
        /** Lives as long as the process, so ice stays broken when the screen is made again. */
        val ofThisRun = ThawedGlass()

        private const val LAB = "lab:"

        /** Stands for a city while the lab says how cold it is. */
        fun inLab(cityId: String) = LAB + cityId
    }
}

/** The temperature that freezes a city's glass. Null, and so no frost, without a real forecast. */
internal fun WeatherSnapshot.frostTemperatureC(): Float? =
    if (isLive) current.tempExactC ?: current.tempC.toFloat() else null

/** How cold the lab makes the ice of one city. The others keep their own weather, so that one can swipe between. */
internal data class LabCold(val cityId: String, val tempC: Float)

/** What decides about the ice of a page's city. */
internal data class CityCold(val cityId: String, val tempC: Float?)

/**
 * Lays frost on the buttons as the pages move, from the same [PagerSkyPosition] as the sky. It runs only
 * while something changes: on frozen glass at rest, and between two warm cities, nothing is written.
 */
@Stable
internal class CityFrost(
    private val pager: PagerState,
    private val thawed: ThawedGlass,
    private val coldOf: (page: Int) -> CityCold
) {
    private val buttons = FreezingButton.entries
    private val ices = buttons.map { button ->
        // The city in view as the finger lands is the one whose ice it breaks
        GlassIce(seed = SEED + 31 * button.ordinal) {
            val city = coldOf(pager.currentPage)
            if (strength(city, button) > 0f) ({ thawed.thaw(city.cityId, button) }) else null
        }
    }
    private val steps = buttons.map { FrostStep() }

    fun of(button: FreezingButton): GlassIce = ices[button.ordinal]

    private fun strength(city: CityCold, button: FreezingButton): Float {
        val strength = frostStrength(city.tempC)
        return if (strength > 0f && thawed.isThawed(city.cityId, button)) 0f else strength
    }

    private fun position() = PagerSkyPosition.of(
        page = pager.currentPage,
        offset = pager.currentPageOffsetFraction,
        settled = pager.settledPage,
        target = pager.targetPage,
        isScrolling = pager.isScrollInProgress,
        last = pager.pageCount - 1
    )

    private fun aim(position: Long, button: FreezingButton, step: FrostStep) {
        val left = PagerSkyPosition.left(position)
        step.isBetween = PagerSkyPosition.isBetween(position)
        step.left = strength(coldOf(left), button)
        step.right = if (step.isBetween) strength(coldOf(left + 1), button) else step.left
        step.fraction = PagerSkyPosition.fraction(position)
    }

    private fun hasWork(): Boolean {
        val position = position()
        return buttons.any { button ->
            val step = steps[button.ordinal]
            aim(position, button, step)
            step.target != step.shown || step.isBetween != step.wasBetween
        }
    }

    /** [isHidden]: nobody sees the buttons, so what comes next is simply there. */
    suspend fun run(fades: Boolean, isHidden: () -> Boolean) {
        var isFirst = true
        var last = 0L
        while (true) {
            snapshotFlow { hasWork() }.first { it }
            withFrameNanos { now ->
                val seconds = if (now - last > LONGEST_FRAME_NS) FIRST_FRAME_S else (now - last) / 1e9f
                last = now
                val position = position()
                val isJump = isFirst || isHidden()
                isFirst = false
                buttons.forEach { button ->
                    val step = steps[button.ordinal]
                    aim(position, button, step)
                    step.advance(if (isJump) Float.MAX_VALUE else seconds)
                    show(step, ices[button.ordinal], fades)
                }
            }
        }
    }

    private fun show(step: FrostStep, ice: GlassIce, fades: Boolean) {
        val isFollowing = step.isFollowing && step.isBetween
        if (!fades) {
            // Grows in from the edge and back
            ice.strength = step.shown
            ice.alpha = 1f
            ice.otherAlpha = 0f
        } else if (isFollowing) {
            ice.strength = step.left
            ice.alpha = 1f - step.fraction
            ice.otherStrength = step.right
            ice.otherAlpha = step.fraction
        } else {
            val full = if (step.target > 0f) step.target else maxOf(ice.strength, step.shown)
            ice.strength = full
            ice.alpha = if (full > 0f) step.shown / full else 0f
            ice.otherAlpha = 0f
        }
    }

    private companion object {
        const val SEED = 1709
        const val LONGEST_FRAME_NS = 100_000_000L
        const val FIRST_FRAME_S = 1f / 60f
    }
}

/**
 * The frost on one button between two cities. It follows the pages exactly. Anything else, such as a new
 * forecast, broken ice or a jump over several cities, it catches up with in its own time.
 */
internal class FrostStep {
    var left = 0f
    var right = 0f
    var fraction = 0f
    var isBetween = false
    var wasBetween = false
        private set
    var shown = 0f
        private set

    /** It has caught up, and moves with the pages from here. */
    var isFollowing = true
        private set
    val target: Float get() = if (isBetween) frostBetween(left, right, fraction) else left

    fun advance(seconds: Float) {
        val goal = target
        val isArriving = wasBetween && !isBetween && kotlin.math.abs(goal - shown) < ARRIVAL
        val moves = isFollowing && (isBetween || isArriving)
        shown = if (moves || seconds == Float.MAX_VALUE) goal else frostTowards(shown, goal, seconds)
        isFollowing = shown == goal
        wasBetween = isBetween
    }

    private companion object {
        /** A fling's last frame may still be some way from the page it lands on. */
        const val ARRIVAL = 0.35f
    }
}

/** Null while the setting is off: then there is no ice at all, only the usual buttons. */
@Composable
internal fun rememberCityFrost(
    isEnabled: Boolean,
    pager: PagerState,
    fades: Boolean,
    isHidden: () -> Boolean,
    coldOf: (page: Int) -> CityCold
): CityFrost? {
    if (!isEnabled) return null
    val currentCold = rememberUpdatedState(coldOf)
    val currentHidden = rememberUpdatedState(isHidden)
    val frost = remember(pager) { CityFrost(pager, ThawedGlass.ofThisRun) { currentCold.value(it) } }
    LaunchedEffect(frost, fades) { frost.run(fades) { currentHidden.value() } }
    return frost
}

/** [FrozenGlassStyle.OnCards], an experiment: [content] is one card, or several of the same corners. */
@Composable
internal fun FrostedCard(index: Int, cornerRadius: Dp, tempC: Float?, content: @Composable () -> Unit) {
    if (!FrozenGlassStyle.OnCards) return content()
    Box {
        content()
        FrostOnCard(seed = 4711 + index, cornerRadius = cornerRadius, strength = { frostStrength(tempC) }, modifier = Modifier.matchParentSize())
    }
}
