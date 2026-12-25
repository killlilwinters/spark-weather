package com.sunsetweather.core.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class VectorTileDecoderTest {
    private class Message {
        val out = ByteArrayOutputStream()
        fun varint(v: Int): Message = apply {
            var n = v
            while (n ushr 7 != 0) {
                out.write(n and 0x7F or 0x80)
                n = n ushr 7
            }
            out.write(n)
        }
        fun number(field: Int, v: Int) = varint(field shl 3).varint(v)
        fun bytes(field: Int, b: ByteArray) = apply {
            varint(field shl 3 or 2).varint(b.size)
            out.write(b)
        }
        fun packed(field: Int, vararg v: Int) = bytes(field, Message().apply { v.forEach(::varint) }.done())
        fun done(): ByteArray = out.toByteArray()
    }

    private val layer = Message()
        .bytes(1, "place".toByteArray())
        .bytes(2, Message().packed(2, 0, 0, 1, 1, 2, 2).number(3, 1).packed(4, 9, 50, 34).done())
        // Triangle from the vector tile specification, closed with command 7
        .bytes(2, Message().number(3, 3).packed(4, 9, 6, 12, 18, 10, 12, 24, 44, 15).done())
        .bytes(3, "name".toByteArray()).bytes(3, "rank".toByteArray()).bytes(3, "name:de".toByteArray())
        .bytes(4, Message().bytes(1, "Los Angeles".toByteArray()).done())
        .bytes(4, Message().number(6, 10).done())
        .bytes(4, Message().bytes(1, "Charkiw".toByteArray()).done())
        .number(5, 4096)
        .done()

    @Test
    fun decodesGeometryAndOnlyWantedTags() {
        val tile = Message().bytes(3, layer).done()
        val decoded = VectorTileDecoder.decode(tile, setOf("place"), setOf("name", "rank")).single()
        assertEquals(4096, decoded.extent)
        val (point, polygon) = decoded.features
        assertEquals(TileFeature.POINT, point.type)
        assertArrayEquals(intArrayOf(25, 17), point.parts.single())
        assertEquals("Los Angeles", point.string("name"))
        assertEquals(5L, point.long("rank"))
        assertNull(point.string("name:de"))
        assertArrayEquals(intArrayOf(3, 6, 8, 12, 20, 34, 3, 6), polygon.parts.single())
    }

    @Test
    fun skipsLayersNobodyAskedFor() {
        assertTrue(VectorTileDecoder.decode(Message().bytes(3, layer).done(), setOf("water"), emptySet()).isEmpty())
    }
}
