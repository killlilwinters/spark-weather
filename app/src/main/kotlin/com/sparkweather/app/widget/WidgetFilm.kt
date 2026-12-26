package com.sparkweather.app.widget

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Callable
import java.util.concurrent.ForkJoinPool
import java.util.concurrent.ForkJoinTask
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * The part of a widget that moves, as pictures that the launcher shows one after another. They are made
 * one at a time, since a loop of them is far too large to hold.
 *
 * @param isInside whether a pixel of the film lies within the corners of the widget.
 * @param open begins the loop; each call then gives the next picture in cells, painted by so many threads.
 */
internal class WidgetFilm(
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    private val cell: Int,
    private val columns: Int,
    private val isInside: (Int, Int) -> Boolean,
    private val open: () -> (Int) -> IntArray
) {
    fun placed(dx: Int, dy: Int) = WidgetFilm(left + dx, top + dy, width, height, cell, columns, isInside, open)

    /** The pictures of one loop, encoded. [painters] is asked before each: how many threads may work on it. */
    fun frames(painters: () -> Int = { 1 }): Sequence<ByteArray> = sequence {
        val next = open()
        val spans = RowSpans(width, height, isInside)
        // While one picture is painted, those before it are encoded
        val waiting = ArrayDeque<ForkJoinTask<ByteArray>>()
        repeat(SeaWindow.FRAMES) {
            val threads = painters()
            val cells = next(threads)
            if (threads == 1) {
                while (waiting.isNotEmpty()) yield(waiting.removeFirst().join())
                yield(PalettePng.encode(cells, columns, cell, spans))
            } else {
                waiting += ForkJoinPool.commonPool().submit(Callable { PalettePng.encode(cells, columns, cell, spans) })
                if (waiting.size > MOST_WAITING) yield(waiting.removeFirst().join())
            }
        }
        while (waiting.isNotEmpty()) yield(waiting.removeFirst().join())
    }

    /** One picture after another in pixels, for previews. */
    fun pictures(): Sequence<IntArray> = sequence {
        val next = open()
        repeat(SeaWindow.FRAMES) {
            val cells = next(1)
            yield(IntArray(width * height) { i ->
                val x = i % width
                val y = i / width
                if (isInside(x, y)) cells[y / cell * columns + x / cell] else 0
            })
        }
    }

    private companion object {
        const val MOST_WAITING = 2
    }
}

/** From where to where the rows of a picture of [width] x [height] lie within its shape, which has no dents. */
internal class RowSpans(val width: Int, val height: Int, isInside: (Int, Int) -> Boolean = { _, _ -> true }) {
    val from = IntArray(height) { y -> (0 until width).firstOrNull { isInside(it, y) } ?: width }
    val to = IntArray(height) { y -> if (from[y] == width) width else (width - 1 downTo 0).first { isInside(it, y) } + 1 }
}

/**
 * Writes a picture of cells as a PNG of full size with a palette. A launcher smooths any picture that it
 * enlarges, so the cells have to be there in real pixels; with a palette, and rows that say "as above",
 * they still take little more room than the cells alone, and are read back quickly.
 */
internal object PalettePng {
    fun encode(cells: IntArray, columns: Int, cell: Int, spans: RowSpans): ByteArray {
        val width = spans.width
        val height = spans.height
        val palette = Palette()
        val index = ByteArray(cells.size)
        // Colors that are too many are brought closer together, bit by bit
        var mask = -1
        var bit = 0
        while (!palette.sort(cells, mask, index)) mask = mask and (0x010101 shl bit++).inv()

        val raw = ByteArray((width + 1) * height)
        for (y in 0 until height) {
            val at = y * (width + 1)
            val from = spans.from[y]
            val to = spans.to[y]
            // Written as no difference to the row above, which is what most of them are
            if (y % cell != 0 && from == spans.from[y - 1] && to == spans.to[y - 1]) {
                raw[at] = UP
                continue
            }
            val row = y / cell * columns
            for (x in from until to) raw[at + 1 + x] = index[row + x / cell]
        }

        val out = ByteArrayOutputStream(raw.size / 40)
        out.write(SIGNATURE)
        val header = ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).put(INDEXED).put(0).put(0).put(0).array()
        out.chunk("IHDR", header)
        out.chunk("PLTE", ByteArray(palette.size * 3) { (palette.colors[it / 3] ushr 16 - 8 * (it % 3)).toByte() })
        out.chunk("tRNS", ByteArray(palette.size) { (palette.colors[it] ushr 24).toByte() })
        out.chunk("IDAT", deflated(raw))
        out.chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    /** The colors of a picture in the order they are met, after that of [OUTSIDE]. */
    private class Palette {
        val colors = IntArray(MOST_COLORS)
        var size = 0
            private set
        private val places = IntArray(TABLE)

        /** Writes for each cell which color it has into [index]. False if they are too many. */
        fun sort(cells: IntArray, mask: Int, index: ByteArray): Boolean {
            places.fill(0)
            size = 0
            find(OUTSIDE)
            for (i in cells.indices) {
                val color = cells[i] and mask
                val found = find(if (color ushr 24 == 0) OUTSIDE else color)
                if (found < 0) return false
                index[i] = found.toByte()
            }
            return true
        }

        private fun find(color: Int): Int {
            var place = color * -0x61c88647 ushr 32 - TABLE_BITS
            while (true) {
                val found = places[place] - 1
                if (found >= 0 && colors[found] == color) return found
                if (found < 0) break
                place = place + 1 and TABLE - 1
            }
            if (size == MOST_COLORS) return -1
            colors[size] = color
            places[place] = ++size
            return size - 1
        }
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
    private const val MOST_COLORS = 256
    private const val TABLE_BITS = 10
    private const val TABLE = 1 shl TABLE_BITS
    private const val UP: Byte = 2
    private const val INDEXED: Byte = 3
    private const val LEVEL = 6
    private const val END_BYTES = 12
    private val SIGNATURE = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)
}
