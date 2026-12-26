package com.sparkweather.app

import com.sparkweather.app.detail.ComparisonMetric
import com.sparkweather.app.detail.DetailSummaries
import com.sparkweather.app.detail.SECONDS_PER_HOUR
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.app.detail.UnitTextRules
import com.sparkweather.app.map.cardTimeLabel
import com.sparkweather.app.map.readingFor
import com.sparkweather.app.widget.widgetForecast
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.AstronomyInfo
import com.sparkweather.core.model.ClimateNormals
import com.sparkweather.core.model.DailyForecastItem
import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.DetailDay
import com.sparkweather.core.model.DistanceUnit
import com.sparkweather.core.model.HourPoint
import com.sparkweather.core.model.HourlyForecastItem
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.PrecipUnit
import com.sparkweather.core.model.PressureUnit
import com.sparkweather.core.model.SunEvent
import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherMapLayer
import com.sparkweather.core.model.WindUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Font
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.Month
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.Locale

class LocalizationResourcesTest {

    private val en = TestAppStrings.english()
    private val uk = TestAppStrings.ukrainian()

    @Test
    fun allTranslatedStringFilesMatchEnglishKeysPlaceholdersAndPlurals() {
        val resDir = TestAppStrings.resDir()
        val baseFile = File(resDir, "values/strings.xml")
        assertTrue("Missing base strings.xml at ${baseFile.absolutePath}", baseFile.isFile)
        val base = TestAppStrings.parseStringsXml(baseFile)

        // All user-visible strings belong in the single app/src/main/res/values/strings.xml file
        val extraDefaultStringFiles = File(resDir, "values")
            .listFiles { file -> file.extension == "xml" && file.name != "strings.xml" }
            .orEmpty()
            .filter { file ->
                val text = file.readText()
                text.contains("<string ") || text.contains("<plurals ")
            }
        assertEquals(
            "Default values/ must hold all strings in one strings.xml file",
            emptyList<String>(),
            extraDefaultStringFiles.map { it.name }
        )

        val translatedDirs = resDir.listFiles { dir ->
            dir.isDirectory && dir.name.startsWith("values-") && File(dir, "strings.xml").isFile
        }.orEmpty().sortedBy { it.name }
        assertTrue("Expected at least one translated values-*/strings.xml folder", translatedDirs.isNotEmpty())

        val placeholderRegex = Regex("%(?:(\\d+)\\$)?[-#+0,(]*\\d*(?:\\.\\d+)?[sdfxegcbht]")

        fun placeholdersOf(template: String, isFormatted: Boolean = true): List<String> {
            if (!isFormatted) return emptyList()
            val withoutEscapedPercent = template.replace("%%", "")
            return placeholderRegex.findAll(withoutEscapedPercent).map { it.value }.sorted().toList()
        }

        val errors = mutableListOf<String>()

        for (dir in translatedDirs) {
            val lang = dir.name.removePrefix("values-").removePrefix("b+").substringBefore('-').substringBefore('+')
            val translated = TestAppStrings.parseStringsXml(File(dir, "strings.xml"))

            val missingStrings = base.strings.keys - translated.strings.keys
            val extraStrings = translated.strings.keys - base.strings.keys
            if (missingStrings.isNotEmpty()) errors += "${dir.name}: missing <string> keys: $missingStrings"
            if (extraStrings.isNotEmpty()) errors += "${dir.name}: extra <string> keys: $extraStrings"

            for ((key, enValue) in base.strings) {
                val trValue = translated.strings[key] ?: continue
                if (trValue.isEmpty() && enValue.isNotEmpty()) {
                    errors += "${dir.name}: empty translation for '$key'"
                }
                val enPlaceholders = placeholdersOf(enValue, key !in base.unformattedStrings)
                val trPlaceholders = placeholdersOf(trValue, key !in translated.unformattedStrings)
                if (enPlaceholders != trPlaceholders) {
                    errors += "${dir.name}: placeholder mismatch in '$key': expected $enPlaceholders, got $trPlaceholders"
                }
            }

            val missingPlurals = base.plurals.keys - translated.plurals.keys
            val extraPlurals = translated.plurals.keys - base.plurals.keys
            if (missingPlurals.isNotEmpty()) errors += "${dir.name}: missing <plurals> keys: $missingPlurals"
            if (extraPlurals.isNotEmpty()) errors += "${dir.name}: extra <plurals> keys: $extraPlurals"

            val requiredQuantities = requiredPluralQuantities(lang)
            for ((key, enForms) in base.plurals) {
                val trForms = translated.plurals[key] ?: continue
                val missingForms = requiredQuantities - trForms.keys
                if (missingForms.isNotEmpty()) {
                    errors += "${dir.name}: plural '$key' missing quantities $missingForms"
                }
                val enPlaceholders = placeholdersOf(enForms.getValue("other"))
                for ((qty, value) in trForms) {
                    if (value.isBlank()) errors += "${dir.name}: plural '$key'[$qty] is blank"
                    val trPlaceholders = placeholdersOf(value)
                    if (enPlaceholders != trPlaceholders) {
                        errors += "${dir.name}: placeholder mismatch in plural '$key'[$qty]: expected $enPlaceholders, got $trPlaceholders"
                    }
                }
            }
        }

        assertEquals("Localization resource mismatches:\n${errors.joinToString("\n")}", emptyList<String>(), errors)
    }

