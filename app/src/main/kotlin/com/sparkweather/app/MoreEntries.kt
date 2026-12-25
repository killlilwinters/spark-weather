package com.sparkweather.app

import com.sparkweather.app.detail.MenuItem

/** What the city list's "..." menu offers, from top to bottom. */
internal enum class MoreEntry(val item: MenuItem) {
    EDIT(MenuItem("Edit List", icon = "pencil")),
    CELSIUS(MenuItem("Celsius", glyph = "°C", dividerBefore = true)),
    FAHRENHEIT(MenuItem("Fahrenheit", glyph = "°F")),
    UNITS(MenuItem("Units", icon = "units", dividerBefore = true)),
    SETTINGS(MenuItem("Settings", icon = "settings")),
    LAB(MenuItem("Display Lab", icon = "sliders", dividerBefore = true)),
    ISSUE(MenuItem("Report an Issue", icon = "issue", dividerBefore = true))
}

/** Release builds have no Display Lab: it is a tool for development. */
internal fun moreEntries(hasLab: Boolean): List<MoreEntry> = MoreEntry.entries.filter { hasLab || it != MoreEntry.LAB }
