package com.sparkweather.app

import com.sparkweather.app.map.mapBayer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Match the city centre, not the translated name or the position of a particular building. */
internal enum class Landmark(private val latitude: Double, private val longitude: Double, private val radiusKm: Int) {
    TOKYO_TOWER(35.69, 139.69, 18),
    EIFFEL_TOWER(48.86, 2.35, 10),
    ELIZABETH_TOWER(51.51, -0.13, 14),
    EMPIRE_STATE(40.71, -74.01, 16),
    GRIFFITH_OBSERVATORY(34.05, -118.24, 18),
    VARNA_CATHEDRAL(43.21, 27.92, 7),
    SAINT_SOPHIA(50.45, 30.52, 14),
    HALLGRIMSKIRKJA(64.15, -21.94, 8);

    companion object {
        // A saved city's coordinates mark its centre, not an arbitrary GPS fix in its suburbs.
        private const val CENTRE_KM = 4

        fun near(lat: Double, lon: Double, current: Boolean): Landmark? = entries.firstOrNull {
            // Local tangent plane; even the widest scene covers less than 20 km from its centre.
            val north = lat - it.latitude
            val east = (lon - it.longitude) * cos(Math.toRadians(it.latitude))
            hypot(north, east) * 111.2 <= if (current) it.radiusKm else CENTRE_KM
        }
    }
}

