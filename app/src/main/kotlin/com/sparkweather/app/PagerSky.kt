package com.sparkweather.app

import androidx.compose.foundation.pager.PagerState
import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.shaders.SkyAim
import kotlin.math.abs
import kotlin.math.floor

/**
 * Tells the sky where the pages are, so that the weather changes with the finger: between two
 * cities it is asked for the weather between theirs.
 *
 * Called on every tick of the sky and never in composition. [sceneOf] gives the weather of a page
 * and [cityOf] says which city that is.
 */
internal class PagerSky(
    private val pager: PagerState,
    private val sceneOf: (page: Int) -> WeatherSceneState,
    private val cityOf: (page: Int) -> Any?,
    /** Where the pages are going. */
    private val target: () -> Int = { pager.targetPage }
) : (SkyAim) -> Unit {
    override fun invoke(aim: SkyAim) {
        val position = PagerSkyPosition.of(
            page = pager.currentPage,
            offset = pager.currentPageOffsetFraction,
            settled = pager.settledPage,
            target = target(),
            isScrolling = pager.isScrollInProgress,
            last = pager.pageCount - 1
        )
        if (PagerSkyPosition.isBetween(position)) {
            val left = PagerSkyPosition.left(position)
            aim.between(sceneOf(left), sceneOf(left + 1), PagerSkyPosition.fraction(position))
        } else {
            val page = PagerSkyPosition.left(position)
            aim.rest(sceneOf(page), cityOf(page), arrivesByMoving = PagerSkyPosition.arrivesByMoving(position))
        }
    }
}

/**
 * What a pager's position means for the sky, packed into one number so that nothing is allocated
 * on a tick: the page on the left, how far the next one is in, and whether pages are moving there.
 */
internal object PagerSkyPosition {
    /** Closer to a page than this is on it: where a pager comes to rest is never quite a whole number. */
    private const val ON_A_PAGE = 0.001f
    private const val MOVING = 4f
    private const val FRACTION_STEPS = 1_000_000

    fun of(page: Int, offset: Float, settled: Int, target: Int, isScrolling: Boolean, last: Int): Long {
        // The dock's button and a quick finger on its dots cross several cities. The cities between are not weather to show on
        // the way: the sky changes once, to where the pages are going.
        if (isScrolling && abs(target - settled) > 1) return pack(target.coerceIn(0, last.coerceAtLeast(0)), 0f, isMoving = true)
        val at = (page + offset).coerceIn(0f, last.coerceAtLeast(0).toFloat())
        val left = floor(at).toInt()
        val fraction = at - left
        return when {
            // A swipe that ends here was followed all the way, and needs no word of it
            fraction < ON_A_PAGE -> pack(left, 0f, isMoving = false)
            fraction > 1f - ON_A_PAGE -> pack(left + 1, 0f, isMoving = false)
            else -> pack(left, fraction, isMoving = true)
        }
    }

    private fun pack(left: Int, fraction: Float, isMoving: Boolean): Long =
        left.toLong() * 8 * FRACTION_STEPS + (fraction * FRACTION_STEPS).toLong().coerceIn(0, FRACTION_STEPS - 1L) * 8 +
            (if (isMoving) MOVING.toLong() else 0L)

    fun left(position: Long): Int = (position / (8L * FRACTION_STEPS)).toInt()
    fun fraction(position: Long): Float = (position / 8 % FRACTION_STEPS) / FRACTION_STEPS.toFloat()
    fun isBetween(position: Long): Boolean = position / 8 % FRACTION_STEPS != 0L
    fun arrivesByMoving(position: Long): Boolean = position % 8 == MOVING.toLong()
}

/** The weather of each page, made once for each forecast and not on every tick. */
internal class PageScenes {
    private var forecasts = arrayOfNulls<Any>(8)
    private var overrides = arrayOfNulls<Any>(8)
    private var scenes = arrayOfNulls<WeatherSceneState>(8)

    /** The scene last [put] for [page], if it was made from [forecast] and [override]. */
    fun find(page: Int, forecast: Any, override: Any?): WeatherSceneState? =
        if (page < scenes.size && forecasts[page] === forecast && overrides[page] == override) scenes[page] else null

    fun put(page: Int, forecast: Any, override: Any?, scene: WeatherSceneState): WeatherSceneState {
        if (page >= scenes.size) {
            forecasts = forecasts.copyOf(page + 8)
            overrides = overrides.copyOf(page + 8)
            scenes = scenes.copyOf(page + 8)
        }
        forecasts[page] = forecast
        overrides[page] = override
        scenes[page] = scene
        return scene
    }
}
