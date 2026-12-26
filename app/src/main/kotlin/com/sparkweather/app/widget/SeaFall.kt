package com.sparkweather.app.widget

import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.shaders.bayer8
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Rain or snow in front of a moving sea. Everything falls a whole number of times through the window in
 * one loop, so that the end of the loop meets its beginning.
 */
internal class SeaFall(private val columns: Int, private val rows: Int, cellDp: Float, private val scene: WeatherSceneState, seed: Int) {
    private class Drop(val x: Float, val start: Float, val times: Int, val length: Int, val strength: Float, val sway: Float, val swayAt: Float)

    private val isSnow = scene.condition.isSnow
    private val drops: List<Drop>

    init {
        val random = Random(seed)
        val heightDp = rows * cellDp
        val areaDp = columns * cellDp * heightDp
        val count = if (scene.precipIntensity <= LEAST) 0 else (areaDp / 10_000f * if (isSnow) SNOW * scene.precipIntensity else RAIN * (0.25f + scene.precipIntensity)).roundToInt()
        drops = List(count) {
            // Half of it is further away: slower, shorter and fainter
            val near = random.nextFloat()
            val speed = if (isSnow) 24f + 22f * near else 330f + 190f * near
            Drop(
                x = random.nextFloat() * columns,
                start = random.nextFloat(),
                times = (speed * SeaWindow.LOOP_S / heightDp).roundToInt().coerceAtLeast(1),
                length = if (isSnow) 1 else ((7f + 9f * near) / cellDp).roundToInt().coerceAtLeast(2),
                strength = if (isSnow) 0.55f + 0.4f * near else 0.16f + 0.34f * near,
                sway = if (isSnow) (3f + 5f * random.nextFloat()) / cellDp else 0f,
                swayAt = random.nextFloat()
            )
        }
    }

    val isDry: Boolean get() = drops.isEmpty()

    /** Lays the fall at [t], a share of the loop, over [picture]. Never on [isCalm] cells, which hold text. */
    fun draw(picture: IntArray, t: Float, isCalm: BooleanArray) {
        for (drop in drops) {
            val way = drop.start + t * drop.times
            val y = ((way - way.toInt()) * (rows + drop.length)).toInt()
            val x = (drop.x + drop.sway * sin((drop.swayAt + t) * 2f * PI.toFloat())).roundToInt()
            if (x !in 0 until columns) continue
            for (i in 0 until drop.length) {
                val row = y - i
                val at = row * columns + x
                if (row !in 0 until rows || isCalm[at]) continue
                // Bright at the tip, and thinning out above it in the grid's own pattern
                val fade = 1f - i / drop.length.toFloat()
                if (!isSnow && fade < bayer8(x, row) * 0.7f) continue
                picture[at] = WidgetCanvas.mix(picture[at], if (isSnow) FLAKE else WATER, drop.strength * (0.5f + 0.5f * fade))
            }
        }
    }

    private companion object {
        const val LEAST = 0.04f

        /** Drops and flakes in the air at once, for 10,000 square dp. */
        const val RAIN = 26f
        const val SNOW = 22f
        const val WATER = 0xFFDBEDFA.toInt()
        const val FLAKE = 0xFFF5FAFF.toInt()
    }
}
