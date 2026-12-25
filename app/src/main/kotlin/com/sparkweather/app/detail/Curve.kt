package com.sparkweather.app.detail

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sign

/**
 * The value of a series at [position], counted in slots. [smooth] runs a monotone cubic through the
 * points: it is rounded like the iPhone's lines, and never rises above or falls below the values it
 * joins. NaN where the slot itself has no value.
 */
internal fun curveAt(values: FloatArray, position: Float, smooth: Boolean = true): Float {
    val index = floor(position).toInt().coerceAtMost(values.lastIndex)
    val from = values.getOrNull(index) ?: return Float.NaN
    if (from.isNaN()) return Float.NaN
    val to = values.getOrNull(index + 1) ?: Float.NaN
    if (to.isNaN()) return from
    val t = position - index
    val step = to - from
    if (!smooth || step == 0f) return from + step * t
    val startSlope = slopeAt(values, index)
    val endSlope = slopeAt(values, index + 1)
    val t2 = t * t
    val t3 = t2 * t
    return from + step * (3 * t2 - 2 * t3) + startSlope * (t3 - 2 * t2 + t) + endSlope * (t3 - t2)
}

/** Flat at every turning point, and never steep enough to overshoot a neighbour. */
private fun slopeAt(values: FloatArray, index: Int): Float {
    val at = values[index]
    val before = at - (values.getOrNull(index - 1) ?: Float.NaN)
    val after = (values.getOrNull(index + 1) ?: Float.NaN) - at
    if (before.isNaN() || after.isNaN()) return if (before.isNaN() && after.isNaN()) 0f else if (before.isNaN()) after else before
    if (before == 0f || after == 0f || before.sign != after.sign) return 0f
    val mean = (before + after) / 2f
    return mean.sign * min(abs(mean), 3f * min(abs(before), abs(after)))
}
