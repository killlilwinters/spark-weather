package com.sparkweather.app.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapPinCircleTest {

    @Test
    fun pinCircleHasExactEightWaySymmetryForEvenAndOddDiameters() {
        for (cells in 4..84) {
            val radius = cells / 2f
            assertEightWaySymmetric(cells, radius)
            if (cells >= 8) {
                assertEightWaySymmetric(cells, radius - 1f)
                assertEightWaySymmetric(cells, radius - 2f)
            }
        }
    }

    @Test
    fun outerCircleSpansFullWidthAndFullHeight() {
        for (cells in 4..84) {
            val spans = (0 until cells).map { circleRowSpan(it, cells, cells / 2f) }
            val nonEmpty = spans.filter { !it.isEmpty() }
            val height = nonEmpty.size
            val maxWidth = nonEmpty.maxOf { it.last - it.first + 1 }
            assertEquals("cells=$cells width must equal height", height, maxWidth)
            assertEquals("cells=$cells must fill diameter", cells, maxWidth)
        }
    }

    private fun assertEightWaySymmetric(cells: Int, radius: Float) {
        val grid = Array(cells) { y ->
            val span = circleRowSpan(y, cells, radius)
            BooleanArray(cells) { x -> x in span }
        }
        for (y in 0 until cells) {
            for (x in 0 until cells) {
                val filled = grid[y][x]
                // Horizontal, vertical, and 90-degree (transpose) symmetry
                assertEquals("H-mirror cells=$cells r=$radius ($x,$y)", filled, grid[y][cells - 1 - x])
                assertEquals("V-mirror cells=$cells r=$radius ($x,$y)", filled, grid[cells - 1 - y][x])
                assertEquals("Transpose cells=$cells r=$radius ($x,$y)", filled, grid[x][y])
            }
        }
        assertTrue("cells=$cells r=$radius should not be empty", grid.any { row -> row.any { it } })
    }
}
