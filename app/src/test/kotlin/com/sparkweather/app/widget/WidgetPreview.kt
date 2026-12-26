package com.sparkweather.app.widget

import com.sparkweather.app.widget.InventedWeather.content
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Pictures of all widgets, drawn as the phone draws them: set `WIDGET_PREVIEW_OUT` to a folder to get
 * them, and see [PreviewGlyphs] for the fonts. Skipped without it.
 */
class WidgetPreview {
    private val out = System.getenv("WIDGET_PREVIEW_OUT")?.let(::File)

    @Before
    fun isAskedFor() = assumeTrue(out != null)

    private val weathers = listOf(
        "Clear day" to InventedWeather.clear, "Night" to InventedWeather.night, "Low sun" to InventedWeather.dusk,
        "Rain" to InventedWeather.rain, "Snow" to InventedWeather.snow, "Storm" to InventedWeather.storm, "Overcast" to InventedWeather.cloudy
    )

    private fun sheet(name: String, rows: List<List<Shown>>) = WidgetSheets.sheet(File(out, "$name.png"), rows)

    @Test
    fun forecast() {
        val w = weathers.map { (name, snapshot) -> name to content(snapshot) }
        sheet("forecast-small", w.chunked(4).map { row -> row.map { (n, c) -> Shown(n, WidgetKind.FORECAST, c, 166f, 176f) } })
        sheet("forecast-medium", w.chunked(2).map { row -> row.map { (n, c) -> Shown(n, WidgetKind.FORECAST, c, 350f, 176f) } })
        sheet("forecast-large", w.take(6).chunked(3).map { row -> row.map { (n, c) -> Shown(n, WidgetKind.FORECAST, c, 350f, 376f) } })
        sheet("forecast-largest", listOf(listOf(w[0], w[3]).map { (n, c) -> Shown(n, WidgetKind.FORECAST, c, 350f, 580f) }))
        sheet("forecast-other", listOf(
            w.take(5).map { (n, c) -> Shown(n, WidgetKind.FORECAST, c, 78f, 88f) },
            listOf(w[0], w[3]).map { (n, c) -> Shown(n, WidgetKind.FORECAST, c, 350f, 88f) },
            listOf(w[1], w[4]).map { (n, c) -> Shown(n, WidgetKind.FORECAST, c, 166f, 88f) } + listOf(w[2], w[5]).map { (n, c) -> Shown(n, WidgetKind.FORECAST, c, 166f, 280f) }
        ))
    }

    @Test
    fun daily() {
        val w = weathers.map { (name, snapshot) -> name to content(snapshot) }
        sheet("daily", listOf(w.take(4).map { (n, c) -> Shown(n, WidgetKind.DAILY, c, 166f, 176f) }))
    }

    @Test
    fun tiles() {
        val c = content(InventedWeather.clear)
        val rain = content(InventedWeather.rain)
        fun row(w: Float, h: Float, look: WidgetLook = WidgetLook(), paper: TestWallpaper = TestWallpaper.DUSK) = TileMetric.OfTiles.map {
            Shown(it.name, WidgetKind.TILE, if (it == TileMetric.PRECIPITATION) rain else c, w, h, look, paper, listOf(it))
        }
        sheet("tile-1x1", listOf(row(78f, 88f).take(5), row(78f, 88f).drop(5)))
        sheet("tile-2x1", row(166f, 88f).chunked(3))
        sheet("tile-2x2", row(166f, 176f).chunked(5))
        sheet("tile-4x1", row(350f, 88f).chunked(2))
        sheet("tile-4x2", row(350f, 176f).chunked(2))
    }

