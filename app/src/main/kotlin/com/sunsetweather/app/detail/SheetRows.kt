package com.sunsetweather.app.detail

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
import com.sunsetweather.core.designsystem.PixelWeatherPalette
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

    /** A run of the bar between two fractions of its width. */
    fun span(from: Float, to: Float, color: Color) {
        val x0 = snapped(from.coerceIn(0f, 1f) * width)
        val x1 = snapped(to.coerceIn(0f, 1f) * width)
        scope.drawRect(color, Offset(x0, 0f), Size((x1 - x0).coerceAtLeast(cell * 3), scope.size.height))
    }

    /** A bright tick at a fraction of the width, in a dark ring. */
    fun mark(at: Float) {
        val x = snapped(at.coerceIn(0f, 1f) * (width - cell * 3))
        val height = scope.size.height
        scope.drawRect(Color(0xFF12161C), Offset(x - cell, -cell), Size(cell * 5, height + cell * 2))
        scope.drawRect(Color.White, Offset(x, 0f), Size(cell * 3, height))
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
