package com.sparkweather.app.widget

import com.sparkweather.core.model.WaveForecast
import kotlin.math.roundToInt

/** The significant wave height of this and the coming hours. */
internal class WaveReading(val nowM: Float, val ahead: List<Float>) {
    val low: Float = ahead.min()
    val high: Float = ahead.max()

    companion object {
        const val HOURS = 24

        /** Null without a reading for the present hour. The hours end at the first one that is missing. */
        fun of(waves: WaveForecast?, nowSec: Long): WaveReading? {
            val now = waves?.heightAt(nowSec) ?: return null
            val ahead = generateSequence(0) { it + 1 }.take(HOURS + 1).map { waves.heightAt(nowSec + it * 3600L) }.takeWhile { it != null }
            return WaveReading(now, ahead.filterNotNull().toList())
        }
    }
}

/**
 * The Waves widget: a window onto the sea with waves as high as they are right now. The picture is the
 * message, so there is little text, and all of it stands in the sky.
 */
internal class WaveFace(private val parts: WidgetParts, private val content: WidgetSubject.Weather, private val waves: WaveReading) {
    private val canvas = parts.canvas
    private val ink = canvas.ink
    private val units = parts.units

    fun draw(layout: TileLayout) = with(canvas) {
        when (layout) {
            TileLayout.BEAD -> {
                val type = WidgetText.Body
                textCentred(units.waveHeight(waves.nowM), width / 2, (height * SeaWindow.horizonOf(layout) * 0.94f).roundToInt(), (width * 0.82f).roundToInt(), ink.primary, type, WidgetText.Small)
            }
            TileLayout.PILL -> pill()
            else -> window()
        }
    }

    private fun WidgetCanvas.pill() {
        val body = WidgetText.Body
        val small = WidgetText.Small
        val pad = px(20f)
        val room = width - 2 * pad
        val base = px(15f) + capHeight(WidgetText.Large)
        val value = line(units.waveHeight(waves.nowM), WidgetText.Large)
        value.draw(pad, base, ink.primary)
        // The name of the place only where it is not cut, and never in front of the sun
        if (widthDp < 250f) return
        val left = room - value.width - px(12f)
        listOf(body, small).firstOrNull { line(content.city, it).width <= left }?.let { type ->
            val name = line(content.city, type)
            name.draw(pad + value.width + px(14f), base, ink.primary)
        }
    }

    private fun WidgetCanvas.window() {
        val small = WidgetText.Small
        val body = WidgetText.Body
        val pad = px(if (widthDp < 150f) 13f else 16f)
        val room = width - 2 * pad
        val cityBase = pad + capHeight(body)
        text(content.city, pad, cityBase, room, ink.primary, body, small)
        val type = WidgetText.Number
        val valueBase = cityBase + px(9f) + capHeight(type)
        val (now, range) = units.waveHeightAndRange(waves.nowM, waves.low, waves.high)
        fit(now, room, type, WidgetText.Large).draw(pad, valueBase, ink.primary)
        text(range, pad, valueBase + px(8f) + capHeight(small), room, ink.primary, small)
    }
}
