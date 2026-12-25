package com.pixelweather.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import com.pixelweather.core.model.HourlyIconKind
import kotlin.math.floor

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPixelMatrix(
    rows: List<String>,
    palette: Map<Char, Color>
) {
    val h = rows.size
    val w = rows.firstOrNull()?.length ?: return
    val cell = minOf(size.width / w, size.height / h)
    val startX = (size.width - cell * w) * 0.5f
    val startY = (size.height - cell * h) * 0.5f

    for (y in 0 until h) {
        val row = rows[y]
        for (x in 0 until row.length) {
            val col = palette[row[x]] ?: continue
            drawRect(
                color = col,
                topLeft = Offset(floor(startX + x * cell), floor(startY + y * cell)),
                size = Size(cell + 0.6f, cell + 0.6f)
            )
        }
    }
}

private val WeatherPalette = mapOf(
    'W' to Color(0xFFF6FAFF),
    'L' to Color(0xFFD2DFEC),
    'M' to Color(0xFF93A8BD),
    'D' to Color(0xFF566B7F),
    'S' to Color(0xFF3A4C5D),
    'B' to Color(0xFF64CBFF),
    'C' to Color(0xFFBDEEFF),
    'Y' to Color(0xFFFFDE6B),
    'O' to Color(0xFFF2AA4C)
)

/**
 * Upgraded high-DPI 20x18 pixel-art weather icons matching 32352.png / t6346346.png.
 *
 * The renderer centres the whole grid, so keep the empty rows above and below the art balanced.
 * Rain and storm clouds all start on row 1 so they stay level across the hourly strip. Grids are
 * 20 wide and at most 20 tall, which keeps the cell size identical between icons.
 */
