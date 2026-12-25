package com.sunsetweather.app.detail

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
import com.sunsetweather.core.model.MoonGeometry
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal object MoonColors {
    val Sheet = Color(0xFF000000)
    val Section = Color(0xFF191B1F)
    val Card = Color(0xFF24272D)
    val Outline = Color(0xFF2B2E34)
    val Divider: Color get() = if (PixelWeatherPalette.increaseContrast) Color(0xFF6C737E) else Color(0xFF1D2025)
    val CardDivider: Color get() = if (PixelWeatherPalette.increaseContrast) Color(0xFF7C838E) else Color(0xFF32363D)
    val Selected = Color(0xFF3D424B)
    val Muted: Color get() = if (PixelWeatherPalette.increaseContrast) Color(0xFFC3C9D2) else Color(0xFF8C929B)
    val HourTick: Color get() = if (PixelWeatherPalette.increaseContrast) Color(0xFFAEB4BD) else Color(0xFF5E636B)
    val Accent = Color(0xFF7CD4FF)
}

/**
 * Flat shape on the virtual pixel grid, kept as rectangles (left, top, right, bottom). The renderer
 * batches those, whereas a path with this many corners would be tessellated or masked every frame.
 */
internal class PixelShape(private val edges: FloatArray) {
    fun draw(scope: DrawScope, color: Color) {
        for (i in edges.indices step 4) {
            scope.drawRect(
                color = color,
                topLeft = Offset(edges[i], edges[i + 1]),
                size = Size(edges[i + 2] - edges[i], edges[i + 3] - edges[i + 1])
            )
        }
    }
}

/** Rounded rectangle whose corners step along the virtual pixel grid. */
internal fun steppedRoundRect(size: Size, radiusPx: Float, px: Float, inset: Float = 0f): PixelShape {
    val left = inset
    val top = inset
    val right = size.width - inset
    val bottom = size.height - inset
    val r = ((radiusPx - inset) / px).roundToInt().coerceAtLeast(0)
    val edges = ArrayList<Float>()
    fun add(vararg edge: Float) = edge.forEach { edges += it }

    fun stepAt(row: Int): Int {
        val up = r - row - 0.5f
        return (r - sqrt(r * r - up * up)).roundToInt()
    }
    var row = 0
    while (row < r) {
        // Rows with the same step share one rectangle
        val start = row
        val step = stepAt(row)
        while (row < r && stepAt(row) == step) row++
        val x = step * px
        add(left + x, top + start * px, right - x, top + row * px)
        add(left + x, bottom - row * px, right - x, bottom - start * px)
    }
    add(left, top + r * px, right, bottom - r * px)
    return PixelShape(edges.toFloatArray())
}

/** Shape made of [cells] x [cells] virtual pixels, one rectangle per horizontal run. */
internal fun pixelShape(cells: Int, px: Float, isFilled: (x: Int, y: Int) -> Boolean): PixelShape {
    val edges = ArrayList<Float>()
    for (y in 0 until cells) {
        var x = 0
        while (x < cells) {
            if (!isFilled(x, y)) {
                x++
                continue
            }
            val start = x
            while (x < cells && isFilled(x, y)) x++
            edges += start * px
            edges += y * px
            edges += x * px
            edges += (y + 1) * px
        }
    }
    return PixelShape(edges.toFloatArray())
}

/** Ring with an arrow; [pointsLeft] false mirrors it. */
internal fun returnArrowShape(cells: Int, px: Float, pointsLeft: Boolean): PixelShape {
    val centre = (cells - 1) / 2f
    val outer = cells / 2f
    val stroke = max(1f, cells / 16f)
    val half = stroke * 0.5f
    val shaft = (cells * 0.24f).roundToInt()
    val flapLength = shaft * 0.95f * 1.4142135f
    return pixelShape(cells, px) { x, y ->
        val dx = (x - centre) * if (pointsLeft) 1f else -1f
        val dy = abs(y - centre)
        val distance = sqrt(dx * dx + dy * dy)
        val ring = distance <= outer && distance > outer - stroke
        // Match stem and diagonal arrowhead perpendicular widths to the ring stroke
        val line = dy <= half && dx >= -shaft && dx <= shaft
        val along = dx + shaft
        val perp = abs(along - dy) * 0.70710677f
        val proj = (along + dy) * 0.70710677f
        val head = along >= -half && proj >= 0f && proj <= flapLength && perp <= half
        ring || line || head
    }
}