/** Each row is centred on the spire. Dots leave the sky (or the more distant roofs) showing. */
private val Landmark.rows: List<String> get() = when (this) {
    Landmark.TOKYO_TOWER -> listOf(
        "*", "r", "w", "w", "r", "r", "w", "w", "r", "rrs", "rrs", "wws", "wws",
        "ggrrs", "rddds", "rrs", "rrs", "w.w", "w.w", "r.r", "rrs", "r.r", "rr.rs",
        "ww.ws", "w.w.w", "wwwwwws", "g*******s", "sddddddds", "rr.r.rs", "r.r.r.s",
        "rr..r..rs", "r.rr.rr.s", "rr.r...r.rs", "rrrrrrrrrrs", "rrrs.....rrrs",
        "rrs.........rrs", "rrs.........rrs", "rrs...........rrs", "rrs.............rrs"
    )
    Landmark.EIFFEL_TOWER -> listOf(
        "*", "b", "b", "gbd", "gdd", "bbb", "b.b", "b.b", "b.b", "bbb", "b.b",
        "b.b", "bb.bd", "b.b.d", "b.b.d", "bb.bd", "b.b.d", "b.b.d", "bb...bd", "b.b.b.d",
        "bb.b.bd", "b.b.b.d", "bb.....bd", "b.b...b.d", "g*g*g*g*g*d", "bdddddddddb",
        "gbd.....bbd", "gbb.......bbd", "bb.b.....b.bd", "gb.b.......b.bd", "bb.b.......b.bd",
        "gbbb.........bbbd", "g*g*g*g*g*g*g*g*g*d", "bbbbbbbbbbbbbbbbbbd", "gbbbdd.......bbbbdd",
        "gbbbd...........bbbbd", "gbbbd.............bbbbd", "gbbbd...............bbbbd", "gbbbd.................bbbbd"
    )
    Landmark.ELIZABETH_TOWER -> listOf(
        "*", "b", "b", "gbs", "t", "tts", "tts", "gttts", "gttts", "gttttts", "bgggggs",
        "bwbwbws", "bbbbbbd", "t.ggg.t", "gttttttts", "gtgttttts", "bgggggggggd", "bgggggggggd",
        "bgbb***bbgd", "bgb**b**bgd", "bg***b***gd", "bg***bbb*gd", "bg*******gd", "bgb*****bgd",
        "bgbb***bbgd", "bgggggggggd", "bdddddddddb", "gwgwgwgbs", "gbgbgbgbs", "gbgbgbgbs",
        "gbgbgbgbs", "gbgbgbgbs", "bgggggggb", "gbgbgbgbs", "gbgbgbgbs", "gbgbgbgbs", "gbgbgbgbs", "gbgbgbgbs"
    )
    Landmark.EMPIRE_STATE -> listOf(
        "*", "s", "s", "w", "s", "s", "w", "w", "wws", "gws", "gws", "gws", "gws", "ggggs",
        "w***s", "g***s", "gwwwwws", "wbsbsbs", "wbsbsbs", "wbsbsbs", "gwwwwwwss", "wbsbsbsds", "wbsbsbsds",
        "wbs*sbsds", "wbsbsbsds", "wbsbsbsds", "wbsbs*sds", "gwwwwwwwsss", "wbsbsbsbsds", "wbsbsbsbsds",
        "wbsbsbsbsds", "wbsbsbsbsds", "wbsbs*sbsds", "gwwwwwwwwwsss", "wbsbsbsbsdsds", "wbsbsbsbsdsds",
        "wbs*sbsbsdsds", "wbsbsbsbsdsds", "wbsbsbsbsdsds"
    )
    Landmark.GRIFFITH_OBSERVATORY -> listOf(
        "ggttttt", "ggtttttttss", "gttttttttssss", "gtttttttttsssss", "gtttstttttsssssss",
        "gtttstttttsssssss", "gtttstttttssssssssd", "gtttstttttssssssssd", "sssssssssssssssssss",
        "wwwwwwwwwwwwwwwwwss", "wggwggwggwggwggwbbs", "wwwwwwwwwwwwwwwwwss",
        "ggttt........wwwwwwwwwwwwwwwwwss........ggttt", "gttttss.......gggggggggggggggggbs.......gttttss",
        "gttttssss......wbbbbbbbbbbbbbbbs......gttttssss", "tttttssss......wwwwwwwwwwwwwwwss......tttttssss",
        "sssssssss......wbswbswbswbswbsbs......sssssssss", "wwwwwwwwwwwwwwwwwbswbswbswbswbsbswwwwwwwwwwwwwwww",
        "wbswbswbswbswbswwbswbswbswbswbsbswwbswbswbswbswbs", "wwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwss",
        "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbd"
    )
    Landmark.SAINT_SOPHIA -> listOf(
        "g", "ggg", "g", "g", "gwg", "gwggb", "ggggb", "bbb", "wws", "wbs", "wws", "gwb",
        "g.......ggwgb.......g", "ggg.....ggwwwgb.....ggg", "g......ggwwwgb......g",
        "gtg....ggwwwggbb....gtg", "gtttb...gggggggbb...gtttb", "ttttb...gggggggbb...ttttb",
        "ttttttb..bbbbbbbbb..ttttttb", "bbbbbbb..wwwwwwwws..bbbbbbb", "wwwwwss..wbwbwbwbs..wwwwwss",
        "g....wbwbwbs..wbwbwbwbs..wbwbwbs....g", "gtg...wbwbwbs..wbwbwbwbs..wbwbwbs...gtg",
        "gtttb..wwwwwss..wwwwwwwws..wwwwwss..gtttb", "ttttttbttttttttttttgggttttttttttttttttttb",
        "ttttttttttttttttttwwwwwtttttttttttttttttt", "bbbbbbbbbbbbbbbbbwwwwwwwbbbbbbbbbbbbbbbbb",
        "wwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwss", "wbwbwbwwbwbwbwwbbwwoowwbbwwbwbwbwwbwbwbss",
        "wbwbwbwwbwbwbwwbbwwbbwwbbwwbwbwbwwbwbwbss", "wwwwwwwwwwwwwwwwwwwbbwwwwwwwwwwwwwwwwwwss",
        "wwbbwwwbbwwwbbwwwbbddbbwwwbbwwwbbwwwbbws", "wwbbwwwbbwwwbbwwwbbddbbwwwbbwwwbbwwwbbws",
        "wwbbwwwbbwwwbbwwwbbddbbwwwbbwwwbbwwwbbws"
    )
    Landmark.HALLGRIMSKIRKJA -> listOf(
        "w", "www", "w", "w", "wws", "wws", "wwwss", "wwwss", "wwwwwss", "wwwwwss", "wwwwwwwss",
        "wwbwbwbss", "wwbwbwbss", "wwbwbwbss", "wwwwwwwss", "wwwbobwss", "wwwbbbwss", "wwwwwwwss",
        "wswwwwwwwss", "wswwwwwwwss", "wswwwwwwwss", "wswwwwwwwss", "wswswwwwwssws", "wswswwwwwssws",
        "wswswwwwwssws", "wswswswwwsswsws", "wswswswwwsswsws", "wswswswwwwwsswsws", "wswswswwwwwsswsws",
        "wswswswswwwwwsswswsws", "wswswswswwwwwsswswsws", "wswswswswswwwwwsswswswsws",
        "wswswswswswwbbbwwsswswswsws", "wswswswswswswbbbbbwswswswswswsws",
        "wswswswswswswswbbbbbwswswswswswswsws", "wswswswswswswswbdddbwswswswswswswsws",
        "wswswswswswswswbdddbwswswswswswswsws"
    )
    Landmark.VARNA_CATHEDRAL -> listOf(
        "g", "ggg", "g", "g", "gwg", "gwg", "gwg", "bbb", "ggggg", "gwggggb", "gwwgggggb",
        "gwwgggggb", "gwwggggggbb", "gwgggggggbb", "gggggggggbb", "bbbbbbbbbbb", "wwwwwwwwwws", "wbwbwbwbwbs",
        "g......wbwbwbwbwbs......g", "ggg.....wbwbwbwbwbs.....ggg", "g......wbwbwbwbwbs......g",
        "gwg.....wwwwwgwwwws.....gwg", "gwggb....bbbgwwwgbbb....gwggb", "gwwgggb....bgwwwwwgb....gwwgggb",
        "gwwgggb...bgwwwwwwwgb...gwwgggb", "gggggbb..bgwwwbbbwwwgb..gggggbb", "bbbbbbb.bgwwwb***bwwwgb.bbbbbbb",
        "wwwwwwsbgwwwbb***bbwwwgbwwwwwws", "wbwbwbswwwwwwb***bwwwwwswbwbwbs", "wbwbwbswwwwwwwbbbwwwwwwswbwbwbs",
        "wbwbwbswbbwbbwbbbwbbwbbssbwbwbs", "wwwwwwswbbwbbwbdbwbbwbbsswwwwws", "wbbbbbwwwwwwwbdddbwwwwwwwbbbbbs",
        "wbbbbbwwbbbbbbdddbbbbbbwwbbbbbs", "wbbbbbwwbbbbbbdddbbbbbbwwbbbbbs"
    )
}