@Composable
fun PixelWeatherIcon(
    kind: HourlyIconKind,
    modifier: Modifier = Modifier
) {
    val grid = when (kind) {
        HourlyIconKind.SUN -> listOf(
            "....................",
            ".........Y..........",
            ".........Y..........",
            "....Y....O....Y.....",
            ".....O.......O......",
            ".......OYYYO........",
            "......OYYYYYO.......",
            "......YYYYYYY.......",
            "..YYO.YYYYYYY.OYY...",
            "......YYYYYYY.......",
            "......OYYYYYO.......",
            ".......OYYYO........",
            ".....O.......O......",
            "....Y....O....Y.....",
            ".........Y..........",
            ".........Y..........",
            "...................."
        )
        HourlyIconKind.CLEAR_NIGHT -> listOf(
            "....................",
            "....................",
            "........YYYY........",
            "......YYYYY.........",
            ".....YYYY...........",
            "....YYYY............",
            "...YYYY........W....",
            "...YYYY.......WWW...",
            "...YYYY........W....",
            "...YYYY.............",
            "....YYYY......W.....",
            "....YYYYY....WWW....",
            ".....YYYYY....W.....",
            "......YYYYYYYYYY....",
            ".......YYYYYYYYY....",
            ".........YYYYYY.....",
            "....................",
            "...................."
        )
        HourlyIconKind.PARTLY_CLOUDY_NIGHT -> listOf(
            "....................",
            "....................",
            "..............YYY...",
            ".............YYYY...",
            "............YYYY....",
            "............YYYYY...",
            "......LLLL..YYYYY...",
            "....LLWWWWL.YYYYYY..",
            "...LWWWWWWWWYYYYYY..",
            "..LWWWWWWWWWWYYYY...",
            ".WWWWWWWWWWWWWLL....",
            ".WWWWWWWWWWWWWWWL...",
            "WWWWWWWWWWWWWWWWWW..",
            "LWWWWWWWWWWWWWWWWL..",
            ".LLLLLLLLLLLLLLLL...",
            "..MMMMMMMMMMMMMM....",
            "....................",
            "...................."
        )
        HourlyIconKind.CLOUDY -> listOf(
            "....................",
            "....................",
            "....................",
            ".......LLLLLL.......",
            ".....LLWWWWWWL......",
            "....LWWWWWWWWWL.....",
            "...LWWWWWWWWWWWL....",
            "..LWWWWWWWWWWWWLL...",
            ".WWWWWWWWWWWWWWWWL..",
            ".WWWWWWWWWWWWWWWWW..",
            "WWWWWWWWWWWWWWWWWWW.",
            "LWWWWWWWWWWWWWWWWWL.",
            ".LLLLLLLLLLLLLLLLL..",
            "..MMMMMMMMMMMMMMM...",
            "....................",
            "....................",
            "...................."
        )
        HourlyIconKind.LIGHT_RAIN -> listOf(
            "....................",
            "......LLLLL.........",
            "....LLWWWWWWL.......",
            "...LWWWWWWWWWL......",
            "...WWWWWWWWWWLLL....",
            "..LWWWWWWWWWWWWWL...",
            ".LWWWWWWWWWWWWWWWL..",
            ".WWWWWWWWWWWWWWWWW..",
            ".LWWWWWWWWWWWWWWWL..",
            "..LLLLLLLLLLLLLLL...",
            "...MMMMMMMMMMMMM....",
            "....................",
            ".....B.........B....",
            "....C.........C.....",
            "....................",
            "..........B.........",
            ".........C..........",
            "...................."
        )
        HourlyIconKind.MOD_RAIN -> listOf(
            "....................",
            "......LLLLL.........",
            "....LLWWWWLL........",
            "...LWWWWLLLLL.......",
            "...LWWWWLLLLLLLL....",
            "..MLLLLLLLLLLLLLL...",
            ".MLLLLLLLLLLLLLLLM..",
            ".LLLLLLMMMMMMMMMMM..",
            ".MMMMMMMMMMMMMMMMM..",
            "..DDDDDDDDDDDDDDD...",
            "...DDDDDDDDDDDDD....",
            "....................",
            ".....B.......B......",
            "....B.......B.......",
            "...C.....B.C...B....",
            "........B......B....",
            ".......C......C.....",
            "...................."
        )
        HourlyIconKind.HEAVY_RAIN -> listOf(
            "....................",
            "......LLLLL.........",
            "....LLMMMMMM........",
            "...LMMMMMMMMM.......",
            "...LMMMMMMMMMLLL....",
            "..DMMMMMMMMMMMMMM...",
            ".DMMMMMMDDDDDDDDDM..",
            ".DDDDDDDDDDDDDDDDD..",
            ".DDDDDDDDDDDDDDDDD..",
            "..SSSSSSSSSSSSSSS...",
            "...SSSSSSSSSSSSS....",
            "....................",
            ".....B....B....B....",
            "....B....B....B.....",
            "...C....C....C......",
            "........B....B......",
            ".......C....C.......",
            "...................."
        )
        HourlyIconKind.THUNDERSTORM -> listOf(
            "....................",
            "......LLLLL.........",
            "....LLMMMMMM........",
            "...LMMMMMMMMM.......",
            "...LMMMMMMMMMLLL....",
            "..DMMMMMMMMMMMMMM...",
            ".DMMMMMMDDDDDDDDDM..",
            ".DDDDDDDDDDDDDDDDD..",
            "..SSSSSSSSSSSSSSS...",
            ".........YYY........",
            "........YYW.........",
            "....B..YYW..........",
            "...B..YYYYYY....B...",
            "..C......WY....B....",
            "........YY....C.....",
            ".......OY...........",
            "......OO............",
            "...................."
        )
        HourlyIconKind.SNOW -> listOf(
            "....................",
            ".........WW.........",
            "......W..WW..W......",
            ".......W.WW.W.......",
            "........WWWW........",
            "...W.....WW.....W...",
            "....W..C.WW.C..W....",
            ".....W..CWWC..W.....",
            "..WWWWWWWBBWWWWWWW..",
            "..LLLLLLLBBLLLLLLL..",
            ".....L..CLLC..L.....",
            "....L..C.LL.C..L....",
            "...L.....LL.....L...",
            "........LLLL........",
            ".......L.LL.L.......",
            "......L..LL..L......",
            ".........LL.........",
            "...................."
        )
        HourlyIconKind.FOG -> listOf(
            "....................",
            "....................",
            "....................",
            "....................",
            "...LLLLLLLLLLLLLL...",
            "..WWWWWWWWWWWWWWWW..",
            "....................",
            ".WWWWWWWWWWWWWWWWWW.",
            "....................",
            "...LLLLLLLLLLLLLL...",
            "....................",
            "..MMMMMMMMMMMMMMMM..",
            "....................",
            "....LLLLLLLLLLLL....",
            "....................",
            "....................",
            "....................",
            "...................."
        )
    }

    Canvas(modifier = modifier) {
        drawPixelMatrix(grid, WeatherPalette)
    }
}

