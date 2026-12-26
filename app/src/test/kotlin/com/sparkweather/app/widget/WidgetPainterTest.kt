package com.sparkweather.app.widget

import com.sparkweather.app.TestAppStrings
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.core.model.SavedLocation
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.abs

/** Widgets as they are really drawn, checked without looking at them. */
class WidgetPainterTest {
    private val strings = TestAppStrings.english()
    private val units = UnitFormat(strings)
    private val glyphs = WidgetGlyphs(PreviewOutlines)

    private fun painter(density: Float = 2f, pixels: Float = 5f, isReduced: Boolean = false, units: UnitFormat = this.units) =
        WidgetPainter(glyphs, units, WidgetSurroundings(density, pixels, reduceTransparency = isReduced))

    private fun subject(kind: WidgetKind, weather: WidgetSubject.Weather): WidgetSubject {
        val place = weather.reading.shown.location
        return if (kind == WidgetKind.MOON) WidgetSubject.Moon(place, java.time.ZoneId.of(place.timezoneId), weather.nowMs, false) else weather
    }

    private fun picture(
        kind: WidgetKind, weather: WidgetSubject.Weather, w: Int, h: Int, material: WidgetMaterial = WidgetMaterial.SKY,
        items: List<TileMetric> = TileMetric.Usual, painter: WidgetPainter = painter(), opacity: Float = WidgetSettings.DEFAULT_OPACITY, isMoving: Boolean = false
    ) = painter.draw(kind, subject(kind, weather), WidgetLook(material, opacity), items, w, h, isMoving)

    private fun alpha(argb: Int) = argb ushr 24

    @Test
    fun everyWidgetCanBeDrawnAtEverySizeALauncherGives() {
        val extreme = InventedWeather.content(
            InventedWeather.snapshot(
                SavedLocation("x", "Saint-Rémy-de-Provence-les-Bains-sur-Mer", "", "France", 43.8, 4.8, "Europe/Paris"),
                LocalDateTime.of(2026, 7, 1, 14, 5), 48, listOf(95), listOf(30f), highC = 50, lowC = 38
            ),
            note = "Location off"
        )
        val dry = InventedWeather.content(InventedWeather.snow, normals = null)
        val sizes = listOf(40 to 40, 40 to 300, 60 to 90, 118 to 40, 130 to 50, 260 to 40, 110 to 110, 118 to 111, 250 to 112, 420 to 420, 700 to 90)
        for (kind in WidgetKind.entries) for ((w, h) in sizes) for (weather in listOf(extreme, dry)) for (material in listOf(WidgetMaterial.SKY, WidgetMaterial.TINTED)) {
            val drawn = picture(kind, weather, w * 2, h * 2, material)
            assertEquals(w * 2 * h * 2, drawn.ground.size)
            assertEquals("colored by the launcher", material == WidgetMaterial.TINTED, drawn.content != null)
        }
    }

    @Test
    fun everyCardCanBeATileInEveryLayout() {
        for (metric in TileMetric.entries) for ((w, h) in listOf(70 to 80, 160 to 80, 350 to 80, 165 to 180, 350 to 180)) {
            picture(WidgetKind.TILE, InventedWeather.content(InventedWeather.night), w * 2, h * 2, items = listOf(metric))
        }
    }

    @Test
    fun layoutsFollowTheSize() {
        assertEquals(TileLayout.BEAD, TileLayout.of(40f, 40f))
        assertEquals(TileLayout.BEAD, TileLayout.of(80f, 200f))
        assertEquals(TileLayout.PILL, TileLayout.of(160f, 80f))
        assertEquals(TileLayout.PILL, TileLayout.of(400f, 80f))
        assertEquals(TileLayout.CARD, TileLayout.of(165f, 180f))
        assertEquals(TileLayout.WIDE, TileLayout.of(345f, 180f))
    }

    @Test
    fun aBeadIsRoundInACellOfAnyShape() {
        val drawn = picture(WidgetKind.TILE, InventedWeather.content(InventedWeather.clear), 150, 210)
        fun at(x: Int, y: Int) = alpha(drawn.ground[y * 150 + x])
        assertEquals(255, at(75, 105))
        assertEquals("above the bead", 0, at(75, 20))
        assertEquals("its corner", 0, at(6, 36))
        assertEquals(255, at(75, 40))
    }

