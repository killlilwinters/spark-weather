package com.sparkweather.app.detail

import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.sparkweather.core.designsystem.PixelWeatherPalette
import kotlin.math.floor
import kotlin.math.roundToInt

/** The height of a row in a list, such as one month. */
internal val SheetRowHeight = 54.dp

/** Room for a month's name at the start of its row. */
internal val MonthWidth = 60.dp

/** The rule between two rows of a card, in from its sides. */
@Composable
internal fun RowRule() = Box(Modifier.padding(horizontal = 16.dp)) { PixelDivider() }

internal class BarScope(private val scope: DrawScope, private val cell: Float) {
    private val width get() = scope.size.width
    private fun snapped(x: Float) = floor(x / cell) * cell

    /** A run of the bar between two fractions of its width, from one colour to another in whole cells. */
    fun span(from: Float, to: Float, start: Color, end: Color = start) {
        val x0 = snapped(from.coerceIn(0f, 1f) * width)
        val x1 = maxOf(snapped(to.coerceIn(0f, 1f) * width), x0 + cell * 3)
        val height = scope.size.height
        if (start == end) {
            scope.drawRect(start, Offset(x0, 0f), Size(x1 - x0, height))
            return
        }
        val steps = minOf(ColorSteps, ((x1 - x0) / cell).roundToInt())
        for (i in 0 until steps) {
            val left = snapped(x0 + (x1 - x0) * i / steps)
            val right = if (i == steps - 1) x1 else snapped(x0 + (x1 - x0) * (i + 1) / steps)
            scope.drawRect(lerp(start, end, i / (steps - 1f).coerceAtLeast(1f)), Offset(left, 0f), Size(right - left, height))
        }
    }

    /** A white dot at a fraction of the width, in a dark ring. */
    fun mark(at: Float) {
        val x = snapped(at.coerceIn(0f, 1f) * (width - cell * 3))
        val height = scope.size.height
        scope.drawRect(DetailColors.Card, Offset(x - cell, -cell), Size(cell * 5, height + cell * 2))
        scope.drawRect(Color.White, Offset(x, 0f), Size(cell * 3, height))
    }

    private companion object {
        const val ColorSteps = 12
    }
}

/** A thin stepped bar on its dim track. */
@Composable
internal fun RowBar(modifier: Modifier = Modifier, draw: BarScope.() -> Unit) {
    val cell = LocalPixelCell.current.coerceAtLeast(1f)
    val cells = with(androidx.compose.ui.platform.LocalDensity.current) { (4.dp.toPx() / cell).roundToInt() }
    val height = with(androidx.compose.ui.platform.LocalDensity.current) { (cells.coerceAtLeast(2) * cell).toDp() }
    Canvas(modifier.padding(horizontal = 9.dp).height(height)) {
        drawRect(PixelWeatherPalette.TrackBg)
        BarScope(this, cell).draw()
    }
}