/**
 * Upgraded high-DPI 20x20 outline UI & dock icons matching 32352.png cleanly.
 */
@Composable
fun PixelTinyIcon(
    type: String,
    tint: Color = PixelWeatherPalette.TextPrimary,
    modifier: Modifier = Modifier
) {
    val grid = when (type) {
        "map" -> listOf(
            "....................",
            "....................",
            "....................",
            "......WWW........WW.",
            "....WW.W.WW....WW.W.",
            "..WW...W..WW.WW...W.",
            ".WW....W...WWW....W.",
            ".W.....W....W.....W.",
            ".W.....W....W.....W.",
            ".W.....W....W.....W.",
            ".W.....W....W.....W.",
            ".W.....W....W.....W.",
            ".W.....W....W.....W.",
            ".W.....W....W.....W.",
            ".W....WWW...W...WWW.",
            ".W..WW...WW.W.WW....",
            ".WWW......WWWW......",
            "....................",
            "....................",
            "...................."
        )
        "nav" -> listOf(
            "....................",
            "....................",
            "....................",
            "..............WWW...",
            "............WWWWW...",
            "..........WWW..WW...",
            "........WWW....WW...",
            "......WWW.....WW....",
            "....WWW.......WW....",
            "..WWW........WW.....",
            "..WWWWWWWW...WW.....",
            "........WW..WW......",
            "........WW..WW......",
            "........WW.WW.......",
            "........WW.WW.......",
            ".........WWW........",
            ".........WWW........",
            "..........W.........",
            "....................",
            "...................."
        )
        "list" -> listOf(
            "....................",
            "....................",
            "....................",
            "....................",
            ".WW...WWWWWWWWWWWWW.",
            ".WW...WWWWWWWWWWWWW.",
            "....................",
            "....................",
            "....................",
            ".WW...WWWWWWWWWWWWW.",
            ".WW...WWWWWWWWWWWWW.",
            "....................",
            "....................",
            "....................",
            ".WW...WWWWWWWWWWWWW.",
            ".WW...WWWWWWWWWWWWW.",
            "....................",
            "....................",
            "....................",
            "...................."
        )
        "cloud" -> listOf(
            "....................",
            "....................",
            "....................",
            "....................",
            ".......WWWWWW.......",
            ".....WWWWWWWWWW.....",
            "....WWWWWWWWWWWW....",
            "...WWWWWWWWWWWWWW...",
            "..WWWWWWWWWWWWWWWW..",
            ".WWWWWWWWWWWWWWWWWW.",
            ".WWWWWWWWWWWWWWWWWW.",
            "WWWWWWWWWWWWWWWWWWWW",
            "WWWWWWWWWWWWWWWWWWWW",
            ".WWWWWWWWWWWWWWWWWW.",
            "..WWWWWWWWWWWWWWWW..",
            "....................",
            "....................",
            "....................",
            "....................",
            "...................."
        )
        "drop", "drop_blue" -> listOf(
            "....................",
            ".........WW.........",
            "........WWWW........",
            ".......WWWWWW.......",
            "......WWWWWWWW......",
            ".....WWWCWWWWWW.....",
            "....WWWCWWWWWWWW....",
            "...WWWCCWWWWWWWWW...",
            "...WWCCWWWWWWWWWW...",
            "..WWWCCWWWWWWWWWWW..",
            "..WWWCCWWWWWWWWWWW..",
            "..WWWWWWWWWWWWWWWW..",
            "..WWWWWWWWWWWWWWWW..",
            "...WWWWWWWWWWWWWW...",
            "...WWWWWWWWWWWWWW...",
            "....WWWWWWWWWWWW....",
            ".....WWWWWWWWWW.....",
            ".......WWWWWW.......",
            "....................",
            "...................."
        )
        "wind" -> listOf(
            "....................",
            "....................",
            "....................",
            "...........WWW......",
            "..........WW.WW.....",
            "............WW......",
            ".WWWWWWWWWWWW.......",
            "....................",
            "....................",
            ".WWWWWWWWWWWWWWWW...",
            "................WW..",
            "...............WW...",
            "....................",
            ".WWWWWWWWWWWWW......",
            ".............WW.....",
            ".............WW.....",
            "...........WWW......",
            "....................",
            "....................",
            "...................."
        )
        "calendar" -> listOf(
            "....................",
            "....................",
            "....WW........WW....",
            "..WWWWWWWWWWWWWWWW..",
            ".WW..WW......WW..WW.",
            ".WWWWWWWWWWWWWWWWWW.",
            ".WW..............WW.",
            ".WW..WW..WW..WW..WW.",
            ".WW..WW..WW..WW..WW.",
            ".WW..............WW.",
            ".WW..WW..WW..WW..WW.",
            ".WW..WW..WW..WW..WW.",
            ".WW..............WW.",
            ".WW..WW..WW..WW..WW.",
            ".WW..WW..WW..WW..WW.",
            ".WW..............WW.",
            ".WWWWWWWWWWWWWWWWWW.",
            "..WWWWWWWWWWWWWWWW..",
            "....................",
            "...................."
        )
        "snow" -> listOf(
            "............",
            ".....WW.....",
            "..W..WW..W..",
            "...W.WW.W...",
            "....CCCC....",
            ".WWWCBBCWWW.",
            ".WWWCBBCWWW.",
            "....CCCC....",
            "...W.WW.W...",
            "..W..WW..W..",
            ".....WW.....",
            "............"
        )
        "aqi" -> listOf(
            "....................",
            "....................",
            "....................",
            "..WW....WW....WW....",
            "..WW....WW....WW....",
            "....................",
            "....................",
            ".....WW....WW....WW.",
            ".....WW....WW....WW.",
            "....................",
            "....................",
            "..WW....WW....WW....",
            "..WW....WW....WW....",
            "....................",
            "....................",
            ".....WW....WW....WW.",
            ".....WW....WW....WW.",
            "....................",
            "....................",
            "...................."
        )
        "uv" -> listOf(
            "....................",
            "....................",
            ".........WW.........",
            ".........WW.........",
            "...WW..........WW...",
            "....W..WWWWWW..W....",
            "......WWWWWWWW......",
            ".....WWWWWWWWWW.....",
            ".....WWWWWWWWWW.....",
            ".WW..WWWWWWWWWW..WW.",
            ".WW..WWWWWWWWWW..WW.",
            ".....WWWWWWWWWW.....",
            ".....WWWWWWWWWW.....",
            "......WWWWWWWW......",
            "....W..WWWWWW..W....",
            "...WW..........WW...",
            ".........WW.........",
            ".........WW.........",
            "....................",
            "...................."
        )
        "sunrise" -> listOf(
            "....................",
            "....................",
            ".........WW.........",
            ".......WWWWWW.......",
            "......WW.WW.WW......",
            ".........WW.........",
            ".........WW.........",
            "....................",
            "...WW....WW....WW...",
            "....W..........W....",
            ".......WWWWWW.......",
            "......WWWWWWWW......",
            ".....WWWWWWWWWW.....",
            ".WWWWWWWWWWWWWWWWWW.",
            ".WWWWWWWWWWWWWWWWWW.",
            "....................",
            "....WWWWWWWWWWWW....",
            "....................",
            "....................",
            "...................."
        )
        "thermo" -> listOf(
            "....................",
            "....................",
            "........WWWW........",
            ".......WW..WW.......",
            ".......WW..WW.......",
            ".......WW..WW.......",
            ".......WW.WWW.......",
            ".......WW.WWW.......",
            ".......WW.WWW.......",
            ".......WW.WWW.......",
            ".......WW.WWW.......",
            ".......WW.WWW.......",
            "......WWW.WWWW......",
            ".....WWWWWWWWW......",
            ".....WWWWWWWWWW.....",
            ".....WWWWWWWWWW.....",
            "......WWWWWWWW......",
            ".......WWWWWW.......",
            "....................",
            "...................."
        )
        "humidity" -> listOf(
            "....................",
            "....................",
            ".........WW.........",
            "........WWWW........",
            ".......WWWWWW.......",
            "......WW....WW......",
            ".....WW......WW.....",
            "....WW...CC...WW....",
            "....WW..CC....WW....",
            "...WW..CC......WW...",
            "...WW..CC......WW...",
            "...WW..........WW...",
            "...WW..........WW...",
            "....WW........WW....",
            "....WW........WW....",
            ".....WWWWWWWWWW.....",
            "......WWWWWWWW......",
            ".......WWWWWW.......",
            "....................",
            "...................."
        )
        "visibility" -> listOf(
            "....................",
            "....................",
            "....................",
            "....................",
            ".......WWWWWW.......",
            ".....WWWWWWWWWW.....",
            "...WWW........WWW...",
            "..WW...WWWWWW...WW..",
            ".WW...WW.CC.WW...WW.",
            ".WW...WWCCCCWW...WW.",
            ".WW...WW.CC.WW...WW.",
            "..WW...WWWWWW...WW..",
            "...WWW........WWW...",
            ".....WWWWWWWWWW.....",
            ".......WWWWWW.......",
            "....................",
            "....................",
            "....................",
            "....................",
            "...................."
        )
        "pressure" -> listOf(
            "....................",
            ".......WWWWWW.......",
            ".....WWWWWWWWWW.....",
            "....WWW......WWW....",
            "...WWW........WWW...",
            "..WWW..........WWW..",
            "..WW........WW..WW..",
            ".WW........WW....WW.",
            ".WW......WWW.....WW.",
            ".WW.....WWWW.....WW.",
            ".WW.....WWWW.....WW.",
            ".WW......WW......WW.",
            ".WW..............WW.",
            "..WW............WW..",
            "..WWW..........WWW..",
            "...WWW........WWW...",
            "....WWW......WWW....",
            ".....WWWWWWWWWW.....",
            ".......WWWWWW.......",
            "...................."
        )
        "moon" -> listOf(
            "....................",
            "....................",
            "....................",
            "........WWWW........",
            "......WWWWW.........",
            ".....WWWW...........",
            "....WWWW............",
            "...WWWW.............",
            "...WWWW.............",
            "...WWWW.............",
            "...WWWW.............",
            "...WWWW.............",
            "....WWWW............",
            "....WWWWW...........",
            ".....WWWWWWW..WW....",
            "......WWWWWWWWWW....",
            "........WWWWWW......",
            "....................",
            "....................",
            "...................."
        )
        "search" -> listOf(
            "....................",
            "....................",
            "......WWWW..........",
            "....WWWWWWWW........",
            "...WWW....WWW.......",
            "...WW......WW.......",
            "..WW........WW......",
            "..WW........WW......",
            "..WW........WW......",
            "..WW........WW......",
            "...WW......WW.......",
            "...WWW....WWW.......",
            "....WWWWWWWWWW......",
            "......WWWW..WWW.....",
            ".............WWW....",
            "..............WWW...",
            "...............WWW..",
            "................WW..",
            "....................",
            "...................."
        )
        "more" -> listOf(
            "....................",
            "....................",
            "....................",
            "....................",
            "....................",
            "....................",
            "....................",
            "....................",
            "...WW....WW....WW...",
            "..WWWW..WWWW..WWWW..",
            "..WWWW..WWWW..WWWW..",
            "...WW....WW....WW...",
            "....................",
            "....................",
            "....................",
            "....................",
            "....................",
            "....................",
            "....................",
            "...................."
        )
        "close" -> listOf(
            "....................",
            "....................",
            "....................",
            "....................",
            "....WW........WW....",
            "....WWW......WWW....",
            ".....WWW....WWW.....",
            "......WWW..WWW......",
            ".......WWWWWW.......",
            "........WWWW........",
            "........WWWW........",
            ".......WWWWWW.......",
            "......WWW..WWW......",
            ".....WWW....WWW.....",
            "....WWW......WWW....",
            "....WW........WW....",
            "....................",
            "....................",
            "....................",
            "...................."
        )
        "plus" -> listOf(
            "....................",
            "....................",
            "....................",
            "....................",
            ".........WW.........",
            ".........WW.........",
            ".........WW.........",
            ".........WW.........",
            ".........WW.........",
            "....WWWWWWWWWWWW....",
            "....WWWWWWWWWWWW....",
            ".........WW.........",
            ".........WW.........",
            ".........WW.........",
            ".........WW.........",
            ".........WW.........",
            "....................",
            "....................",
            "....................",
            "...................."
        )
        "trash" -> listOf(
            "....................",
            "....................",
            "....................",
            ".......WWWWWW.......",
            "....WWWWWWWWWWWW....",
            "....WWWWWWWWWWWW....",
            ".....WW......WW.....",
            ".....WW..WW..WW.....",
            ".....WW..WW..WW.....",
            ".....WW..WW..WW.....",
            ".....WW..WW..WW.....",
            ".....WW..WW..WW.....",
            ".....WW..WW..WW.....",
            ".....WW..WW..WW.....",
            ".....WW......WW.....",
            "......WWWWWWWW......",
            "....................",
            "....................",
            "....................",
            "...................."
        )
        "chart" -> listOf(
            "....................",
            "....................",
            ".WW.................",
            ".WW.................",
            ".WW.........WWWWWWW.",
            ".WW............WWWW.",
            ".WW...........WWWWW.",
            ".WW...WW.....WWW.WW.",
            ".WW..WWWW...WWW..WW.",
            ".WW.WWWWWW.WWW......",
            ".WWWWW..WWWWW.......",
            ".WWWW....WWW........",
            ".WWW................",
            ".WW.................",
            ".WW.................",
            ".WWWWWWWWWWWWWWWWWW.",
            ".WWWWWWWWWWWWWWWWWW.",
            "....................",
            "....................",
            "...................."
        )
        "check" -> listOf(
            "....................",
            "....................",
            "....................",
            "....................",
            "................WWW.",
            "...............WWW..",
            "..............WWW...",
            ".............WWW....",
            "............WWW.....",
            ".WWW.......WWW......",
            "..WWW.....WWW.......",
            "...WWW...WWW........",
            "....WWW.WWW.........",
            ".....WWWWW..........",
            "......WWW...........",
            "....................",
            "....................",
            "....................",
            "....................",
            "...................."
        )
        "updown" -> listOf(
            "....................",
            ".........WW.........",
            "........WWWW........",
            ".......WWWWWW.......",
            "......WWW..WWW......",
            ".....WWW....WWW.....",
            "....WWW......WWW....",
            "....................",
            "....................",
            "....................",
            "....................",
            "....................",
            "....WWW......WWW....",
            ".....WWW....WWW.....",
            "......WWW..WWW......",
            ".......WWWWWW.......",
            "........WWWW........",
            ".........WW.........",
            "....................",
            "...................."
        )
        "chevron_down" -> listOf(
            "....................",
            "....................",
            "....................",
            "....................",
            "....................",
            "....................",
            ".WWW............WWW.",
            "..WWW..........WWW..",
            "...WWW........WWW...",
            "....WWW......WWW....",
            ".....WWW....WWW.....",
            "......WWW..WWW......",
            ".......WWWWWW.......",
            "........WWWW........",
            "....................",
            "....................",
            "....................",
            "....................",
            "....................",
            "...................."
        )
        else -> listOf(
            "....WWWW....",
            "..WW....WW..",
            ".W..WWWW..W.",
            ".W.W....W.W.",
            ".W.W....W.W.",
            ".W..WWWW..W.",
            "..WW....WW..",
            "....WWWW...."
        )
    }

    val palette = if (type == "drop_blue") {
        mapOf(
            'W' to Color(0xFF5DC4FF),
            'C' to Color(0xFFD8F5FF)
        )
    } else if (type == "snow") {
        mapOf(
            'W' to tint,
            'C' to Color(0xFFBDEEFF),
            'B' to Color(0xFF64CBFF)
        )
    } else {
        mapOf(
            'W' to tint,
            'C' to tint.copy(alpha = 0.72f)
        )
    }

    Canvas(modifier = modifier) {
        drawPixelMatrix(grid, palette)
    }
}