    /** How far one sees, from fog to a clear view, and the other cards that are pictures. */
    @Test
    fun views() {
        val hours = listOf(InventedWeather.clear, InventedWeather.dusk, InventedWeather.night, InventedWeather.cloudy)
        fun seen(snapshot: com.sparkweather.core.model.WeatherSnapshot, km: Float) = content(snapshot.copy(current = snapshot.current.copy(visibilityKm = km)))
        sheet("view-km", listOf(0.4f, 2f, 6f, 16f, 40f).map { km -> hours.map { Shown("$km km", WidgetKind.TILE, seen(it, km), 166f, 176f, items = listOf(TileMetric.VISIBILITY)) } })
        sheet("view-wide", hours.zip(listOf(16f, 40f, 24f, 3f)).chunked(2).map { row -> row.map { (it, km) -> Shown("$km km", WidgetKind.TILE, seen(it, km), 350f, 176f, items = listOf(TileMetric.VISIBILITY)) } })
        sheet("view-sun", listOf(166f to 176f, 350f to 176f, 350f to 88f).map { (w, h) -> hours.take(3).map { Shown("", WidgetKind.TILE, content(it), w, h, items = listOf(TileMetric.SUN)) } })
    }

    /** The row of the sun: how wide it may be, how long its texts may get, and all pixel sizes. */
    @Test
    fun sunRows() {
        val hours = listOf(InventedWeather.clear, InventedWeather.dusk, InventedWeather.night)
        fun row(w: Float, h: Float, look: WidgetLook = WidgetLook(), make: (com.sparkweather.core.model.WeatherSnapshot) -> WidgetSubject = { content(it) }) =
            hours.map { Shown("${w.toInt()} x ${h.toInt()}", WidgetKind.TILE, make(it), w, h, look, items = listOf(TileMetric.SUN)) }
        sheet("sun-rows", listOf(row(258f, 88f), row(350f, 88f), row(440f, 88f), row(350f, 72f)))
        sheet("sun-pixels", listOf(2f, 5f, 8f).map { row(350f, 88f, WidgetLook(pixelSizePx = it)) } + listOf(row(350f, 88f, WidgetLook(WidgetMaterial.GLASS))))
        // A sunrise with four figures, and the longest names
        val reykjavik = com.sparkweather.core.model.SavedLocation("reykjavik", "Reykjavik", "", "Iceland", 64.15, -21.94, "Atlantic/Reykjavik")
        val winter = listOf(5, 12, 20).map { InventedWeather.snapshot(reykjavik, java.time.LocalDateTime.of(2026, 12, 18, it, 30), 1, listOf(2)) }
        listOf("de" to java.util.Locale.GERMAN, "values" to java.util.Locale.US, "ru" to java.util.Locale.forLanguageTag("ru")).forEach { (tag, locale) ->
            val strings = com.sparkweather.app.TestAppStrings.forFolder(if (tag == "values") tag else "values-$tag", locale)
            val rows = listOf(350f, 258f).map { w -> (hours + winter).map { Shown("$tag ${w.toInt()}", WidgetKind.TILE, content(it, strings, is24Hour = tag != "values"), w, 88f, items = listOf(TileMetric.SUN)) } }
            WidgetSheets.sheet(File(out, "sun-texts-$tag.png"), rows, 2f) { WidgetSheets.draw(it, 2f, 5f, com.sparkweather.app.detail.UnitFormat(strings), false) }
        }
    }

