package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoltRasterTest {
    private fun cells(seed: Long, width: Int, height: Int, depth: BoltDepth? = null, hides: ((Float, Float) -> Float)? = null): IntArray =
        IntArray(width * height).also { BoltRaster.draw(StepLeader.grow(seed, width / height.toFloat()), seed, width, height, it, depth, hides) }

    private fun red(cell: Int) = cell shr 16 and 0xFF
    private fun green(cell: Int) = cell shr 8 and 0xFF
    private fun keeps(cell: Int) = (cell and 0xFF) / 16
    private fun struck(cell: Int) = (cell and 0xFF) % 16

    @Test
    fun theChannelIsOneToFourCellsWideFromTheCoarsestPixelSizeToTheFinest() {
        assertEquals(1, BoltRaster.channelWidth(270))
        assertEquals(2, BoltRaster.channelWidth(432))
        assertEquals(4, BoltRaster.channelWidth(1080))
        assertEquals(1, BoltRaster.channelWidth(60))
        assertEquals(4, BoltRaster.channelWidth(4000))
    }

    @Test
    fun everyRowOfThePictureHasTheChannelAtFullLight() {
        for ((width, height) in listOf(135 to 270, 216 to 432, 540 to 1080)) for (seed in 1L..12L) {
            val picture = cells(seed, width, height)
            var rows = 0
            for (y in 0 until height) {
                if ((0 until width).any { red(picture[y * width + it]) == 255 }) rows++
            }
            // All of them, but for a channel that leaves at a side before the bottom
            assertTrue("seed $seed at $width: $rows of $height", rows > height * 0.5f)
            for (cell in picture) assertEquals(0xFF, cell ushr 24)
        }
    }

    @Test
    fun itCoversTheSameShareOfTheScreenAtEveryPixelSize() {
        for (seed in 1L..8L) {
            val coarse = cells(seed, 135, 270).count { red(it) > 0 } / (135f * 270f)
            val fine = cells(seed, 540, 1080).count { red(it) > 0 } / (540f * 1080f)
            assertTrue("seed $seed: $coarse and $fine", fine < coarse * 1.6f && coarse < fine * 2.6f)
        }
    }

    @Test
    fun branchesAreDimmerAndGoOutBeforeTheChannel() {
        val picture = cells(3, 216, 432)
        var channel = 0
        var branch = 0
        for (cell in picture) {
            if (red(cell) == 0) continue
            if (keeps(cell) == 15) channel++ else {
                branch++
                assertTrue(keeps(cell) / 15f < BoltRaster.CHANNEL_KEEPS)
                assertTrue(red(cell) < 255)
            }
        }
        assertTrue(channel > 400)
        assertTrue(branch > 200)
    }

    @Test
    fun cellsKnowWhenTheLeaderAndTheStrokeComeBy() {
        val width = 216
        val height = 432
        val picture = cells(5, width, height)
        // Down the channel the leader comes later and the stroke, from below, earlier
        var lastArrival = -1
        var lastStruck = 16
        var rows = 0
        for (y in 0 until height step 24) {
            val cell = (0 until width).map { picture[y * width + it] }.firstOrNull { red(it) == 255 && keeps(it) == 15 } ?: continue
            assertTrue(green(cell) >= lastArrival)
            assertTrue(struck(cell) <= lastStruck)
            lastArrival = green(cell)
            lastStruck = struck(cell)
            rows++
        }
        assertTrue(rows > 10)
        assertTrue(lastArrival > 200)
        assertTrue(lastStruck <= 1)
    }

    @Test
    fun cloudInFrontHidesTheChannelWhereItRunsInside() {
        val depth = BoltDepth(base = 0.3f, inside = 0.08f, front = 0.05f)
        val open = cells(4, 216, 432, depth) { _, _ -> 0f }
        val hidden = cells(4, 216, 432, depth) { _, _ -> 1f }
        fun lit(picture: IntArray, rows: IntRange) = rows.sumOf { y -> (0 until 216).count { red(picture[y * 216 + it]) > 0 } }
        val above = 0 until (0.2f * 432).toInt()
        val below = (0.4f * 432).toInt() until 432
        assertTrue(lit(open, above) > 20)
        assertTrue(lit(hidden, above) < lit(open, above) / 4)
        assertEquals(lit(open, below), lit(hidden, below))
    }

    @Test
    fun theMatrixIsTheShadersOwn() {
        val seen = HashSet<Float>()
        for (y in 0 until 8) for (x in 0 until 8) {
            val v = BoltRaster.bayer8(x, y)
            assertTrue(v >= 0f && v < 1f)
            seen += v
        }
        assertEquals(64, seen.size)
        assertEquals(BoltRaster.bayer8(3, 5), BoltRaster.bayer8(11, 13), 0f)
    }
}
