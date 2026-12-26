package com.sparkweather.app

import org.w3c.dom.Element
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Pure-JVM [AppStrings] backed directly by `app/src/main/res/values/strings.xml` (and localized
 * resource folders) and `R.string` / `R.plurals` field IDs. Lets unit tests exercise real English
 * and translated string resources without Robolectric or new dependencies.
 */
internal class TestAppStrings private constructor(
    override val locale: Locale,
    private val strings: Map<String, String>,
    private val plurals: Map<String, Map<String, String>>
) : AppStrings {

    override fun get(id: Int): String {
        val name = stringNames[id] ?: error("Unknown string resource id: $id")
        return strings[name] ?: error("Missing string '$name' for locale ${locale.toLanguageTag()}")
    }

    override fun get(id: Int, vararg args: Any): String {
        val template = get(id)
        return String.format(locale, template, *args).withSingleStop()
    }

    override fun plural(id: Int, quantity: Int, vararg args: Any): String {
        val name = pluralNames[id] ?: error("Unknown plurals resource id: $id")
        val forms = plurals[name] ?: error("Missing plurals '$name' for locale ${locale.toLanguageTag()}")
        val category = pluralCategory(locale.language, quantity)
        val template = forms[category] ?: forms["other"]
            ?: error("Missing plural form '$category' (and 'other') in '$name' for ${locale.toLanguageTag()}")
        return String.format(locale, template, *args).withSingleStop()
    }

    companion object {
        private val stringNames: Map<Int, String> by lazy {
            R.string::class.java.fields.associate { it.getInt(null) to it.name }
        }

        private val pluralNames: Map<Int, String> by lazy {
            R.plurals::class.java.fields.associate { it.getInt(null) to it.name }
        }

        private val cache = HashMap<String, TestAppStrings>()

        fun english(): TestAppStrings = forFolder("values", Locale.US)

        fun ukrainian(): TestAppStrings = forFolder("values-uk", Locale.forLanguageTag("uk"))

        fun forFolder(folder: String, locale: Locale): TestAppStrings = cache.getOrPut(folder) {
            val file = resFile("$folder/strings.xml")
            val parsed = parseStringsXml(file)
            TestAppStrings(locale, parsed.strings, parsed.plurals)
        }

        fun resDir(): File {
            val candidates = listOf(
                File("src/main/res"),
                File("app/src/main/res")
            )
            return candidates.firstOrNull { it.isDirectory }
                ?: error("Could not locate app/src/main/res from ${File(".").absolutePath}")
        }

        private fun resFile(relativePath: String): File = File(resDir(), relativePath)

        internal class ParsedResources(
            val strings: Map<String, String>,
            val plurals: Map<String, Map<String, String>>,
            val unformattedStrings: Set<String> = emptySet()
        )

        internal fun parseStringsXml(file: File): ParsedResources {
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            doc.documentElement.normalize()
            val strings = LinkedHashMap<String, String>()
            val unformatted = HashSet<String>()
            val plurals = LinkedHashMap<String, Map<String, String>>()

            val stringNodes = doc.getElementsByTagName("string")
            for (i in 0 until stringNodes.length) {
                val el = stringNodes.item(i) as Element
                val name = el.getAttribute("name")
                strings[name] = unescapeAndroidString(el.textContent)
                if (el.getAttribute("formatted") == "false") unformatted += name
            }

            val pluralNodes = doc.getElementsByTagName("plurals")
            for (i in 0 until pluralNodes.length) {
                val el = pluralNodes.item(i) as Element
                val items = LinkedHashMap<String, String>()
                val itemNodes = el.getElementsByTagName("item")
                for (j in 0 until itemNodes.length) {
                    val item = itemNodes.item(j) as Element
                    items[item.getAttribute("quantity")] = unescapeAndroidString(item.textContent)
                }
                plurals[el.getAttribute("name")] = items
            }
            return ParsedResources(strings, plurals, unformatted)
        }

        private fun unescapeAndroidString(raw: String): String =
            // Android drops the bare spaces around a text; only \\u0020 stays
            raw.trim()
                .replace(Regex("""\\u([0-9A-Fa-f]{4})""")) { it.groupValues[1].toInt(16).toChar().toString() }
                .replace("\\'", "'")
                .replace("\\\"", "\"")
                .replace("\\n", "\n")

        /** CLDR cardinal plural rules for integer quantities. */
        internal fun pluralCategory(language: String, n: Int): String {
            val v = kotlin.math.abs(n)
            val mod10 = v % 10
            val mod100 = v % 100
            return when (language) {
                "uk" -> when {
                    mod10 == 1 && mod100 != 11 -> "one"
                    mod10 in 2..4 && mod100 !in 12..14 -> "few"
                    mod10 == 0 || mod10 in 5..9 || mod100 in 11..14 -> "many"
                    else -> "other"
                }
                else -> if (v == 1) "one" else "other"
            }
        }
    }
}
