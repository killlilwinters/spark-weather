package com.sparkweather.core.shaders

import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherSceneState
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Pictures of the sea to look at. Runs only with SEA_PREVIEW_OUT set. */
class SeaPreview {
    private val out = System.getenv("SEA_PREVIEW_OUT")
    private val heights = listOf(0.2f, 1f, 4f)

    private class Hour(val name: String, val scene: WeatherSceneState, val elevationDeg: Float, val x: Float, val isMoon: Boolean = false)

    private val hours = listOf(
        Hour("day", WeatherSceneState(condition = WeatherCondition.CLEAR_DAY, solarElevationDeg = 48f, cloudCover = 0.25f, precipIntensity = 0f, windSpeed = 4f), 48f, 0.62f),
        Hour("sunset", WeatherSceneState(condition = WeatherCondition.SUNSET, solarElevationDeg = 2.5f, cloudCover = 0.2f, precipIntensity = 0f, windSpeed = 4f), 3f, 0.70f),
        Hour("night", WeatherSceneState(condition = WeatherCondition.CLEAR_NIGHT, solarElevationDeg = -40f, cloudCover = 0.1f, precipIntensity = 0f, windSpeed = 4f), 24f, 0.6f, true)
    )

    private fun picture(sea: SeaSurface, hour: Hour, columns: Int, rows: Int, focal: Float): Pair<IntArray, StillSea> {
        val horizon = rows * 0.42f
        val y = (horizon - focal * kotlin.math.tan(Math.toRadians(hour.elevationDeg.toDouble())).toFloat())
        val skyRows = (columns * 0.78f).toInt()
        val sky = StillSky.paint(hour.scene, StillSkyView(columns, rows, skyRows, discX = hour.x, discY = y / skyRows, hasDisc = !hour.isMoon))
        return sky to StillSea(sea, SeaView(columns, rows, horizon, focal, hour.x * columns, SeaLight(hour.elevationDeg, 1f, hour.isMoon)), hour.scene, sky)
    }

    @Test
    fun stills() {
        assumeTrue(out != null)
        for ((name, cell) in listOf("5" to 5, "2" to 2)) {
            val columns = 930 / cell
            val rows = 435 / cell
            val sheet = BufferedImage(3 * 950, 3 * 455, BufferedImage.TYPE_INT_RGB)
            heights.forEachIndexed { i, metres ->
                val sea = SeaSurface(metres, 5, 8f)
                val t0 = System.nanoTime()
                for (f in 0 until 30) { sea.moveTo(f / 100f); sea.foamAfter(0.08f) }
                println("sea $metres: ${(System.nanoTime() - t0) / 30 / 1000} us a moment")
                hours.forEachIndexed { j, hour ->
                    val (sky, painter) = picture(sea, hour, columns, rows, 890f / cell)
                    val t1 = System.nanoTime()
                    val water = painter.paint()
                    println("  paint ${hour.name} ${(System.nanoTime() - t1) / 1000} us")
                    for (y in 0 until 435) for (x in 0 until 930) {
                        val k = y / cell * columns + x / cell
                        if (y / cell < rows && x / cell < columns) sheet.setRGB(i * 950 + x, j * 455 + y, if (water[k] != 0) water[k] else sky[k])
                    }
                }
            }
            ImageIO.write(sheet, "png", File(out, "sea-$name.png").also { it.parentFile?.mkdirs() })
        }
    }

    @Test
    fun films() {
        assumeTrue(out != null && System.getenv("SEA_FILM") != null)
        val cell = 5
        val frames = 96
        for (metres in heights) for (hour in hours) {
            if (System.getenv("SEA_FILM") != "all" && hour.name != System.getenv("SEA_FILM")) continue
            val columns = 930 / cell
            val rows = 435 / cell
            val sea = SeaSurface(metres, 5, 8f)
            val (sky, painter) = picture(sea, hour, columns, rows, 890f / cell)
            for (f in -frames / 2 until 0) { sea.moveTo(f / frames.toFloat()); sea.foamAfter(8f / frames) }
            for (f in 0 until frames) {
                sea.moveTo(f / frames.toFloat())
                sea.foamAfter(8f / frames)
                val water = painter.paint()
                val image = BufferedImage(columns, rows, BufferedImage.TYPE_INT_RGB)
                for (k in water.indices) image.setRGB(k % columns, k / columns, if (water[k] != 0) water[k] else sky[k])
                ImageIO.write(image, "png", File(out, "film/${hour.name}-$metres/%03d.png".format(f)).also { it.parentFile?.mkdirs() })
            }
        }
    }
}
