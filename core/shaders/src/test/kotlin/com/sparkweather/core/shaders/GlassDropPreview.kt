package com.sparkweather.core.shaders

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Pictures of the drops without a phone: the simulation and [GlassDropRaster] as they run in the
 * app, and the arithmetic of GLASS_DROPS_AGSL repeated here, over a screenshot.
 *
 * Skipped unless DROP_PREVIEW_OUT names a folder to write to and DROP_PREVIEW_BG a screenshot of
 * the app, 1080 px wide. Nobody can tilt a phone for a test, and this shows every angle.
 */
class GlassDropPreview {
    private val out = System.getenv("DROP_PREVIEW_OUT")?.let(::File)
    private val background = System.getenv("DROP_PREVIEW_BG")?.let(::File)
    private val pixelSize = System.getenv("DROP_PREVIEW_PX")?.toFloatOrNull() ?: 5f
    private val only = System.getenv("DROP_PREVIEW_ONLY")?.takeIf { it.isNotEmpty() }

    private val density = 2.75f

    private class Scene(file: File) {
        val image: BufferedImage = ImageIO.read(file)
        val width = image.width
        val height = image.height
        val pixels = IntArray(width * height).also { image.getRGB(0, 0, width, height, it, 0, width) }
    }

    private inner class Stage(val scene: Scene, val px: Float) {
        val sim = GlassDropSimulation()
        val raster = GlassDropRaster()
        val cell = px / density
        val columns = kotlin.math.ceil(scene.width / px).toInt()
        val rows = kotlin.math.ceil(scene.height / px).toInt()
        var lightX = 0f
        var lightY = 0f
        var hasLight = false
        var pullX = 0f
        var pullY = 0f

        init {
            sim.resize(scene.width / density, scene.height / density)
            raster.resize(columns, rows)
        }

        fun run(seconds: Float) {
            var left = seconds
            while (left > 0f) {
                sim.step(minOf(left, 1f / 60f), pullX, pullY)
                left -= 1f / 60f
            }
        }

        fun picture(): BufferedImage {
            raster.draw(sim, cell, lightX, lightY, hasLight, pullX, pullY)
            val w = scene.width
            val h = scene.height
            val result = scene.pixels.copyOf()
            val unit = GlassDropRaster.SHIFT_STEP_DP * density
            for (row in 0 until rows) {
                for (column in 0 until columns) {
                    val m = raster.map[row * columns + column]
                    if (m == 0) continue
                    val r = m and 0xFF
                    val g = m shr 8 and 0xFF
                    val b = m shr 16 and 0xFF
                    val a = m ushr 24
                    val dither = bayer8(column.toFloat(), row.toFloat())
                    val x0 = (column * px).toInt()
                    val y0 = (row * px).toInt()
                    val x1 = minOf(((column + 1) * px).toInt(), w)
                    val y1 = minOf(((row + 1) * px).toInt(), h)
                    if (a == 0) {
                        val depth = floor(b / 255f * 2f + dither) / 2f * SHADOW
                        for (y in y0 until y1) for (x in x0 until x1) {
                            result[y * w + x] = scale(result[y * w + x], 1f - depth)
                        }
                        continue
                    }
                    if (a >= 128) {
                        val tone = (a - 128) / 127f
                        val level = (floor(tone * 3f + dither) / 3f).coerceIn(0f, 1f)
                        if (dither >= b / 255f * 1.02f) continue
                        val color = rgb(
                            0.66f + (0.98f - 0.66f) * level,
                            0.78f + (0.99f - 0.78f) * level,
                            0.92f + (1.0f - 0.92f) * level
                        )
                        for (y in y0 until y1) for (x in x0 until x1) result[y * w + x] = color
                        continue
                    }
                    val sx = (column + 0.5f) * px + (r - 128) * unit
                    val sy = (row + 0.5f) * px + (g - 128) * unit
                    val atX = ((floor(sx / px) + 0.5f) * px).toInt().coerceIn(0, w - 1)
                    val atY = ((floor(sy / px) + 0.5f) * px).toInt().coerceIn(0, h - 1)
                    val seen = scene.pixels[atY * w + atX]
                    val through = floor(b / 255f * 4f + dither) / 4f
                    val shade = DARKEST + (1f - DARKEST) * through.coerceIn(0f, 1f)
                    var cr = (seen shr 16 and 0xFF) / 255f * shade
                    var cg = (seen shr 8 and 0xFF) / 255f * shade
                    var cb = (seen and 0xFF) / 255f * shade
                    val isGlint = a == GlassDropRaster.GLINT
                    val light = if (isGlint) 0f else (a - 1) / GlassDropRaster.LIGHT_STEPS
                    val lit = (floor(light * 4f + dither) / 4f).coerceIn(0f, 1f) * LIGHT_MOST
                    cr += (0.93f - cr) * lit
                    cg += (0.97f - cg) * lit
                    cb += (1.00f - cb) * lit
                    if (isGlint) {
                        cr = 1f; cg = 1f; cb = 1f
                    }
                    val color = rgb(cr, cg, cb)
                    for (y in y0 until y1) for (x in x0 until x1) result[y * w + x] = color
                }
            }
            return BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { it.setRGB(0, 0, w, h, result, 0, w) }
        }
    }

