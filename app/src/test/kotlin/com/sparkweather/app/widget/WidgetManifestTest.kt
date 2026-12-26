package com.sparkweather.app.widget

import com.sparkweather.app.TestAppStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Android knows a placed widget only by what the manifest says about it. */
class WidgetManifestTest {
    private fun xml(file: File): Element {
        assertTrue("Missing ${file.path}", file.isFile)
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
    }

    private fun Element.all(tag: String) = getElementsByTagName(tag).let { list -> List(list.length) { list.item(it) as Element } }

    private fun Element.of(name: String): String = getAttribute("android:$name")

    private val manifest = xml(File(TestAppStrings.resDir(), "../AndroidManifest.xml"))
    private val receivers = manifest.all("receiver").filter { receiver -> receiver.all("meta-data").any { it.of("name") == "android.appwidget.provider" } }

    private fun info(receiver: Element) =
        xml(File(TestAppStrings.resDir(), receiver.all("meta-data").single().of("resource").removePrefix("@") + ".xml"))

    private fun Element.dp(name: String) = of(name).removeSuffix("dp").toInt()

    /** Changing any of this takes widgets off the home screens of whoever has them since version 1.2. */
    @Test
    fun theWidgetsOfVersion12AreStillThere() {
        val names = listOf(".widget.SmallWidgetProvider", ".widget.MediumWidgetProvider", ".widget.LargeWidgetProvider")
        val first = receivers.take(3)
        assertEquals("the same names in the same place", names, first.map { it.of("name") })
        first.forEach { receiver ->
            assertEquals("false", receiver.of("exported"))
            assertEquals("no switch may turn it off", "", receiver.of("enabled"))
            val info = info(receiver)
            assertEquals("com.sparkweather.app.widget.WidgetConfigActivity", info.of("configure"))
            assertEquals("@layout/widget_frame", info.of("initialLayout"))
            assertTrue(info.dp("minResizeWidth") <= 110 && info.dp("minResizeHeight") <= 110)
        }
        val sizes = first.map { receiver -> info(receiver).let { it.dp("minWidth") to it.dp("minHeight") } }
        assertEquals(listOf(110 to 110, 250 to 110, 250 to 250), sizes)
        val setup = manifest.all("activity").single { it.of("name") == ".widget.WidgetConfigActivity" }
        assertEquals("true", setup.of("exported"))
    }

    @Test
    fun everyWidgetIsKnownToTheAppAndCanBeChangedLater() {
        assertEquals(receivers.map { "com.sparkweather.app" + it.of("name") }, Widgets.providers.map { it.first.name })
        receivers.forEach { receiver ->
            val info = info(receiver)
            assertEquals("false", receiver.of("exported"))
            assertEquals("reconfigurable", info.of("widgetFeatures"))
            assertEquals("home_screen", info.of("widgetCategory"))
            assertEquals("as rarely as in 1.2", "1800000", info.of("updatePeriodMillis"))
            assertTrue(File(TestAppStrings.resDir(), "drawable-nodpi/" + info.of("previewImage").removePrefix("@drawable/") + ".png").isFile)
        }
    }

    @Test
    fun theLauncherShowsTheFilmAtTheSpeedItWasMadeFor() {
        val values = xml(File(TestAppStrings.resDir(), "values/integers.xml")).all("integer")
        assertEquals(SeaWindow.FRAME_MS.toString(), values.single { it.getAttribute("name") == "widget_film_frame_ms" }.textContent)
        assertEquals(SeaWindow.LOOP_S, SeaWindow.FRAMES * SeaWindow.FRAME_MS / 1000f)
    }
}