    /** How closed the pane of a tinted or sky widget is, from 0 to 1, near its text and away from it. */
    private fun pane(opacity: Float, material: WidgetMaterial = WidgetMaterial.TINTED, isReduced: Boolean = false): Pair<Float, Float> {
        val (w, h) = 700 to 320
        val drawn = painter(isReduced = isReduced)
            .draw(WidgetKind.DETAILS, WidgetSubject.Message("Los Angeles", "Tap to choose another"), WidgetLook(material, opacity), emptyList(), w, h)
        val content = drawn.content ?: return drawn.ground[h / 2 * w + w / 2].let { alpha(it) / 255f to alpha(it) / 255f }
        fun hasText(x: Int, y: Int, reach: Int) =
            (-reach..reach step 2).any { dy -> (-reach..reach step 2).any { dx -> alpha(content[(y + dy) * w + x + dx]) > 0x60 } }
        // The middle, without the light edge
        val cells = (48 until h - 48 step 2).flatMap { y -> (60 until 640 step 2).map { x -> x to y } }
        fun mean(some: List<Pair<Int, Int>>) = (some.map { (x, y) -> alpha(drawn.ground[y * w + x]) }.average() / 255).toFloat()
        return mean(cells.filter { (x, y) -> hasText(x, y, 2) }) to mean(cells.filter { (x, y) -> !hasText(x, y, 40) })
    }

    @Test
    fun theSkyIsClosedAndTheSliderOpensTheGlass() {
        assertEquals("whatever the slider says", 1f, pane(0f, WidgetMaterial.SKY).first, 0f)
        val panes = listOf(0f, 0.2f, 0.6f, 1f).map { pane(it).second }
        assertEquals("the slider only ever adds", panes.sorted(), panes)
        assertTrue("clear: $panes", panes.first() < 0.55f)
        assertTrue("closed: $panes", panes.last() > 0.8f)
        assertTrue("Reduce Transparency", pane(0f, isReduced = true).second > 0.8f)
    }

    /** A widget cannot blur its wallpaper, so there is a soft shade behind the words, except on the clearest glass. */
    @Test
    fun glassIsDarkerBehindItsText() {
        val (near, far) = pane(WidgetSettings.DEFAULT_OPACITY)
        assertTrue("$near behind text, $far away from it", near > far + 0.12f)
        val (nearClear, farClear) = pane(0f)
        assertEquals("only the shadows of the letters on clear glass", farClear, nearClear, 0.1f)
    }

    @Test
    fun theCurveOfTheSunKeepsTheSameDistanceFromEveryText() {
        val winter = InventedWeather.snapshot(
            SavedLocation("r", "Reykjavik", "", "Iceland", 64.15, -21.94, "Atlantic/Reykjavik"), LocalDateTime.of(2026, 12, 18, 13, 30), 1, listOf(3)
        )
        val cases = listOf("values" to Locale.US, "values-de" to Locale.GERMAN).flatMap { (folder, locale) ->
            listOf(InventedWeather.clear, InventedWeather.dusk, winter).map { TestAppStrings.forFolder(folder, locale) to it }
        }
        for (density in listOf(2f, 2.75f)) for (widthDp in listOf(258, 350, 440)) {
            val gaps = cases.map { (texts, weather) ->
                val units = UnitFormat(texts)
                val w = (widthDp * density).toInt()
                val h = (88 * density).toInt()
                val shown = InventedWeather.content(weather, texts, is24Hour = texts !== strings)
                // Without the ground, which has a horizon and stars of its own
                val canvas = WidgetCanvas(w, h, density, 5, glyphs, WidgetInk(), false)
                TileFace(WidgetParts(canvas, units, null), TileReader(shown.reading, units, shown.nowMs, shown.is24Hour).read(TileMetric.SUN)).draw(TileLayout.PILL)
                val content = canvas.front
                // Columns with something in them besides the one thin line of the horizon
                val used = (0 until w).map { x -> (0 until h).count { y -> alpha(content[y * w + x]) > 60 } > 2 * density.toInt() + 1 }
                val curve = longestGap(used)
                // The curve fades in, so its first visible column is a little further than its beginning
                assertTrue("${used.lastIndexOf(true) / density} of $widthDp is inside the round end", used.lastIndexOf(true) <= w - 18 * density)
                curve / density
            }
            assertTrue("$widthDp: $gaps", gaps.max() - gaps.min() < 2f && gaps.max() < 26f)
        }
    }

