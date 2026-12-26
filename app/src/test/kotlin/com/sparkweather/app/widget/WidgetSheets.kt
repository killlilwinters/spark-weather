package com.sparkweather.app.widget

import com.sparkweather.app.TestAppStrings
import com.sparkweather.app.detail.UnitFormat
import java.awt.Font
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.floor
import kotlin.math.sin

/** Home screens made of numbers, to put widgets on. */
internal enum class TestWallpaper { DUSK, BRIGHT, DARK, BUSY, HILLS;

    fun at(x: Int, y: Int, w: Int, h: Int): Int {
        val u = x / w.toFloat()
        val v = y / h.toFloat()
        fun rgb(r: Float, g: Float, b: Float): Int {
            fun c(f: Float) = (f.coerceIn(0f, 1f) * 255).toInt()
            return (0xFF shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
        }
        return when (this) {
            DUSK -> rgb(0.35f + 0.5f * v, 0.25f + 0.25f * u, 0.55f - 0.25f * v + 0.1f * u)
            BRIGHT -> rgb(0.97f - 0.05f * u, 0.95f - 0.08f * v, 0.90f + 0.06f * u)
            DARK -> rgb(0.05f + 0.05f * u, 0.06f + 0.04f * v, 0.10f + 0.05f * v)
            BUSY -> {
                val n = sin(floor(x / 46f) * 12.9 + floor(y / 46f) * 78.2) * 43758.5
                val k = (n - floor(n)).toFloat()
                if (k < 0.33f) rgb(0.95f, 0.76f, 0.25f) else if (k < 0.66f) rgb(0.13f, 0.45f, 0.55f) else rgb(0.93f, 0.92f, 0.88f)
            }
            HILLS -> {
                val far = 0.45f + 0.06f * sin(u * 9f) + 0.03f * sin(u * 23f)
                val near = 0.68f + 0.08f * sin(u * 6f + 2f)
                if (v > near) rgb(0.12f, 0.30f, 0.20f) else if (v > far) rgb(0.33f, 0.52f, 0.42f) else rgb(0.62f + 0.3f * v, 0.80f, 0.93f)
            }
        }
    }
}

internal class Shown(
    val label: String,
    val kind: WidgetKind,
    val content: WidgetSubject,
    val widthDp: Float,
    val heightDp: Float,
    val look: WidgetLook = WidgetLook(),
    val wallpaper: TestWallpaper = TestWallpaper.DUSK,
    val items: List<TileMetric> = TileMetric.Usual
)

/** Contact sheets of widgets in real pixels. */
internal object WidgetSheets {
    private val glyphs = WidgetGlyphs(PreviewOutlines)

    /** The accent colors Android makes of a wallpaper, 100 and 800, for tinted widgets. */
    var tintLight = 0xFFD5E3FF.toInt()
    var tintDark = 0xFF10305F.toInt()

    fun draw(
        shown: Shown,
        density: Float = 2.75f,
        pixelSizePx: Float = 5f,
        units: UnitFormat = UnitFormat(TestAppStrings.english()),
        easy: Boolean = false,
        around: WidgetSurroundings = WidgetSurroundings(density, pixelSizePx, easy, isWallpaperBright = shown.wallpaper == TestWallpaper.BRIGHT)
    ): BufferedImage {
        val w = (shown.widthDp * density).toInt()
        val h = (shown.heightDp * density).toInt()
        // The Moon has a subject of its own
        val subject = (shown.content as? WidgetSubject.Weather)?.takeIf { shown.kind == WidgetKind.MOON }?.let {
            val place = it.reading.shown.location
            WidgetSubject.Moon(place, java.time.ZoneId.of(place.timezoneId), it.nowMs, it.is24Hour)
        } ?: shown.content
        val picture = WidgetPainter(glyphs, units, around).draw(shown.kind, subject, shown.look, shown.items, w, h)
        val image = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val content = picture.content
        for (i in 0 until w * h) {
            val ground = if (content == null) picture.ground[i] else tint(picture.ground[i], tintDark)
            image.setRGB(i % w, i / w, if (content == null) ground else WidgetCanvas.over(ground, tint(content[i], tintLight)))
        }
        return image
    }

    /** Writes every picture of a moving widget into [folder], and returns the sizes of what goes to the launcher. */
    fun film(shown: Shown, folder: File, density: Float = 2.75f): List<Int> {
        val w = (shown.widthDp * density).toInt()
        val h = (shown.heightDp * density).toInt()
        val around = WidgetSurroundings(density, 5f)
        val painter = WidgetPainter(glyphs, UnitFormat(TestAppStrings.english()), around)
        val picture = painter.draw(shown.kind, shown.content, shown.look, shown.items, w, h, isMoving = true)
        val film = picture.film!!
        val isTinted = shown.look.material == WidgetMaterial.TINTED
        folder.mkdirs()
        // Read back from the very bytes that the launcher gets
        return film.frames(painters = 4).mapIndexed { n, png ->
            val water = ImageIO.read(png.inputStream())
            val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            for (y in 0 until h) for (x in 0 until w) {
                var c = shown.wallpaper.at(x, y, w, h)
                c = WidgetCanvas.over(c, if (isTinted) tint(picture.ground[y * w + x], tintDark) else picture.ground[y * w + x])
                val fx = x - film.left
                val fy = y - film.top
                if (fx in 0 until film.width && fy in 0 until film.height) c = WidgetCanvas.over(c, if (isTinted) tint(water.getRGB(fx, fy), tintLight) else water.getRGB(fx, fy))
                val top = picture.content!![y * w + x]
                image.setRGB(x, y, WidgetCanvas.over(c, if (isTinted) tint(top, tintLight) else top))
            }
            ImageIO.write(image, "png", File(folder, "%03d.png".format(n)))
            png.size
        }.toList()
    }

    private fun tint(argb: Int, color: Int): Int = (argb and (0xFF shl 24)) or (color and 0xFFFFFF)

    /** Rows of widgets, each on its own piece of wallpaper. */
    fun sheet(file: File, rows: List<List<Shown>>, density: Float = 2.75f, draw: (Shown) -> BufferedImage = { draw(it, density) }) {
        val gap = (18 * density).toInt()
        val text = (16 * density).toInt()
        val pictures = rows.map { row -> row.map { it to draw(it) } }
        val width = pictures.maxOf { row -> row.sumOf { it.second.width + 2 * gap } }
        val height = pictures.sumOf { row -> row.maxOf { it.second.height } + 2 * gap + text }
        val sheet = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = sheet.createGraphics()
        g.font = Font(Font.SANS_SERIF, Font.PLAIN, (9 * density).toInt())
        var y = 0
        for (row in pictures) {
            val high = row.maxOf { it.second.height } + 2 * gap
            var x = 0
            for ((shown, image) in row) {
                val wide = image.width + 2 * gap
                for (py in 0 until high) for (px in 0 until wide) sheet.setRGB(x + px, y + py, shown.wallpaper.at(px, py, wide, high))
                g.drawImage(image, x + gap, y + gap, null)
                g.color = java.awt.Color.WHITE
                g.drawString(shown.label, x + gap, y + high + text - (5 * density).toInt())
                x += wide
            }
            y += high + text
        }
        g.dispose()
        file.parentFile?.mkdirs()
        ImageIO.write(sheet, "png", file)
    }
}
