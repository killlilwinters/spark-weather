package com.pixelweather.app.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal object DetailColors {
    val Sheet = Color(0xFF191D23)
    val Card = Color(0xFF252A32)
    val CardRaised = Color(0xFF39414C)
    val Divider = Color(0x1FFFFFFF)
    val Accent = Color(0xFF45D6F7)
    val Rain = Color(0xFF45D6F7)
    val Snow = Color(0xFFF2F7FF)
    val Muted = Color(0xFF8C97A6)
    val Faint = Color(0xFF5B6573)
}

/** Size of one virtual pixel on the sheet, from the user's pixel grid setting. */
internal val LocalPixelCell = staticCompositionLocalOf { 2f }

/**
 * Rectangle whose rounded corners are cut in whole virtual pixels, so the curve reads as pixel art
 * and never anti-aliases.
 */
@Immutable
internal data class PixelSteppedShape(
    val radius: Dp,
    val cellPx: Float,
    val roundBottom: Boolean = true
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { radius.toPx() }.coerceAtMost(minOf(size.width, size.height) / 2f)
        return Outline.Generic(steppedPath(size, r, cellPx.coerceAtLeast(1f), roundBottom))
    }
}

internal fun steppedPath(size: Size, radius: Float, cell: Float, roundBottom: Boolean): Path {
    val rows = ceil(radius / cell).toInt()
    val insets = FloatArray(rows) { row ->
        val dy = radius - (row + 0.5f) * cell
        val inset = radius - sqrt((radius * radius - dy * dy).coerceAtLeast(0f))
        (inset / cell).roundToInt() * cell
    }
    val w = size.width
    val h = size.height
    return Path().apply {
        if (rows == 0) {
            moveTo(0f, 0f)
            lineTo(w, 0f)
        } else {
            moveTo(insets[0], 0f)
            lineTo(w - insets[0], 0f)
            // Top right, stepping out and down
            for (row in 0 until rows) {
                lineTo(w - insets[row], row * cell)
                lineTo(w - insets[row], (row + 1) * cell)
            }
        }
        if (roundBottom && rows > 0) {
            for (row in rows - 1 downTo 0) {
                lineTo(w - insets[row], h - (row + 1) * cell)
                lineTo(w - insets[row], h - row * cell)
            }
            lineTo(insets[0], h)
            for (row in 0 until rows) {
                lineTo(insets[row], h - row * cell)
                lineTo(insets[row], h - (row + 1) * cell)
            }
        } else {
            lineTo(w, h)
            lineTo(0f, h)
        }
        // Top left, back up to the start
        for (row in rows - 1 downTo 0) {
            lineTo(insets[row], (row + 1) * cell)
            lineTo(insets[row], row * cell)
        }
        close()
    }
}

/** A stepped rounded rectangle on the current pixel grid. */
@Composable
internal fun pixelRounded(radius: Dp): Shape {
    val cell = LocalPixelCell.current
    val density = LocalDensity.current
    return androidx.compose.runtime.remember(radius, cell, density) { PixelSteppedShape(radius, cell) }
}
