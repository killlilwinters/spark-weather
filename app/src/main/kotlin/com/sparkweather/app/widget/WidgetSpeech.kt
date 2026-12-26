package com.sparkweather.app.widget

import com.sparkweather.app.R
import com.sparkweather.app.detail.NO_VALUE
import com.sparkweather.app.detail.UnitFormat

/** What a screen reader says for a widget in one of the new looks. For the drawing of 1.2 see [describeWidget]. */
internal fun describeWidget(kind: WidgetKind, subject: WidgetSubject, items: List<TileMetric>, units: UnitFormat): String {
    val strings = units.strings
    fun value(name: String, value: String) =
        strings.get(R.string.widget_cd_value, name, if (value == NO_VALUE) strings.get(R.string.unknown) else value)

    /** Sentences in the order of the language, each with its own full stop. */
    fun join(sentences: List<String?>) = sentences.filterNotNull().filter { it.isNotBlank() }
        .map { if (it.last() in SENTENCE_ENDS) it else "$it." }
        .reduceOrNull { said, next -> strings.get(R.string.sentence_after_sentence, said, next) }.orEmpty()

    return when (subject) {
        is WidgetSubject.Message -> join(listOf(subject.title, subject.detail))
        is WidgetSubject.Moon -> MoonReading.at(subject.place, subject.zone, subject.nowMs, subject.is24Hour, strings).let { moon ->
            join(listOf(moon.name, value(strings.get(R.string.moon_row_illumination), moon.illumination), moon.nextEvent))
        }
        is WidgetSubject.Weather -> {
            val reading = subject.reading
            val tiles = TileReader(reading, units, subject.nowMs, subject.is24Hour, subject.normals)
            fun said(tile: TileContent) = value(tile.name, tile.short)
            when (kind) {
                WidgetKind.TILE -> tiles.read(items.first()).let { join(listOf(subject.city, said(it), it.second, it.note, subject.note, reading.updatedLabel)) }
                WidgetKind.WAVES -> {
                    val waves = WaveReading.of(reading.shown.waves, subject.nowMs / 1000)
                    if (waves == null) join(listOf(subject.city, strings.get(R.string.waves_empty)))
                    else join(listOf(subject.city, strings.get(R.string.widget_cd_waves, units.waveHeight(waves.nowM)), units.waveRange(waves.low, waves.high)))
                }
                else -> {
                    val lines = if (kind == WidgetKind.DETAILS) items.filter(tiles::has).map { said(tiles.read(it)) } else emptyList()
                    join(listOf(describeWidget(subject.asBefore(), units)) + lines)
                }
            }
        }
        }
}

/** The same weather in the shape of 1.2, which has the sentences for it. */
private fun WidgetSubject.Weather.asBefore() = WidgetContent.Weather(
    city = city,
    forecast = WidgetForecast(
        tempC = reading.tempC,
        conditionLabel = reading.fall ?: reading.conditionLabel,
        icon = reading.icon,
        highC = reading.highC,
        lowC = reading.lowC,
        sky = reading.shown.current.condition,
        isDaylight = reading.shown.current.isDay,
        hours = reading.plainHours.map { HourSlot(it.label, it.tempC, it.icon) },
        days = reading.days,
        updatedLabel = reading.updatedLabel,
        waveHeightM = reading.waveHeightM
    ),
    note = note
)

/** Full stops of the languages that have a sign of their own. */
private const val SENTENCE_ENDS = ".!?…。！？"
