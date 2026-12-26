package com.sparkweather.app.widget

import com.sparkweather.core.shaders.SeaLight
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.imageio.ImageIO

class WidgetFilmTest {
    private fun read(png: ByteArray) = ImageIO.read(png.inputStream()).let { image ->
        IntArray(image.width * image.height) { image.getRGB(it % image.width, it / image.width) }
    }

    @Test
    fun cellsComeBackAsWholePixelsOfTheSameColor() {
        val columns = 9
        val rows = 7
        val cells = IntArray(columns * rows) { if (it % 5 == 0) 0 else 0xFF000000.toInt() or it * 0x020305 }
        // The last column and row are cut off, as where a widget is no whole number of cells wide
        val width = 5 * columns - 3
        val height = 5 * rows - 1
        val shown = read(PalettePng.encode(cells, columns, 5, RowSpans(width, height)))
        assertArrayEquals(IntArray(width * height) { cells[it / width / 5 * columns + it % width / 5] }, shown)
    }

    @Test
    fun outsideTheCornersThereIsNothing() {
        val shown = read(PalettePng.encode(IntArray(16) { -1 }, 4, 4, RowSpans(16, 16) { x, y -> x + y > 6 }))
        assertArrayEquals(IntArray(256) { if (it % 16 + it / 16 > 6) -1 else 0 }, shown)
        assertEquals(-1, shown[16 * 16 - 1])
    }

    @Test
    fun moreColorsThanAPaletteHoldsStayClose() {
        val cells = IntArray(40 * 40) { 0xFF000000.toInt() or (it % 40 * 6 shl 16) or (it / 40 * 6) }
        val shown = read(PalettePng.encode(cells, 40, 1, RowSpans(40, 40)))
        val worst = cells.indices.maxOf { i -> listOf(16, 8, 0).maxOf { kotlin.math.abs((cells[i] shr it and 255) - (shown[i] shr it and 255)) } }
        assertTrue("off by $worst", worst in 1..32)
    }

    @Test
    fun paddingChangesTheSizeAndNotThePicture() {
        val png = PalettePng.encode(IntArray(64) { 0xFF102030.toInt() + it }, 8, 3, RowSpans(24, 24))
        val padded = PalettePng.padded(png, 16 * 1024)
        assertTrue(padded.size >= 16 * 1024)
        assertArrayEquals(read(png), read(padded))
        assertSame("large enough already", png, PalettePng.padded(png, 10))
    }

    @Test
    fun aStampComesBackAndRubbishDoesNot() {
        val stamp = FilmStamp(-12, 345)
        assertEquals(stamp, FilmStamp.decode(stamp.encode()))
        listOf(null, "", "3", "a b", "1 2 3").forEach { assertNull(FilmStamp.decode(it)) }
    }

    @Test
    fun aFilmIsMadeAnewWhenItsLightHasChangedVisibly() {
        fun step(degrees: Float, strength: Float = 1f, isMoon: Boolean = false) = FilmStamp.lightStep(SeaLight(degrees, strength, isMoon))
        assertEquals("the middle of the day", step(61f), step(62f))
        assertNotEquals("at sunset", step(1f), step(4f))
        assertEquals("nothing changes in the dark", step(-20f), step(-50f))
        assertNotEquals("clouds", step(40f), step(40f, 0.2f))
        assertNotEquals("the moon", step(10f), step(10f, isMoon = true))
        // The sun crosses the sky in some fifty films and not in one for every half hour of updates and more
        assertTrue((-14..90).map { step(it.toFloat()) }.distinct().size in 10..30)
    }
}