    /** What it lacks would come from the phone's smooth font. */
    @Test
    fun thePixelFontHasEveryLetterOfTheTexts() {
        val resDir = TestAppStrings.resDir()
        val font = Font.createFont(
            Font.TRUETYPE_FONT,
            File(resDir, "../../../../core/designsystem/src/main/res/font/dotgothic16_regular.ttf")
        )
        val missing = resDir.listFiles { dir -> File(dir, "strings.xml").isFile }.orEmpty().sorted().mapNotNull { dir ->
            val file = TestAppStrings.parseStringsXml(File(dir, "strings.xml"))
            val text = (file.strings.values + file.plurals.values.flatMap { it.values }).joinToString("")
            val letters = (text + text.uppercase()).toSet().filterNot { it.isWhitespace() || font.canDisplay(it) }
            if (letters.isEmpty()) null else "${dir.name}: ${letters.joinToString("")}"
        }
        assertEquals("Add them with tools/extend_dotgothic16.py", emptyList<String>(), missing)
    }

    @Test
    fun sentencesFollowEachOtherAsTheLanguageWants() {
        fun joined(folder: String) = TestAppStrings.parseStringsXml(File(TestAppStrings.resDir(), "$folder/strings.xml"))
            .strings.getValue("sentence_after_sentence")
        assertEquals("%1\$s %2\$s", joined("values"))
        assertEquals("%1\$s%2\$s", joined("values-ja"))
        assertEquals("%1\$s%2\$s", joined("values-zh-rCN"))
    }

    /** Android drops them, which glued "Weather data by" to the name after it. */
    @Test
    fun spacesAroundATextAreEscaped() {
        val bareSpace = Regex(""">\s+[^<\s][^<]*</(?:string|item)>|[^<>\s]\s+</(?:string|item)>""")
        val offenders = TestAppStrings.resDir().walkTopDown()
            .filter { it.name == "strings.xml" }
            .flatMap { file -> bareSpace.findAll(file.readText()).map { "${file.parentFile?.name}: ${it.value}" } }
            .toList()
        assertEquals("Write a space at either end as \\u0020", emptyList<String>(), offenders)
        assertEquals("Погода: ", TestAppStrings.ukrainian().get(R.string.footer_credits_prefix))
    }

    @Test
    fun aUnitWithAFullStopDoesNotDoubleTheSentences() {
        assertEquals("Тиск 30,2 дюйм рт. ст.", "Тиск 30,2 дюйм рт. ст..".withSingleStop())
        assertEquals("Loading...", "Loading...".withSingleStop())
    }

    @Test
    fun noOtherModuleDefinesStringResources() {
        val repoRoot = repoRootDir()
        val otherResDirs = listOf(
            "core/model/src/main/res",
            "core/data/src/main/res",
            "core/designsystem/src/main/res",
            "core/shaders/src/main/res"
        )
        val offenders = mutableListOf<String>()
        for (rel in otherResDirs) {
            val dir = File(repoRoot, rel)
            if (!dir.isDirectory) continue
            dir.walkTopDown().filter { it.isFile && it.extension == "xml" }.forEach { file ->
                val content = file.readText()
                if (content.contains("<string ") || content.contains("<plurals ")) {
                    offenders += file.relativeTo(repoRoot).path
                }
            }
        }
        assertEquals("Only app/ may hold string resources", emptyList<String>(), offenders)
    }