    private fun rgb(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or ((r.coerceIn(0f, 1f) * 255f).roundToInt() shl 16) or
            ((g.coerceIn(0f, 1f) * 255f).roundToInt() shl 8) or (b.coerceIn(0f, 1f) * 255f).roundToInt()

    private fun scale(color: Int, by: Float): Int =
        rgb((color shr 16 and 0xFF) / 255f * by, (color shr 8 and 0xFF) / 255f * by, (color and 0xFF) / 255f * by)

    private fun bayer2(x: Float, y: Float): Float {
        val ax = floor(x)
        val ay = floor(y)
        val v = ax * 0.5f + ay * ay * 0.75f
        return v - floor(v)
    }

    private fun bayer8(x: Float, y: Float): Float =
        bayer2(x, y) + 0.25f * bayer2(0.5f * x, 0.5f * y) + 0.0625f * bayer2(0.25f * x, 0.25f * y)

    private fun crop(image: BufferedImage, cx: Float, cy: Float, half: Int, zoom: Int): BufferedImage {
        val x = (cx * density).toInt() - half
        val y = (cy * density).toInt() - half
        val result = BufferedImage(2 * half * zoom, 2 * half * zoom, BufferedImage.TYPE_INT_RGB)
        for (py in 0 until 2 * half * zoom) for (px in 0 until 2 * half * zoom) {
            val sx = (x + px / zoom).coerceIn(0, image.width - 1)
            val sy = (y + py / zoom).coerceIn(0, image.height - 1)
            result.setRGB(px, py, image.getRGB(sx, sy))
        }
        return result
    }

    private fun strip(images: List<BufferedImage>, perRow: Int = images.size): BufferedImage {
        val w = images[0].width
        val h = images[0].height
        val rows = (images.size + perRow - 1) / perRow
        val result = BufferedImage(perRow * (w + 4), rows * (h + 4), BufferedImage.TYPE_INT_RGB)
        val g = result.createGraphics()
        images.forEachIndexed { i, image -> g.drawImage(image, (i % perRow) * (w + 4), (i / perRow) * (h + 4), null) }
        g.dispose()
        return result
    }

    private fun small(image: BufferedImage, divide: Int): BufferedImage {
        val result = BufferedImage(image.width / divide, image.height / divide, BufferedImage.TYPE_INT_RGB)
        val g = result.createGraphics()
        g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(image, 0, 0, result.width, result.height, null)
        g.dispose()
        return result
    }

    private fun save(image: BufferedImage, name: String) {
        val file = File(out, "$name-${pixelSize.toInt()}px.png")
        file.parentFile.mkdirs()
        ImageIO.write(image, "png", file)
    }

    private fun stage(): Stage {
        assumeTrue(out != null && background != null && background.exists())
        return Stage(Scene(background!!), pixelSize)
    }

    private fun wants(name: String): Boolean = only == null || only.split(',').contains(name)

    @Test
    fun sittingDrops() {
        val stage = stage()
        assumeTrue(wants("sitting"))
        val at = listOf(
            Triple(90f, 150f, 1f), Triple(200f, 120f, 0.6f), Triple(300f, 210f, 0.2f), Triple(120f, 330f, 0.9f),
            Triple(250f, 400f, 1f), Triple(60f, 520f, 0.4f), Triple(330f, 560f, 0.8f), Triple(190f, 640f, 1f),
            Triple(100f, 700f, 0f), Triple(290f, 720f, 0.5f)
        )
        for ((x, y, strength) in at) stage.sim.rainHit(x, y, strength)
        // Twice into the same place: a big one
        stage.sim.rainHit(250f, 400f, 1f)
        stage.sim.rainHit(252f, 398f, 1f)
        stage.sim.rainHit(190f, 640f, 1f)
        stage.run(1.5f)
        val picture = stage.picture()
        save(picture, "sitting")
        save(strip(listOf(crop(picture, 250f, 400f, 60, 6), crop(picture, 120f, 330f, 60, 6), crop(picture, 190f, 640f, 60, 6))), "sitting-zoom")
    }

    @Test
    fun splash() {
        val stage = stage()
        assumeTrue(wants("splash"))
        val frames = ArrayList<BufferedImage>()
        stage.sim.rainHit(200f, 300f, 1f)
        frames += crop(stage.picture(), 200f, 300f, 70, 3)
        repeat(15) {
            stage.run(1f / 60f)
            frames += crop(stage.picture(), 200f, 300f, 70, 3)
        }
        save(strip(frames, 8), "splash")
    }

    @Test
    fun sliding() {
        val stage = stage()
        assumeTrue(wants("sliding"))
        val rng = FastRandom(7)
        repeat(26) { stage.sim.rainHit(rng.range(20f, 370f), rng.range(40f, 500f), rng.next()) }
        repeat(4) { stage.sim.rainHit(120f + it, 140f, 1f) }
        repeat(3) { stage.sim.rainHit(260f + it, 90f, 1f) }
        stage.run(0.6f)
        stage.pullX = 0.12f
        stage.pullY = 0.99f
        val frames = ArrayList<BufferedImage>()
        repeat(12) {
            stage.run(0.22f)
            frames += small(stage.picture(), 3)
        }
        save(strip(frames, 6), "sliding")
        save(stage.picture(), "sliding-last")
    }

    @Test
    fun snow() {
        val stage = stage()
        assumeTrue(wants("snow"))
        val frames = ArrayList<BufferedImage>()
        stage.sim.snowHit(200f, 300f, 1f)
        stage.sim.snowHit(150f, 280f, 0.2f)
        for (t in listOf(0.02f, 0.1f, 0.6f, 0.6f, 0.4f, 0.4f, 0.4f, 0.4f, 0.4f, 0.4f)) {
            stage.run(t)
            frames += crop(stage.picture(), 180f, 295f, 90, 3)
        }
        save(strip(frames, 5), "snow")
    }

    @Test
    fun downpour() {
        val stage = stage()
        assumeTrue(wants("downpour"))
        val rng = FastRandom(99)
        val w = stage.sim.width
        val h = stage.sim.height
        var t = 0f
        while (t < 14f) {
            if (rng.next() < 7f / 60f) stage.sim.rainHit(rng.next() * w, rng.next() * h, 0.6f + 0.4f * rng.next())
            repeat(2) { if (rng.next() < 0.6f) stage.sim.ripple(rng.next() * w, rng.next() * h) }
            // Lying nearly level, the lower edge a little down
            stage.pullX = 0.03f
            stage.pullY = 0.22f
            stage.run(1f / 60f)
            t += 1f / 60f
        }
        save(stage.picture(), "downpour")
    }
}

private const val SHADOW = 0.30f
private const val DARKEST = 0.30f
private const val LIGHT_MOST = 0.92f
