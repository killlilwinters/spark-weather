package com.sunsetweather.app.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.shaders.LocalAccessibilityStyle
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal object DetailColors {
    val Sheet = Color(0xFF191D23)
    val Card = Color(0xFF252A32)
    val CardRaised = Color(0xFF39414C)
    val Divider: Color get() = if (PixelWeatherPalette.increaseContrast) Color(0x73FFFFFF) else Color(0x1FFFFFFF)
    val Accent = Color(0xFF45D6F7)
    val Rain = Color(0xFF45D6F7)
    val Snow = Color(0xFFF2F7FF)
    val Muted: Color get() = if (PixelWeatherPalette.increaseContrast) Color(0xFFC2CCDA) else Color(0xFF8C97A6)
    val Faint: Color get() = if (PixelWeatherPalette.increaseContrast) Color(0xFFAAB5C4) else Color(0xFF5B6573)
}

/** Cards, charts and controls keep this from the sheet's edges. */
internal val SheetMargin = 16.dp

/** Section headings line up with the text inside the cards. */
internal val HeadingInset = SheetMargin + 16.dp

/** Size of one virtual pixel on the sheet, from the user's pixel grid setting. */
internal val LocalPixelCell = staticCompositionLocalOf { 2f }

/** The user's glass transparency setting, for glass inside the scrolling content. */
internal val LocalGlassTint = staticCompositionLocalOf { 0.5f }

/**
 * How far each row of virtual pixels is cut in at a rounded corner, outermost row first. Whole
 * cells, so the curve reads as pixel art and never anti-aliases.
 *
 * Shapes here are drawn as plain rectangles. A path, filled or used as a clip, makes the renderer
 * build a coverage mask on the CPU, and under a path clip it does so again for every small rectangle
 * inside, on every frame.
 */
internal fun cornerInsets(radius: Float, cell: Float): FloatArray =
    FloatArray(ceil(radius / cell).toInt()) { row ->
        val dy = radius - (row + 0.5f) * cell
        val inset = radius - sqrt((radius * radius - dy * dy).coerceAtLeast(0f))
        (inset / cell).roundToInt() * cell
    }

/** A stepped rounded rectangle on the current pixel grid, behind the content. */
@Composable
internal fun Modifier.pixelBackground(color: Color, radius: Dp): Modifier {
    val cell = LocalPixelCell.current.coerceAtLeast(1f)
    val hasEdge = LocalAccessibilityStyle.current.increaseContrast
    return drawWithCache {
        val corner = radius.toPx().coerceAtMost(size.minDimension / 2f)
        val insets = cornerInsets(corner, cell)
        val straight = (size.height - 2 * insets.size * cell).coerceAtLeast(0f)
        onDrawBehind {
            insets.forEachIndexed { row, inset ->
                val width = Size(size.width - 2 * inset, cell)
                drawRect(color, Offset(inset, row * cell), width)
                drawRect(color, Offset(inset, size.height - (row + 1) * cell), width)
            }
            drawRect(color, Offset(0f, insets.size * cell), Size(size.width, straight))
            if (hasEdge) drawSteppedEdge(insets, cell, ContrastEdge)
        }
    }
}

/** A one-cell stepped outline with no fill, around a chart that sits in a frame. */
@Composable
internal fun Modifier.pixelFrame(radius: Dp): Modifier {
    val cell = LocalPixelCell.current.coerceAtLeast(1f)
    val color = if (LocalAccessibilityStyle.current.increaseContrast) ContrastEdge else DetailColors.Divider
    return drawWithCache {
        val insets = cornerInsets(radius.toPx(), cell)
        onDrawWithContent {
            drawContent()
            drawSteppedEdge(insets, cell, color)
        }
    }
}

private val ContrastEdge = Color(0x8CFFFFFF)

/** A one-cell outline of the stepped shape [insets] describe. */
private fun DrawScope.drawSteppedEdge(insets: FloatArray, cell: Float, color: Color) {
    val top = insets.firstOrNull() ?: 0f
    val rows = insets.size
    drawRect(color, Offset(top, 0f), Size(size.width - 2 * top, cell))
    drawRect(color, Offset(top, size.height - cell), Size(size.width - 2 * top, cell))
    for (row in 1 until rows) {
        // Covers the step from the row above, so the outline has no gaps
        val inset = insets[row]
        val width = maxOf(insets[row - 1] - inset, cell)
        for (y in floatArrayOf(row * cell, size.height - (row + 1) * cell)) {
            drawRect(color, Offset(inset, y), Size(width, cell))
            drawRect(color, Offset(size.width - inset - width, y), Size(width, cell))
        }
    }
    val sides = Size(cell, (size.height - 2 * rows * cell).coerceAtLeast(0f))
    drawRect(color, Offset(0f, rows * cell), sides)
    drawRect(color, Offset(size.width - cell, rows * cell), sides)
}