/** Backlit stone, copper and windows. Distant buildings pick up some of the real sky behind them. */
internal enum class LandmarkLight(
    val far: Int, val roof: Int, val shade: Int, val ink: Int, val stone: Int, val gold: Int,
    val copper: Int, val red: Int, val lamp: Int
) {
    DAY(0x643E6995, 0xC8406992.toInt(), 0xEB25496D.toInt(), 0xFF183956.toInt(), 0xFFCEE0E4.toInt(),
        0xFFFFCB73.toInt(), 0xFF4F9897.toInt(), 0xFFF06443.toInt(), 0xFFFFF3CF.toInt()),
    DUSK(0x78695276, 0xD3594569.toInt(), 0xF0363157.toInt(), 0xFF252547.toInt(), 0xFFEAAB8D.toInt(),
        0xFFFFCB6C.toInt(), 0xFF786286.toInt(), 0xFFFF7948.toInt(), 0xFFFFEDA3.toInt()),
    NIGHT(0x9044598A.toInt(), 0xEB253863.toInt(), 0xFF142444.toInt(), 0xFF09132E.toInt(), 0xFF7984AC.toInt(),
        0xFFFFB459.toInt(), 0xFF3B5882.toInt(), 0xFFFF6931.toInt(), 0xFFFFE799.toInt());

    companion object {
        fun at(elevation: Float) = when {
            elevation < -4f -> NIGHT
            elevation < 8f -> DUSK
            else -> DAY
        }
    }
}

/** Let the actual sky come through the haze. Near trees keep their contrast longer than far roofs. */
internal enum class LandmarkWeather {
    CLEAR, FOG, SNOW, RAIN;

    fun through(x: Int, y: Int, color: Int, depth: Int): Int {
        if (this == CLEAR || this == SNOW) return color
        val mist = if (this == FOG) 1f else 0.4f
        val loss = (0.12f + 0.16f * depth + 0.32f * y / LandmarkArt.HEIGHT) * mist
        val steps = (loss * 8 + mapBayer(x, y)).toInt()
        val alpha = (color ushr 24) * (8 - steps) / 8
        return (alpha shl 24) or (color and 0xFFFFFF)
    }
}

/** Leave both ends free for the low sun; the main building stands one third of the way in. */
internal object LandmarkArt {
    const val WIDTH = 144
    const val HEIGHT = 40

    /** Sample relative to the spire, not the left edge: even a one-cell mast must survive at 4×. */
    fun raster(
        skyline: CitySkyline, light: LandmarkLight, width: Int, height: Int,
        weather: LandmarkWeather = LandmarkWeather.CLEAR
    ): IntArray {
        val pivot = if (skyline.onRight) WIDTH * 2 / 3 else WIDTH / 3
        val art = paint(skyline, light, pivot, weather)
        // Fit each side to its own edge so rounding the spire never clips the last tree.
        val column = (pivot.toFloat() * (width - 1) / (WIDTH - 1)).roundToInt()
        val sourceX = IntArray(width) { x ->
            when {
                // The Eiffel Tower's upper lattice is two thin rails with sky between them.
                width < WIDTH && abs(x - column) <= 1 -> pivot + (x - column)
                x <= column -> (x.toFloat() * pivot / column).roundToInt()
                else -> pivot + ((x - column).toFloat() * (WIDTH - 1 - pivot) / (width - 1 - column)).roundToInt()
            }
        }
        return IntArray(width * height) { i ->
            val y = ((i / width + 0.5f) * HEIGHT / height).toInt()
            art[y * WIDTH + sourceX[i % width]]
        }
    }