    private fun longestGap(used: List<Boolean>): Int {
        var most = 0
        var run = 0
        for (x in used.indexOf(true)..used.lastIndexOf(true)) {
            run = if (used[x]) 0 else run + 1
            most = maxOf(most, run)
        }
        return most
    }

    @Test
    fun onlyTheSeaMoves() {
        val coast = InventedWeather.content(InventedWeather.sea(InventedWeather.clear, 1.2f))
        val still = picture(WidgetKind.WAVES, coast, 330, 180)
        assertNull(still.film)
        val moving = picture(WidgetKind.WAVES, coast, 330, 180, isMoving = true)
        val film = moving.film!!
        assertNotNull(moving.content)
        assertTrue(film.left >= 0 && film.top >= 0 && film.left + film.width <= 330 && film.top + film.height <= 180)
        // Without the film, and in its first picture, it looks like the still one
        val first = film.pictures().first()
        val whole = IntArray(330 * 180) { i ->
            val x = i % 330 - film.left
            val y = i / 330 - film.top
            var color = moving.ground[i]
            if (x in 0 until film.width && y in 0 until film.height) color = WidgetCanvas.over(color, first[y * film.width + x])
            WidgetCanvas.over(color, moving.content!![i])
        }
        val off = whole.indices.count { i -> listOf(16, 8, 0).any { abs((whole[i] shr it and 255) - (still.ground[i] shr it and 255)) > 2 } }
        assertTrue("$off pixels differ", off < whole.size / 200)
    }

    /** Android may stop the work at any picture and give it other cores when it goes on. */
    @Test
    fun aFilmIsTheSameHoweverManyMakeIt() {
        val coast = InventedWeather.content(InventedWeather.sea(InventedWeather.clear, 1.2f))
        val film = picture(WidgetKind.WAVES, coast, 330, 180, isMoving = true).film!!
        val alone = film.frames().take(9).toList()
        var painters = 4
        val together = film.frames { painters.also { painters = 5 - painters } }.take(9).toList()
        alone.indices.forEach { assertArrayEquals("picture $it", alone[it], together[it]) }
        film.pictures().take(9).forEachIndexed { i, pixels ->
            val shown = javax.imageio.ImageIO.read(alone[i].inputStream())
            assertArrayEquals("picture $i", pixels, IntArray(pixels.size) { shown.getRGB(it % film.width, it / film.width) })
        }
    }

    @Test
    fun anInlandCityHasNoSeaAndSaysSo() {
        val inland = InventedWeather.content(InventedWeather.snow)
        assertNull(picture(WidgetKind.WAVES, inland, 330, 180, isMoving = true).film)
        assertTrue(describeWidget(WidgetKind.WAVES, inland, emptyList(), units).contains("Denver"))
        assertFalse("nothing is shown among other lines", TileReader(inland.reading, units, inland.nowMs, false).has(TileMetric.WAVES))
        val with = picture(WidgetKind.DETAILS, inland, 330, 360, items = listOf(TileMetric.WIND, TileMetric.WAVES))
        val without = picture(WidgetKind.DETAILS, inland, 330, 360, items = listOf(TileMetric.WIND))
        assertArrayEquals("and leaves no gap", without.ground, with.ground)
    }

    @Test
    fun everyWidgetSaysWhatItShows() {
        val weather = InventedWeather.content(InventedWeather.clear)
        for (kind in WidgetKind.entries) for (metric in TileMetric.entries) {
            val said = describeWidget(kind, subject(kind, weather), listOf(metric), units)
            assertTrue("$kind $metric: $said", said.length > 10 && said.endsWith(".") && ".." !in said)
        }
    }
}