    /** The longest words of the translations, and those without spaces. */
    @Test
    fun languages() {
        val rows = com.sparkweather.app.TestAppStrings.resDir().listFiles { f -> f.name.startsWith("values-") && File(f, "strings.xml").isFile }!!.sorted().map { folder ->
            val tag = folder.name.removePrefix("values-").removePrefix("b+").replace("+", "-").replace("-r", "-")
            val strings = com.sparkweather.app.TestAppStrings.forFolder(folder.name, java.util.Locale.forLanguageTag(tag))
            fun shown(kind: WidgetKind, snapshot: com.sparkweather.core.model.WeatherSnapshot, w: Float, h: Float, vararg items: TileMetric) =
                Shown("$tag|${folder.name}", kind, content(snapshot, strings, is24Hour = true), w, h, items = items.toList().ifEmpty { TileMetric.Usual })
            listOf(
                shown(WidgetKind.FORECAST, InventedWeather.rain, 330f, 160f), shown(WidgetKind.WAVES, InventedWeather.snow, 160f, 160f),
                shown(WidgetKind.MOON, InventedWeather.night, 160f, 160f), shown(WidgetKind.DETAILS, InventedWeather.clear, 160f, 160f),
                shown(WidgetKind.TILE, InventedWeather.clear, 160f, 160f, TileMetric.PRESSURE), shown(WidgetKind.TILE, InventedWeather.clear, 160f, 74f, TileMetric.VISIBILITY),
                shown(WidgetKind.TILE, InventedWeather.clear, 160f, 74f, TileMetric.FEELS_LIKE), shown(WidgetKind.DAILY, InventedWeather.clear, 160f, 160f)
            )
        }
        rows.chunked(6).forEachIndexed { i, some ->
            WidgetSheets.sheet(File(out, "languages-$i.png"), some, 2f) {
                val (tag, folder) = it.label.split('|')
                val strings = com.sparkweather.app.TestAppStrings.forFolder(folder, java.util.Locale.forLanguageTag(tag))
                WidgetSheets.draw(it, 2f, 5f, com.sparkweather.app.detail.UnitFormat(strings), false)
            }
        }
    }

    @Test
    fun details() {
        val w = weathers.map { (name, snapshot) -> name to content(snapshot) }
        val all = listOf(TileMetric.PRECIPITATION, TileMetric.WIND, TileMetric.WAVES, TileMetric.UV, TileMetric.SUN, TileMetric.MOON, TileMetric.PRESSURE, TileMetric.HUMIDITY)
        sheet("details", listOf(
            w.take(4).map { (n, c) -> Shown(n, WidgetKind.DETAILS, c, 166f, 176f) },
            listOf(1, 4).map { Shown(w[it].first, WidgetKind.DETAILS, w[it].second, 350f, 176f, items = all) },
            listOf(Shown("window", WidgetKind.DETAILS, w[2].second, 350f, 176f, items = emptyList()), Shown("window", WidgetKind.DETAILS, w[1].second, 166f, 176f, items = emptyList()), Shown("window", WidgetKind.DETAILS, w[3].second, 166f, 176f, items = emptyList())),
            listOf(Shown("row", WidgetKind.DETAILS, w[0].second, 350f, 88f, items = all), Shown("row", WidgetKind.DETAILS, w[1].second, 166f, 88f, items = all)),
            listOf(Shown("tall", WidgetKind.DETAILS, w[0].second, 166f, 280f, items = all), Shown("tall wide", WidgetKind.DETAILS, w[1].second, 350f, 280f, items = all))
        ))
    }

    @Test
    fun moonAndWaves() {
        val w = weathers.map { (name, snapshot) -> name to content(snapshot) }
        fun sizes(kind: WidgetKind, i: Int) = listOf(
            listOf(78f to 88f, 166f to 88f, 166f to 176f).map { Shown(w[i].first, kind, w[i].second, it.first, it.second) },
            listOf(350f to 88f, 350f to 176f).map { Shown(w[i].first, kind, w[i].second, it.first, it.second) }
        )
        sheet("moon", sizes(WidgetKind.MOON, 0) + sizes(WidgetKind.MOON, 4) + listOf(listOf(Shown("tall", WidgetKind.MOON, w[0].second, 350f, 376f), Shown("tall", WidgetKind.MOON, w[0].second, 166f, 280f))))
        sheet("waves", sizes(WidgetKind.WAVES, 0) + sizes(WidgetKind.WAVES, 1) + sizes(WidgetKind.WAVES, 2))
    }

    private val one = listOf(TileMetric.UV)