    private fun paint(skyline: CitySkyline, light: LandmarkLight, centre: Int, weather: LandmarkWeather): IntArray = with(light) {
        val pixels = IntArray(WIDTH * HEIGHT)
        val place = skyline.landmark
        val tall = skyline.highRise
        val backdrop = java.util.Random(skyline.seed.toLong())
        val hill = place == Landmark.GRIFFITH_OBSERVATORY
        val lamps = light != LandmarkLight.DAY
        val snowing = weather == LandmarkWeather.SNOW
        val snow = when (light) {
            LandmarkLight.DAY -> 0xFFF2FAFF.toInt()
            LandmarkLight.DUSK -> 0xFFFFE6E0.toInt()
            LandmarkLight.NIGHT -> 0xFFA8BFEA.toInt()
        }
        fun dot(x: Int, y: Int, color: Int, depth: Int) {
            pixels[y * WIDTH + x] = weather.through(x, y, color, depth)
        }

        // Two receding rows of roofs, lower towards the edges of the card. The windows are fixed,
        // even at dusk when they light up. Never use a fresh random seed on a redraw.
        for (row in 0..1) {
            var left = 2 + row * 3
            while (left < WIDTH - 5) {
                val seed = if (place != null) (left * 37 + row * 13 + place.ordinal * 17) % 71 else backdrop.nextInt(71)
                val width = minOf(4 + seed % 7, WIDTH - 2 - left)
                val edge = minOf(left, WIDTH - left - width)
                val height = if (row == 0) {
                    if (tall) 8 + seed % 16 else 5 + seed % 9
                } else {
                    if (tall) 5 + seed % 10 else 4 + seed % 6
                }
                val top = HEIGHT - minOf(edge, height)
                val face = if (row == 0) far else roof
                val depth = 3 - row
                val raised = width >= 6 && seed % 3 != 0
                if (raised) {
                    for (u in 2 until width - 2) dot(left + u, top - 1, if (snowing) snow else face, depth)
                    if (tall && seed % 2 == 0) {
                        dot(left + 2, top - 2, face, depth)
                        dot(left + 2, top - 3, face, depth)
                    }
                }
                for (u in 0 until width) {
                    val x = left + u
                    for (y in top until HEIGHT) {
                        val window = u % 2 == 1 && u < width - 1 && (y - top) % 3 == 1 && (seed + u * y) % 7 < 3
                        dot(x, y, when {
                            snowing && y == top && (!raised || u < 2 || u >= width - 2) -> snow
                            row == 0 -> if (window && lamps) stone else far
                            window && lamps -> if ((x + y) % 4 == 0) lamp else gold
                            u >= width - 2 -> shade
                            else -> roof
                        }, depth)
                    }
                }
                left += width + 1
            }
        }

        val rows = place?.rows ?: skyline.townRows()
        val base = HEIGHT - if (hill) 11 else 1
        for ((y, row) in rows.withIndex()) {
            for (x in row.indices) {
                val color = when (row[x]) {
                    'g' -> gold
                    'b' -> if (lamps && place == Landmark.EIFFEL_TOWER) gold else shade
                    's' -> roof
                    'd' -> ink
                    'w' -> stone
                    't' -> copper
                    'r' -> red
                    'o' -> if (lamps) lamp else shade
                    '*' -> lamp
                    else -> continue
                }
                // A ledge needs a run of stone with open sky above it, not just an antenna.
                val above = rows.getOrNull(y - 1)
                val ledge = snowing && row[x] != '*' && x in 1 until row.lastIndex &&
                    row[x - 1] != '.' && row[x + 1] != '.' &&
                    (above == null || (above.getOrNull(x - row.length / 2 + above.length / 2) ?: '.') == '.')
                dot(centre - row.length / 2 + x, base - rows.size + y, if (ledge) snow else color, 1)
            }
        }

        // A stepped, dithered tree line ties the miniature to the top of the glass.
        for (x in 0 until WIDTH) {
            val distance = abs(centre - x)
            val hump = if (hill) (12 - (distance - 21).coerceAtLeast(0) / 4).coerceAtLeast(0) else 0
            val crown = if (distance < 14) 2 else 4 - abs(x % 9 - 4) / 2 + (x / 9 * 7) % 3
            val height = minOf(x, WIDTH - 1 - x, maxOf(hump, crown))
            for (dy in 0 until height) {
                val y = HEIGHT - 1 - dy
                val sunlit = mapBayer(x, y) < (dy + 1f) / height
                val color = when {
                    snowing && dy == height - 1 -> snow
                    !sunlit -> ink
                    lamps -> shade
                    else -> copper
                }
                dot(x, y, color, 0)
            }
        }
        pixels
    }
}
