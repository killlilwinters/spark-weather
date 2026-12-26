package com.sparkweather.core.shaders

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapCellsTest {
    /** The cell under every pixel of the window must be in the small picture, or its edge would repeat. */
    @Test
    fun everyPixelOfTheWindowHasItsCell() {
        val window = Size(1080f, 2400f)
        for (cellPx in listOf(2f, 3f, 3.7f, 5f, 8f, 11.3f)) {
            for (origin in listOf(Offset.Zero, Offset(-153.5f, -871f), Offset(-7.99f, -0.01f), Offset(40.3f, 12f))) {
                val cells = MapCells(origin, cellPx, window)
                assertEquals("whole cells", floor(cells.plateOrigin.x), cells.plateOrigin.x, 0f)
                assertEquals("whole cells", floor(cells.plateOrigin.y), cells.plateOrigin.y, 0f)
                fun check(from: Float, plate: Float, count: Float, end: Float) {
                    for (pixel in listOf(0.5f, end / 2 + 0.5f, end - 0.5f)) {
                        val at = floor((pixel - from) / cellPx) + plate
                        assertTrue("$cellPx px at $origin: $at of $count", at >= 0f && at < count)
                    }
                }
                check(origin.x, cells.plateOrigin.x, cells.count.width, window.width)
                check(origin.y, cells.plateOrigin.y, cells.count.height, window.height)
            }
        }
    }
}