    private fun mix(look: WidgetLook, paper: TestWallpaper, snapshots: List<com.sparkweather.core.model.WeatherSnapshot>) = snapshots.map(::content).let { (a, b, c) ->
        listOf(
            Shown("$paper", WidgetKind.FORECAST, a, 166f, 176f, look, paper),
            Shown("", WidgetKind.FORECAST, b, 350f, 176f, look, paper),
            Shown("", WidgetKind.TILE, a, 78f, 88f, look, paper, one),
            Shown("", WidgetKind.TILE, c, 166f, 88f, look, paper, listOf(TileMetric.WIND)),
            Shown("", WidgetKind.MOON, c, 166f, 176f, look, paper),
            Shown("", WidgetKind.WAVES, a, 166f, 176f, look, paper),
            Shown("", WidgetKind.DETAILS, c, 166f, 176f, look, paper)
        )
    }

    @Test
    fun glass() {
        val some = listOf(InventedWeather.clear, InventedWeather.rain, InventedWeather.night)
        sheet("glass-clear", TestWallpaper.entries.map { mix(WidgetLook(WidgetMaterial.GLASS, 0f), it, some) })
        sheet("glass-usual", TestWallpaper.entries.map { mix(WidgetLook(WidgetMaterial.GLASS), it, some) })
        sheet("glass-half", TestWallpaper.entries.map { mix(WidgetLook(WidgetMaterial.GLASS, 0.5f), it, some) })
        sheet("glass-frosted", listOf(TestWallpaper.BRIGHT, TestWallpaper.BUSY).map { mix(WidgetLook(WidgetMaterial.GLASS, 1f), it, some) })
        sheet("glass-tinted", TestWallpaper.entries.map { mix(WidgetLook(WidgetMaterial.TINTED, 0.4f), it, some) })
    }

    @Test
    fun pixelSizes() {
        val some = listOf(InventedWeather.dusk, InventedWeather.snow, InventedWeather.night)
        listOf(2f, 5f, 8f).forEach { size -> sheet("pixels-${size.toInt()}", listOf(mix(WidgetLook(pixelSizePx = size), TestWallpaper.HILLS, some))) }
    }

    @Test
    fun hardCases() {
        val far = InventedWeather.rio.copy(name = "San Fernando del Valle de Catamarca")
        val hot = content(InventedWeather.clear.copy(location = far, current = InventedWeather.clear.current.copy(tempC = 41, highC = 45, lowC = 38)))
        val units = com.sparkweather.app.detail.UnitFormat(com.sparkweather.app.TestAppStrings.english(), useFahrenheit = true)
        val old = content(InventedWeather.rain, note = "Location off")
        fun row(c: WidgetSubject) = listOf(
            Shown("", WidgetKind.FORECAST, c, 146f, 146f), Shown("", WidgetKind.FORECAST, c, 330f, 156f), Shown("", WidgetKind.DETAILS, c, 146f, 146f),
            Shown("", WidgetKind.WAVES, c, 146f, 146f), Shown("", WidgetKind.FORECAST, c, 146f, 72f), Shown("", WidgetKind.DAILY, c, 146f, 146f)
        )
        listOf(2f, 2.625f, 3f, 3.5f).forEach { density ->
            listOf(false, true).forEach { easy ->
                WidgetSheets.sheet(File(out, "hard-$density${if (easy) "-easy" else ""}.png"), listOf(row(hot), row(old)), density) { WidgetSheets.draw(it, density, 5f, units, easy) }
            }
        }
    }

