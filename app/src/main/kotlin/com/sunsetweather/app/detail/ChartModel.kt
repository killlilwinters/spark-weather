package com.sunsetweather.app.detail

import com.sunsetweather.core.model.HourlyIconKind

/**
 * What a [PixelChart] shows. The chart is [slots] units wide (hours, usually). Line values are
 * sampled at slot boundaries, so they carry `slots + 1` entries; bar values carry `slots`. NaN
 * leaves a gap. Build instances inside `remember`: the raster is cached per instance.
 */
internal class ChartSpec(
    val slots: Int,
    val min: Float,
    val max: Float,
    val lines: List<ChartLine> = emptyList(),
    val bars: ChartBars? = null,
    val band: ChartBand? = null,
    /** Horizontal gridlines with their labels at the right edge. */
    val yTicks: List<ChartTick> = emptyList(),
    /** Labelled gridlines written inside the plot, such as intensity levels. */
    val levels: List<ChartTick> = emptyList(),
    /** Dotted vertical gridlines, labelled under the plot. */
    val xTicks: List<ChartTick> = emptyList(),
    val top: ChartTop? = null,
    val markers: List<ChartMarker> = emptyList(),
    /** Slot position of the present; everything left of it is dimmed. */
    val now: Float? = null,
    /** A single emphasised gridline, such as the horizon. */
    val baseline: Float? = null
)

internal class ChartTick(val at: Float, val label: String)

internal class ChartLine(
    val values: FloatArray,
    /** ARGB for a value, so a line can change colour with height. */
    val color: (Float) -> Int,
    val thickness: Int = 2,
    val fill: ChartFill? = null,
    val dashed: Boolean = false,
    /** Whether the crosshair puts a dot on this line. */
    val tracked: Boolean = true
)

/** Vertical gradient under a line or inside a band, ordered-dithered. [stops] run top to bottom. */
internal class ChartFill(val stops: IntArray)

internal class ChartBars(val values: FloatArray, val color: (Int) -> Int)

internal class ChartBand(val lower: FloatArray, val upper: FloatArray, val fill: ChartFill)

/** The strip above the plot. */
internal sealed interface ChartTop {
    /** One label per slot; nulls are skipped. */
    class Labels(val labels: List<String?>) : ChartTop

    class Icons(val icons: List<HourlyIconKind?>) : ChartTop

    /** Wind direction the wind comes from, per slot, drawn as the way it blows. */
    class Arrows(val fromDeg: List<Float?>) : ChartTop

    class Trends(val trends: List<Trend?>) : ChartTop
}

internal class ChartMarker(val slot: Float, val value: Float, val label: String? = null)

internal fun solid(argb: Long): (Float) -> Int {
    val color = argb.toInt()
    return { color }
}
