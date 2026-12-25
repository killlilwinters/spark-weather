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
    val baseline: Float? = null,
    /** Tints everything above this value, such as the sky over the horizon. */
    val skyAbove: Float? = null,
    /** False when nothing is labelled at the right edge, and the plot takes the whole width. */
    val hasAxis: Boolean = true,
    /** A rule between the plot and its labels, for a chart in a frame. */
    val axisRule: Boolean = false,
    /** Figures written inside the top of the plot. */
    val figures: List<ChartFigure> = emptyList()
)

internal class ChartTick(val at: Float, val label: String)

internal class ChartLine(
    val values: FloatArray,
    /** ARGB for a value, so a line can change colour with height. */
    val color: (Float) -> Int,
    /** Stroke width in dp, drawn as whole virtual pixels. */
    val width: Float = LINE_WIDTH,
    val fill: ChartFill? = null,
    val dashed: Boolean = false,
    /** Whether the crosshair puts a dot on this line. */
    val tracked: Boolean = true
)

/** The width of a chart's main lines, in dp. */
internal const val LINE_WIDTH = 5f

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

internal class ChartMarker(
    val slot: Float,
    val value: Float,
    val label: String? = null,
    val kind: MarkerKind = MarkerKind.RING,
    /** The centre of a ring. */
    val color: Int = 0xFFFFFFFF.toInt()
)

internal enum class MarkerKind {
    /** A dot in a dark ring, over a line. */
    RING,

    /** A small dim dot on a line. */
    DOT,

    /** A large circle, hollow below the baseline and filled above it. */
    SUN
}

/** A large figure with an optional small [title] over it, at one top corner of the plot. */
internal class ChartFigure(val title: String?, val value: String, val muted: Boolean = false, val atEnd: Boolean = false)

internal fun solid(argb: Long): (Float) -> Int {
    val color = argb.toInt()
    return { color }
}
