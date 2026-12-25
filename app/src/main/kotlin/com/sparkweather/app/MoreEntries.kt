package com.sparkweather.app

import androidx.annotation.StringRes
import com.sparkweather.app.detail.MenuItem

/** What the city list's "..." menu offers, from top to bottom. */
internal enum class MoreEntry(
    @get:StringRes val labelRes: Int? = null,
    val rawLabel: String? = null,
    val icon: String? = null,
    val glyph: String? = null,
    val dividerBefore: Boolean = false
) {
    EDIT(labelRes = R.string.menu_edit_list, icon = "pencil"),
    CELSIUS(labelRes = R.string.menu_celsius, glyph = "°C", dividerBefore = true),
    FAHRENHEIT(labelRes = R.string.menu_fahrenheit, glyph = "°F"),
    UNITS(labelRes = R.string.menu_units, icon = "units", dividerBefore = true),
    SETTINGS(labelRes = R.string.menu_settings, icon = "settings"),
    // Display Lab is a developer tool and intentionally stays in English
    LAB(rawLabel = "Display Lab", icon = "sliders", dividerBefore = true),
    ISSUE(labelRes = R.string.menu_report_issue, icon = "issue", dividerBefore = true);

    fun toMenuItem(strings: AppStrings): MenuItem = MenuItem(
        label = labelRes?.let(strings::get) ?: rawLabel.orEmpty(),
        icon = icon,
        glyph = glyph,
        dividerBefore = dividerBefore
    )
}

/** Release builds have no Display Lab: it is a tool for development. */
internal fun moreEntries(hasLab: Boolean): List<MoreEntry> = MoreEntry.entries.filter { hasLab || it != MoreEntry.LAB }