    /** What the launcher's picker shows, for `res/drawable-nodpi`. */
    @Test
    fun picker() {
        fun save(name: String, kind: WidgetKind, content: WidgetSubject, w: Float, h: Float, items: List<TileMetric> = TileMetric.Usual) =
            javax.imageio.ImageIO.write(WidgetSheets.draw(Shown(name, kind, content, w, h, items = items), density = 3f), "png", File(out, "widget_preview_$name.png"))
        val clear = content(InventedWeather.clear)
        save("daily", WidgetKind.DAILY, clear, 165f, 180f)
        save("details", WidgetKind.DETAILS, content(InventedWeather.night), 165f, 180f)
        save("tile", WidgetKind.TILE, clear, 78f, 88f, listOf(TileMetric.UV))
        val moon = InventedWeather.clear.location.let { WidgetSubject.Moon(it, java.time.ZoneId.of(it.timezoneId), InventedWeather.clear.fetchedAtEpochMs + GIBBOUS_AFTER_MS, is24Hour = false) }
        save("moon", WidgetKind.MOON, moon, 165f, 180f)
        save("waves", WidgetKind.WAVES, content(InventedWeather.sea(InventedWeather.clear, 1.4f)), 330f, 180f)
    }

    private val GIBBOUS_AFTER_MS = 6 * 86_400_000L

    private val seaHours = listOf("day" to InventedWeather.clear, "sunset" to InventedWeather.dusk, "night" to InventedWeather.night)
    private val seaSizes = listOf("1x1" to (78f to 88f), "2x1" to (166f to 88f), "2x2" to (166f to 176f), "4x1" to (350f to 88f), "4x2" to (350f to 176f))

    @Test
    fun sea() {
        for (size in listOf(2f, 5f, 8f)) {
            fun shown(hour: Pair<String, com.sparkweather.core.model.WeatherSnapshot>, metres: Float, name: String): Shown {
                val (w, h) = seaSizes.first { it.first == name }.second
                return Shown("${hour.first}, $metres m, $name", WidgetKind.WAVES, content(InventedWeather.sea(hour.second, metres)), w, h, WidgetLook(pixelSizePx = size))
            }
            sheet("sea-4x2-${size.toInt()}", seaHours.map { hour -> listOf(0.2f, 1f, 4f).map { shown(hour, it, "4x2") } })
            sheet("sea-small-${size.toInt()}", seaHours.map { hour -> listOf(0.2f, 1f, 4f).flatMap { m -> listOf("1x1", "2x1", "2x2").map { shown(hour, m, it) } } })
        }
        sheet("sea-other", listOf(InventedWeather.rain, InventedWeather.cloudy, InventedWeather.storm).map { snapshot ->
            listOf(0.6f, 2f).map { Shown("$it m", WidgetKind.WAVES, content(InventedWeather.sea(snapshot, it)), 350f, 176f) } +
                Shown("tall", WidgetKind.WAVES, content(InventedWeather.sea(snapshot, 2f)), 166f, 280f)
        })
        val glass = TestWallpaper.entries.map { paper ->
            listOf(WidgetMaterial.GLASS, WidgetMaterial.TINTED).map {
                Shown("$paper $it", WidgetKind.WAVES, content(InventedWeather.sea(InventedWeather.clear, 2f)), 350f, 176f, WidgetLook(it, 0.2f), paper)
            }
        }
        sheet("sea-glass", glass)
    }

    /** The moving widget as the launcher puts it together, picture by picture. SEA_FILM is like "sunset 4 4x2 5 SKY;day 1 2x2 2 GLASS". */
    @Test
    fun seaFilm() {
        val wishes = System.getenv("SEA_FILM") ?: return
        wishes.split(";").parallelStream().forEach { wish ->
            val (hour, metres, size, pixels, material) = wish.split(" ")
            val (w, h) = seaSizes.first { it.first == size }.second
            val weather = if (hour == "rain") InventedWeather.rain else seaHours.first { it.first == hour }.second
            val shown = Shown("", WidgetKind.WAVES, content(InventedWeather.sea(weather, metres.toFloat())), w, h, WidgetLook(WidgetMaterial.valueOf(material), 0.2f, pixels.toFloat()))
            val sizes = WidgetSheets.film(shown, File(out, "film/$hour-$metres-$size-$pixels-$material"))
            println("FILM $wish: ${sizes.size} pictures, ${sizes.sum() / 1024} KB, largest ${sizes.max() / 1024} KB")
        }
    }
}