    @Test
    fun appKotlinFilesDoNotPassLiteralEnglishToUiTextCalls() {
        val srcDir = appKotlinSrcDir()
        assertTrue("Missing app Kotlin sources at ${srcDir.absolutePath}", srcDir.isDirectory)

        // Matches UI calls or named UI text params right before an opening string quote.
        val uiCallPrefix = Regex(
            """(?:^|[^\w.])(?:Text|SectionTitle|TextSection|Footnote|BentoHeader|MetricCard|ValueRow|OptionRow|MenuItem|GroupLabel|SwitchRow|PixelSwitchRow|LabelledSlider|LoadFailed|StaleBanner|LoadingSkeleton|PillButton|ChartTitle|ChartFigure|SegmentedToggle|MoonSectionTitle|AboutCard|CompactValue|AverageRow|ComparisonBar|RangeRow|CustomAccessibilityAction|WidgetContent\.Message)\s*\(\s*$"""
        )
        val namedTextParamPrefix = Regex(
            """\b(?:text|title|subtitle|caption|footnote|contentDescription|stateDescription|onClickLabel|rawLabel)\s*=\s*$"""
        )
        val languageBranchRegex = Regex("""\blanguage\s*==\s*"uk"""")

        val violations = mutableListOf<String>()

        srcDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" && it.name != "DisplayLab.kt" }
            .sortedBy { it.path }
            .forEach { file ->
                val rel = file.relativeTo(srcDir).path
                val raw = stripComments(file.readText())

                if (languageBranchRegex.containsMatchIn(raw)) {
                    violations += "$rel: language-specific branch found (use string resources or locale APIs instead)"
                }

                // Allow the developer-only Display Lab menu entry label in MoreEntries.kt
                val isLabEntryFile = file.name == "MoreEntries.kt"

                for (lit in findStringLiterals(raw)) {
                    val before = raw.substring(maxOf(0, lit.start - 64), lit.start)
                    val kind = when {
                        uiCallPrefix.containsMatchIn(before) -> "UI call"
                        namedTextParamPrefix.containsMatchIn(before) -> "named UI param"
                        else -> continue
                    }
                    if (isLabEntryFile && lit.plainText == "Display Lab") continue
                    if (!containsHardcodedEnglish(lit.plainText)) continue
                    val line = raw.substring(0, lit.start).count { it == '\n' } + 1
                    violations += "$rel:$line ($kind): \"${lit.plainText}\""
                }
            }

        assertEquals(
            "Hardcoded English UI strings found (move to app/src/main/res/values/strings.xml):\n${violations.joinToString("\n")}",
            emptyList<String>(),
            violations
        )
    }

    @Test
    fun ukrainianPluralFormsCoverOneFewManyAndCompounds() {
        assertEquals("1 день", uk.plural(R.plurals.days_count, 1, 1))
        assertEquals("2 дні", uk.plural(R.plurals.days_count, 2, 2))
        assertEquals("4 дні", uk.plural(R.plurals.days_count, 4, 4))
        assertEquals("5 днів", uk.plural(R.plurals.days_count, 5, 5))
        assertEquals("11 днів", uk.plural(R.plurals.days_count, 11, 11))
        assertEquals("14 днів", uk.plural(R.plurals.days_count, 14, 14))
        assertEquals("21 день", uk.plural(R.plurals.days_count, 21, 21))
        assertEquals("22 дні", uk.plural(R.plurals.days_count, 22, 22))
        assertEquals("25 днів", uk.plural(R.plurals.days_count, 25, 25))

        assertEquals("1 день тому", uk.plural(R.plurals.days_ago, 1, 1))
        assertEquals("3 дні тому", uk.plural(R.plurals.days_ago, 3, 3))
        assertEquals("12 днів тому", uk.plural(R.plurals.days_ago, 12, 12))
        assertEquals("21 день тому", uk.plural(R.plurals.days_ago, 21, 21))

        assertEquals("Через 1 день", uk.plural(R.plurals.in_days, 1, 1))
        assertEquals("Через 2 дні", uk.plural(R.plurals.in_days, 2, 2))
        assertEquals("Через 5 днів", uk.plural(R.plurals.in_days, 5, 5))

        assertEquals("За 1 годину", uk.plural(R.plurals.map_card_in_hours, 1, 1))
        assertEquals("За 2 години", uk.plural(R.plurals.map_card_in_hours, 2, 2))
        assertEquals("За 5 годин", uk.plural(R.plurals.map_card_in_hours, 5, 5))
        assertEquals("За 11 годин", uk.plural(R.plurals.map_card_in_hours, 11, 11))

        assertEquals("1 градус", uk.plural(R.plurals.spoken_temp_degrees, 1, 1))
        assertEquals("2 градуси", uk.plural(R.plurals.spoken_temp_degrees, 2, 2))
        assertEquals("5 градусів", uk.plural(R.plurals.spoken_temp_degrees, 5, 5))
        assertEquals("мінус 3 градуси", spokenTemp("-3°", uk))
        assertEquals("мінус 11 градусів", spokenTemp("-11°", uk))
        assertEquals("21 градус", spokenTemp("21°", uk))
    }

    @Test
    fun dateFormsUseGenitiveInDatesAndNominativeStandalone() {
        val dec26 = LocalDate.of(2026, 12, 26)
        val dec2026 = YearMonth.of(2026, 12)
        val ukLocale = uk.locale
        val enLocale = en.locale

        // Ukrainian: genitive with day number ("26 грудня"), nominative standalone ("Грудень 2026")
        assertEquals("26 грудня", uk.dayAndMonth(dec26))
        assertEquals("Грудень 2026", uk.monthAndYear(dec2026))
        assertEquals("Гру", formatShortMonth(Month.DECEMBER, ukLocale))
        assertEquals("Субота, 26 грудня 2026", uk.fullDate(dec26))
        assertEquals("Сб, 26 груд.", uk.eventDate(dec26))
        assertEquals("Пн", formatShortWeekday(DayOfWeek.MONDAY, ukLocale))
        assertEquals("П", formatNarrowWeekday(DayOfWeek.MONDAY, ukLocale))
        assertEquals("Н", formatNarrowWeekday(DayOfWeek.SUNDAY, ukLocale))

        // English stays identical
        assertEquals("December 26", en.dayAndMonth(dec26))
        assertEquals("December 2026", en.monthAndYear(dec2026))
        assertEquals("Dec", formatShortMonth(Month.DECEMBER, enLocale))
        assertEquals("Saturday, December 26, 2026", en.fullDate(dec26))
        assertEquals("Sat, Dec 26", en.eventDate(dec26))
        assertEquals("Mon", formatShortWeekday(DayOfWeek.MONDAY, enLocale))
    }

    @Test
    fun ukrainianUnitsSummariesAndFormattersProduceNaturalOutput() {
        val units = UnitFormat(
            strings = uk,
            useFahrenheit = false,
            wind = WindUnit.KMH,
            precip = PrecipUnit.MM,
            pressure = PressureUnit.HPA,
            distance = DistanceUnit.KM
        )
        assertEquals("18 км/год", units.speed(5f))
        assertEquals("1\u2009015 гПа", units.pressureText(1015f))
        assertEquals("12 км", units.distanceText(12f))
        assertEquals("<1 мм", units.precipAmount(0.4f))
        assertEquals("0,20 дюйм", UnitFormat(uk, precip = PrecipUnit.INCH).precipAmount(5f))
        assertEquals("5 м/с", UnitFormat(uk, wind = WindUnit.MS).speed(5f))

        // UnitTextRules recognizes Ukrainian units cleanly
        val rules = UnitTextRules.from(uk)
        assertEquals("1015" to " гПа", rules.splitUnit("1015 гПа"))
        assertEquals("<1" to " мм", rules.splitUnit("<1 мм"))
        assertEquals("12" to " км", rules.splitUnit("12 км"))
        assertEquals("28 ДНІВ", rules.withSmallMeasure("28 днів").text)

        // Cards, headers, map, widgets and summaries in Ukrainian
        assertEquals("Хмарно", uk.displayCondition("Cloudy"))
        assertEquals("Відчувається: -3°", HeaderText.second(0, -3, uk.displayCondition("Cloudy"), useFahrenheit = false, strings = uk))
        assertEquals("Хмарно", HeaderText.second(0, -2, uk.displayCondition("Cloudy"), useFahrenheit = false, strings = uk))
        assertEquals("Низький рівень увесь день.", MetricNotes.uv(0.5f, 0.9f, uk))
        assertEquals("Пік сьогодні: 6", MetricNotes.uv(6.4f, 6f, uk))
        assertEquals("Завтра очікується <1\u00a0мм.", MetricNotes.precipitation(0.2f, units, uk))
        assertEquals("Завтра без опадів.", MetricNotes.precipitation(0f, units, uk))

        val day = LocalDate.of(2026, 12, 25)
        fun at(hour: Int, minute: Int = 0) =
            day.atTime(LocalTime.of(hour, minute)).toEpochSecond(ZoneOffset.UTC)
        val sunEvents = listOf(SunEvent(at(7, 33), true), SunEvent(at(15, 39), false))
        val astro = AstronomyInfo(
            solarElevationDeg = 5f, solarAzimuthDeg = 0f, sunriseTime = "07:33", sunsetTime = "15:39",
            sunriseEpochSec = 0, sunsetEpochSec = 0, nowEpochSec = 0, moonPhase = 0f, moonIlluminationPct = 0,
            moonPhaseName = "Waxing Gibbous", nextFullMoonDays = 3, moonriseTime = "", moonsetTime = "",
            nextMoonEventEpochSec = at(19, 15), nextMoonEventIsSet = false
        )
        assertEquals("Схід: 07:33", SunCard.of(astro, sunEvents, ZoneOffset.UTC, at(12), is24Hour = true, strings = uk).note)
        assertEquals("Схід: 19:15", moonEventText(astro, ZoneOffset.UTC, is24Hour = true, strings = uk))

        val fetchedMs = ZonedDateTime.of(2026, 12, 25, 16, 5, 0, 0, ZoneId.of("Europe/Kyiv")).toInstant().toEpochMilli()
        assertEquals(
            "Показано збережений прогноз (16:05).",
            savedNote(fetchedMs, fetchedMs + 7_200_000L, ZoneId.of("Europe/Kyiv"), is24Hour = true, strings = uk)
        )

        assertEquals("Зараз", cardTimeLabel(0f, uk))
        assertEquals("За 1 годину", cardTimeLabel(1f, uk))
        assertEquals("За 3 години", cardTimeLabel(3.2f, uk))

        val summaries = DetailSummaries(UnitFormat(uk), ZoneOffset.UTC, is24Hour = true, strings = uk)
        val hours = List(24) { h ->
            HourPoint(
                epochSec = day.atStartOfDay(ZoneOffset.UTC).toEpochSecond() + h * SECONDS_PER_HOUR,
                tempC = if (h == 14) 2f else -1f,
                feelsLikeC = -4f,
                icon = HourlyIconKind.CLOUDY,
                precipMm = 0f,
                windMs = 4f,
                gustMs = 9f,
                windDirDeg = 112f,
                uvIndex = if (h == 12) 1f else 0f,
                humidityPct = 90,
                dewPointC = -1f,
                visibilityKm = 24f,
                pressureHpa = 1019f,
                europeanAqi = 32
            )
        }
        val detailDay = DetailDay(date = "2026-12-25", dayOffset = 0, hours = hours, precipMm = 0f)
        assertTrue(summaries.temperature(detailDay, hours[1]).startsWith("Зараз -1°, хмарно."))
        assertEquals("Сьогодні буде сухо.", summaries.precipitation(detailDay, null, null, isToday = true))
        assertEquals("Сьогодні максимальний УФ-індекс вищий, ніж учора.", summaries.comparison(ComparisonMetric.UV, 5f, 2f, 1f))
        assertEquals(
            "Для 25 грудня норма температури становить від -14° до 3°, а середній максимум дорівнює -1°.",
            summaries.averageTemperature(
                ClimateNormals(
                    locationId = "kyiv", date = "2026-12-25", firstYear = 1970, lastYear = 2025,
                    avgHighC = -1f, avgLowC = -6f, normalLowC = -14f, normalHighC = 3f,
                    last30DaysMm = emptyList(), average30DaysMm = emptyList(), months = emptyList()
                ),
                todayHighC = null
            )
        )

        // Widget timeline in Ukrainian
        val kyivSnapshot = DefaultLocations
            .fallbackSnapshot(DefaultLocations.kyiv, WeatherCondition.CLEAR_DAY)
            .let { base ->
                base.copy(
                    fetchedAtEpochMs = fetchedMs,
                    current = base.current.copy(tempC = 3, conditionLabel = "Clear"),
                    hourly = List(24) { HourlyForecastItem("x", it, 0, "None", 1, 1, 0f, HourlyIconKind.SUN) },
                    daily = List(3) { DailyForecastItem("x", 0, 0, 0f, -it, 10 + it, 1, 1, HourlyIconKind.CLOUDY) }
                )
            }
        val wf = widgetForecast(kyivSnapshot, fetchedMs + 3 * 3_600_000L, -30f, ZoneId.of("Europe/Kyiv"), uk)
        assertEquals("Зараз", wf.hours.first().label)
        assertEquals("Сьогодні", wf.days.first().label)
        assertEquals("Ясно", wf.conditionLabel)
        assertEquals("Оновлено 16:05", wf.updatedLabel)

        // Map reading in Ukrainian
        val windReading = readingFor(
            WeatherMapLayer.WIND, null, kyivSnapshot.copy(isLive = true), 0f, fetchedMs / 1000.0,
            AppPreferences(windUnit = WindUnit.MS), uk
        )
        assertEquals("м/с", windReading.unit)
    }

    @Test
    fun englishTextBuildersRemainUnchanged() {
        val units = UnitFormat(en)
        val summaries = DetailSummaries(units, ZoneOffset.UTC, is24Hour = true, strings = en)
        val date = LocalDate.of(2026, 12, 25)
        val hours = List(24) { h ->
            HourPoint(
                epochSec = date.atStartOfDay(ZoneOffset.UTC).toEpochSecond() + h * SECONDS_PER_HOUR,
                tempC = if (h == 14) 2f else if (h == 4) -1f else 0f,
                feelsLikeC = if (h == 14) -1f else -4f,
                icon = HourlyIconKind.CLOUDY,
                precipMm = 0f,
                windMs = 4f + h % 2,
                gustMs = 9f,
                windDirDeg = 112f,
                uvIndex = if (h == 12) 1f else 0f,
                humidityPct = 90,
                dewPointC = -1f,
                visibilityKm = 24f,
                pressureHpa = 1024f - h * 0.5f,
                europeanAqi = 32
            )
        }
        val today = DetailDay(date = "2026-12-25", dayOffset = 0, hours = hours, precipMm = 0f)
        assertEquals(
            "0° now and cloudy. Wind is making it feel colder, about -4°. " +
                "Today's temperature range is from -1° to 2° and feels like -4° to -1°.",
            summaries.temperature(today, hours[1])
        )
        assertEquals(
            "Wind is currently 4 m/s from the east-southeast. Today, wind speeds are 4 to 5 m/s, with gusts up to 9 m/s.",
            summaries.wind(today, hours[0])
        )
        assertEquals("Today, the average humidity is 90%. The dew point is -1°.", summaries.humidity(today))
        assertEquals("Visibility today is greater than yesterday.", summaries.comparison(ComparisonMetric.VISIBILITY, 12f, 5f, 2f))
        assertEquals("Now", cardTimeLabel(0f, en))
        assertEquals("In 1 hour", cardTimeLabel(1f, en))
        assertEquals("In 3 hours", cardTimeLabel(3.5f, en))
        assertEquals("minus 3 degrees", spokenTemp("-3°", en))
        assertEquals("14 degrees", spokenTemp("14°", en))
    }

    private fun requiredPluralQuantities(language: String): Set<String> = when (language) {
        "uk", "ru", "pl", "be", "hr", "sr", "bs" -> setOf("one", "few", "many", "other")
        "cs", "sk" -> setOf("one", "few", "many", "other")
        "lt" -> setOf("one", "few", "many", "other")
        "lv" -> setOf("zero", "one", "other")
        "ja", "ko", "zh" -> setOf("other")
        "ar" -> setOf("zero", "one", "two", "few", "many", "other")
        else -> setOf("one", "other")
    }

    private fun containsHardcodedEnglish(literal: String): Boolean {
        val withoutInterpolations = literal
            .replace(Regex("""\$\{[^}]*}"""), "")
            .replace(Regex("""\$[A-Za-z_][A-Za-z0-9_]*"""), "")
            .trim()
        if (withoutInterpolations.isEmpty()) return false
        if (withoutInterpolations.startsWith("http://") || withoutInterpolations.startsWith("https://")) return false
        // Ignore single-word lowercase technical tokens (icon ids, animation labels) unless clearly prose
        if (withoutInterpolations.matches(Regex("""[a-z0-9_.-]+""")) && !withoutInterpolations.contains(' ')) {
            return false
        }
        return Regex("""[A-Za-z]{2,}""").containsMatchIn(withoutInterpolations)
    }

    private fun stripComments(source: String): String {
        val out = StringBuilder(source.length)
        var i = 0
        var inString = false
        var inTriple = false
        while (i < source.length) {
            if (!inString && !inTriple && i + 1 < source.length && source[i] == '/' && source[i + 1] == '/') {
                while (i < source.length && source[i] != '\n') i++
                continue
            }
            if (!inString && !inTriple && i + 1 < source.length && source[i] == '/' && source[i + 1] == '*') {
                i += 2
                while (i + 1 < source.length && !(source[i] == '*' && source[i + 1] == '/')) {
                    if (source[i] == '\n') out.append('\n')
                    i++
                }
                i += 2
                continue
            }
            if (!inString && i + 2 < source.length && source[i] == '"' && source[i + 1] == '"' && source[i + 2] == '"') {
                inTriple = !inTriple
                out.append("\"\"\"")
                i += 3
                continue
            }
            if (!inTriple && source[i] == '"' && (i == 0 || source[i - 1] != '\\')) {
                inString = !inString
            }
            out.append(source[i])
            i++
        }
        return out.toString()
    }

    private data class StringLiteral(val start: Int, val plainText: String)

    /** Extracts top-level double-quoted string literals, excluding `${...}` and `$ident` expressions. */
    private fun findStringLiterals(source: String): List<StringLiteral> {
        val result = mutableListOf<StringLiteral>()
        var i = 0
        while (i < source.length) {
            if (source[i] != '"') {
                i++
                continue
            }
            // Skip triple-quoted raw strings
            if (i + 2 < source.length && source[i + 1] == '"' && source[i + 2] == '"') {
                val end = source.indexOf("\"\"\"", i + 3)
                i = if (end < 0) source.length else end + 3
                continue
            }
            val start = i
            i++
            val plain = StringBuilder()
            while (i < source.length && source[i] != '"') {
                when {
                    source[i] == '\\' && i + 1 < source.length -> {
                        plain.append(source[i + 1])
                        i += 2
                    }
                    source[i] == '$' && i + 1 < source.length && source[i + 1] == '{' -> {
                        // Skip balanced `${ ... }` template expression (including nested strings)
                        i += 2
                        var depth = 1
                        while (i < source.length && depth > 0) {
                            when (source[i]) {
                                '{' -> depth++
                                '}' -> depth--
                                '"' -> {
                                    i++
                                    while (i < source.length && source[i] != '"') {
                                        i += if (source[i] == '\\') 2 else 1
                                    }
                                }
                            }
                            i++
                        }
                    }
                    source[i] == '$' && i + 1 < source.length && (source[i + 1].isLetter() || source[i + 1] == '_') -> {
                        i++
                        while (i < source.length && (source[i].isLetterOrDigit() || source[i] == '_')) i++
                    }
                    else -> {
                        plain.append(source[i])
                        i++
                    }
                }
            }
            if (i < source.length && source[i] == '"') i++
            result += StringLiteral(start, plain.toString())
        }
        return result
    }

    private fun appKotlinSrcDir(): File = File(TestAppStrings.resDir().absoluteFile.parentFile!!, "kotlin")

    private fun repoRootDir(): File =
        TestAppStrings.resDir().absoluteFile.parentFile!!.parentFile!!.parentFile!!.parentFile!!
}
