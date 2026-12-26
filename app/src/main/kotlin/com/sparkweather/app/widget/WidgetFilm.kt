package com.sparkweather.app.widget

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * The part of a widget that moves, as pictures that the launcher shows one after another. They are made
 * one at a time, since a loop of them is far too large to hold.
 *
 * @param isInside whether a pixel of the film lies within the corners of the widget.
 * @param open begins the loop, with the number of threads that may paint; each call then gives the next picture in cells.
 */
internal class WidgetFilm(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    private val cell: Int,
    private val columns: Int,
    private val isInside: (Int, Int) -> Boolean,
    private val open: (Int) -> () -> IntArray
) {
    fun placed(dx: Int, dy: Int) = WidgetFilm(left + dx, top + dy, width, height, cell, columns, isInside, open)

    /** The pictures of one loop, encoded. */
    fun frames(painters: Int = 1): Sequence<ByteArray> = sequence {
        val next = open(painters)
        repeat(SeaWindow.FRAMES) { yield(PalettePng.encode(next(), columns, cell, width, height, isInside)) }
    }

    /** One picture after another in pixels, for previews. */
    fun pictures(): Sequence<IntArray> = sequence {
        val next = open(1)
        repeat(SeaWindow.FRAMES) {
            val cells = next()
            yield(IntArray(width * height) { i ->
                val x = i % width
                val y = i / width
                if (isInside(x, y)) cells[y / cell * columns + x / cell] else 0
            })
        }
    }
}

/**
 * Writes a picture of cells as a PNG of full size with a palette. A launcher smooths any picture that it
 * enlarges, so the cells have to be there in real pixels; with a palette, and rows that say "as above",
 * they still take little more room than the cells alone, and are read back quickly.
 */
internal object PalettePng {
    fun encode(cells: IntArray, columns: Int, cell: Int, width: Int, height: Int, isInside: (Int, Int) -> Boolean = { _, _ -> true }): ByteArray {
        val entries = LinkedHashMap<Int, Int>()
        val index = ByteArray(cells.size)
        // Colors that are too many are brought closer together, bit by bit
        var mask = -1
        var bit = 0
        do {
            entries.clear()
            entries[OUTSIDE] = 0
            for (i in cells.indices) {
                val color = cells[i] and mask
                index[i] = entries.getOrPut(if (color ushr 24 == 0) OUTSIDE else color) { entries.size }.toByte()
            }
            mask = mask and (0x010101 shl bit++).inv()
        } while (entries.size > 256)

        val raw = ByteArray((width + 1) * height)
        var above = ByteArray(width)
        var row = ByteArray(width)
        for (y in 0 until height) {
            val from = y / cell * columns
            for (x in 0 until width) row[x] = if (isInside(x, y)) index[from + x / cell] else 0
            val at = y * (width + 1)
            // Written as no difference to the row above, which is what most of them are
            if (y > 0 && row.contentEquals(above)) raw[at] = UP else row.copyInto(raw, at + 1)
            above = row.also { row = above }
        }

        val out = ByteArrayOutputStream(raw.size / 40)
        out.write(SIGNATURE)
        val header = ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).put(INDEXED).put(0).put(0).put(0).array()
        out.chunk("IHDR", header)
        out.chunk("PLTE", ByteArray(entries.size * 3).also { entries.keys.forEachIndexed { i, c -> for (k in 0..2) it[i * 3 + k] = (c ushr 16 - 8 * k).toByte() } })
        out.chunk("tRNS", ByteArray(entries.size).also { entries.keys.forEachIndexed { i, c -> it[i] = (c ushr 24).toByte() } })
        out.chunk("IDAT", deflated(raw))
        out.chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun deflated(raw: ByteArray): ByteArray {
        val deflater = Deflater(LEVEL)
        try {
            deflater.setInput(raw)
            deflater.finish()
            val out = ByteArrayOutputStream(raw.size / 40)
            val part = ByteArray(16 * 1024)
            while (!deflater.finished()) out.write(part, 0, deflater.deflate(part))
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    /**
     * The same picture in at least [size] bytes, with a chunk of nothing that every reader skips. Pictures from
     * 16 KB on are handed to the launcher in shared memory; smaller ones count against the megabyte that
     * a message between apps may have in all.
     */
    fun padded(png: ByteArray, size: Int): ByteArray {
        val missing = size - png.size
        if (missing <= 0) return png
        val out = ByteArrayOutputStream(size + 12)
        out.write(png, 0, png.size - END_BYTES)
        out.chunk("npAd", ByteArray(missing))
        out.write(png, png.size - END_BYTES, END_BYTES)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.chunk(type: String, data: ByteArray) {
        val name = type.toByteArray(Charsets.US_ASCII)
        val sum = CRC32().apply {
            update(name)
            update(data)
        }.value.toInt()
        write(ByteBuffer.allocate(4).putInt(data.size).array())
        write(name)
        write(data)
        write(ByteBuffer.allocate(4).putInt(sum).array())
    }

    private const val OUTSIDE = 0
    private const val UP: Byte = 2
    private const val INDEXED: Byte = 3
    private const val LEVEL = 6
    private const val END_BYTES = 12
    private val SIGNATURE = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)
}