private val BAYER_8 = IntArray(64).also { m ->
    for (y in 0 until 8) for (x in 0 until 8) {
        var v = 0
        for (bit in 0 until 3) {
            val bx = (x shr bit) and 1
            val by = (y shr bit) and 1
            v = v or (((bx xor by) shl 1) or by shl (2 * (2 - bit)))
        }
        m[y * 8 + x] = v
    }
}

/** Ordered-dither threshold in 0..1 for a virtual pixel. */
private fun bayer(x: Int, y: Int): Float = (BAYER_8[(y and 7) * 8 + (x and 7)] + 0.5f) / 64f

/** One bitmap pixel per virtual pixel: opaque [color] at x = 0, dissolving towards the right. */
internal fun ditheredFade(widthCells: Int, heightCells: Int, color: Color): ImageBitmap {
    val argb = color.toArgb()
    val pixels = IntArray(widthCells * heightCells) { i ->
        val x = i % widthCells
        val coverage = 1f - (x + 0.5f) / widthCells
        if (coverage > bayer(x, i / widthCells)) argb else 0
    }
    return bitmap(pixels, widthCells, heightCells)
}

/** Lunar maria as (longitude, latitude, half-width, half-height) in degrees; see PIXEL_MOON_3D_AGSL. */
private val MARIA = floatArrayOf(
    -54f, 24f, 17f, 24f, -43f, 3f, 19f, 14f, -18f, 34f, 20.5f, 16f, 18f, 27f, 12f, 11f,
    31f, 8f, 15f, 11.5f, 59f, 17f, 9.5f, 7.5f, 51f, -6f, 9.5f, 12.5f, 35f, -15f, 7f, 6.5f,
    -16f, -20f, 11f, 10f, -39f, -24f, 7.5f, 7f, -6f, 57f, 42f, 5f, -25f, -4f, 12f, 10f
)

private val RAMP = intArrayOf(
    0xFF16212F.toInt(), 0xFF253242.toInt(), 0xFF384453.toInt(), 0xFF4E5864.toInt(), 0xFF68707A.toInt(),
    0xFF878D94.toInt(), 0xFFABB0B5.toInt(), 0xFFD1D6DB.toInt(), 0xFFF4F8FD.toInt()
)

/**
 * Small Moons for the calendar, drawn side by side into one bitmap with one bitmap pixel per
 * virtual pixel. A plain software version of the 3D shader without libration and craters, which
 * would be noise at this size. Runs on a background thread.
 */
internal fun moonSpriteStrip(
    moons: List<MoonGeometry>,
    cells: Int,
    isSouthernHemisphere: Boolean
): ImageBitmap {
    val width = cells * moons.size
    val pixels = IntArray(width * cells)
    val flip = if (isSouthernHemisphere) -1f else 1f
    val half = cells / 2f
    val toDegrees = 57.29578f
    for (y in 0 until cells) for (x in 0 until cells) {
        val px = (x + 0.5f - half) / half * flip
        val py = -(y + 0.5f - half) / half * flip
        val r2 = px * px + py * py
        if (r2 > 1f) continue
        val pz = sqrt(1f - r2)
        val lon = atan2(px, pz) * toDegrees
        val lat = asin(py.coerceIn(-1f, 1f)) * toDegrees
        var mare = 0f
        for (i in MARIA.indices step 4) {
            val ex = (lon - MARIA[i]) / MARIA[i + 2]
            val ey = (lat - MARIA[i + 1]) / MARIA[i + 3]
            mare += max(1.4f - ex * ex - ey * ey, 0f)
        }
        val albedo = 0.80f - 0.38f * mare.coerceAtMost(1f)
        val threshold = bayer(x, y)
        moons.forEachIndexed { index, moon ->
            val sun = px * moon.lightX + py * moon.lightY + pz * moon.lightZ
            val mu0 = sun.coerceAtLeast(0f)
            val lit = (mu0 * (1.30f / (mu0 + pz + 0.10f) + 0.36f)).coerceAtMost(1.15f)
            val level = (albedo * (lit + 0.13f)).coerceIn(0f, 0.999f) * (RAMP.size - 1)
            pixels[y * width + index * cells + x] = RAMP[floor(level + threshold).toInt()]
        }
    }
    return bitmap(pixels, width, cells)
}

private fun bitmap(pixels: IntArray, width: Int, height: Int): ImageBitmap =
    Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()
