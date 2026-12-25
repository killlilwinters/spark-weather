package com.sunsetweather.core.data

/** One Mapbox Vector Tile feature. [parts] hold x, y pairs in tile units. */
class TileFeature(
    val type: Int,
    val parts: List<IntArray>,
    private val tags: Map<String, Any>
) {
    fun string(key: String): String? = tags[key] as? String
    fun long(key: String): Long? = when (val v = tags[key]) {
        is Long -> v
        is Double -> v.toLong()
        else -> null
    }

    companion object {
        const val POINT = 1
        const val LINE = 2
        const val POLYGON = 3
    }
}

class TileLayer(val name: String, val extent: Int, val features: List<TileFeature>)

/**
 * Minimal decoder for the Mapbox Vector Tile format (protobuf). Only layers in [decode]'s set are
 * parsed, and only the requested tag keys are kept: OpenMapTiles labels carry over 70 languages.
 */
object VectorTileDecoder {
    fun decode(bytes: ByteArray, layers: Set<String>, keys: Set<String>): List<TileLayer> {
        val out = ArrayList<TileLayer>()
        val tile = Reader(bytes, 0, bytes.size)
        while (tile.hasNext()) {
            val tag = tile.varint().toInt()
            if (tag == (3 shl 3 or 2)) {
                decodeLayer(tile.message(), layers, keys)?.let(out::add)
            } else {
                tile.skip(tag and 7)
            }
        }
        return out
    }

    private fun decodeLayer(source: Reader, wanted: Set<String>, keys: Set<String>): TileLayer? {
        var name = ""
        var extent = 4096
        val features = ArrayList<Reader>()
        val keyNames = ArrayList<String>()
        val values = ArrayList<Reader>()
        while (source.hasNext()) {
            val tag = source.varint().toInt()
            when (tag shr 3) {
                1 -> name = source.string()
                2 -> features.add(source.message())
                3 -> keyNames.add(source.string())
                4 -> values.add(source.message())
                5 -> extent = source.varint().toInt()
                else -> source.skip(tag and 7)
            }
        }
        if (name !in wanted) return null
        return TileLayer(name, extent, features.map { decodeFeature(it, keyNames, values, keys) })
    }

    private fun decodeFeature(
        source: Reader,
        keyNames: List<String>,
        values: List<Reader>,
        keys: Set<String>
    ): TileFeature {
        var type = 0
        val tags = HashMap<String, Any>()
        var parts: List<IntArray> = emptyList()
        while (source.hasNext()) {
            val tag = source.varint().toInt()
            when (tag shr 3) {
                2 -> {
                    val packed = source.message()
                    while (packed.hasNext()) {
                        val key = keyNames[packed.varint().toInt()]
                        val value = packed.varint().toInt()
                        if (key in keys) decodeValue(values[value].rewound())?.let { tags[key] = it }
                    }
                }
                3 -> type = source.varint().toInt()
                4 -> parts = decodeGeometry(source.message())
                else -> source.skip(tag and 7)
            }
        }
        return TileFeature(type, parts, tags)
    }

    private fun decodeValue(source: Reader): Any? {
        if (!source.hasNext()) return null
        val tag = source.varint().toInt()
        return when (tag shr 3) {
            1 -> source.string()
            2 -> Float.fromBits(source.fixed32()).toDouble()
            3 -> Double.fromBits(source.fixed64())
            4, 5 -> source.varint()
            6 -> source.varint().let { (it ushr 1) xor -(it and 1L) }
            7 -> source.varint()
            else -> null
        }
    }

    private fun decodeGeometry(source: Reader): List<IntArray> {
        val parts = ArrayList<IntArray>()
        var points = IntArray(64)
        var count = 0
        var x = 0
        var y = 0
        fun finish() {
            if (count > 0) parts.add(points.copyOf(count))
            count = 0
        }
        while (source.hasNext()) {
            val command = source.varint().toInt()
            val repeat = command ushr 3
            when (command and 7) {
                1, 2 -> repeat(repeat) {
                    if (command and 7 == 1) finish()
                    x += zigzag(source.varint().toInt())
                    y += zigzag(source.varint().toInt())
                    if (count + 2 > points.size) points = points.copyOf(points.size * 2)
                    points[count++] = x
                    points[count++] = y
                }
                7 -> if (count >= 2) {
                    if (count + 2 > points.size) points = points.copyOf(points.size * 2)
                    points[count] = points[0]
                    points[count + 1] = points[1]
                    count += 2
                }
                else -> error("Bad geometry command $command")
            }
        }
        finish()
        return parts
    }

    private fun zigzag(n: Int): Int = (n ushr 1) xor -(n and 1)

    private class Reader(private val bytes: ByteArray, private val start: Int, private val end: Int) {
        private var position = start

        fun hasNext() = position < end
        fun rewound() = Reader(bytes, start, end)

        fun varint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val b = bytes[position++].toInt()
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b >= 0) return result
                shift += 7
                require(shift < 70) { "Bad varint" }
            }
        }

        fun message(): Reader {
            val length = varint().toInt()
            require(length >= 0 && position + length <= end) { "Truncated tile" }
            return Reader(bytes, position, position + length).also { position += length }
        }

        fun string(): String {
            val length = varint().toInt()
            require(length >= 0 && position + length <= end) { "Truncated tile" }
            return String(bytes, position, length, Charsets.UTF_8).also { position += length }
        }

        fun fixed32(): Int {
            var v = 0
            for (i in 0..3) v = v or ((bytes[position++].toInt() and 0xFF) shl (8 * i))
            return v
        }

        fun fixed64(): Long {
            var v = 0L
            for (i in 0..7) v = v or ((bytes[position++].toLong() and 0xFF) shl (8 * i))
            return v
        }

        fun skip(wireType: Int) {
            when (wireType) {
                0 -> varint()
                1 -> position += 8
                2 -> message()
                5 -> position += 4
                else -> error("Bad wire type $wireType")
            }
        }
    }
}
