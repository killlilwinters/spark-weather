package com.sunsetweather.app

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** The phone's own choice between "3:39PM" and "15:39". */
@Composable
internal fun rememberIs24Hour(): Boolean {
    val context = LocalContext.current
    return remember(context, LocalConfiguration.current) { DateFormat.is24HourFormat(context) }
}

/** "3:39PM" or "15:39" */
internal fun clockLabel(epochSec: Long, zone: ZoneId, is24Hour: Boolean): String {
    val time = Instant.ofEpochSecond(epochSec).atZone(zone)
    return clockLabel(time.hour, time.minute, is24Hour)
}

/** The same from the stored "15:39"; "--:--" and other text stays as it is. */
internal fun clockLabel(stored: String, is24Hour: Boolean): String {
    val (hour, minute) = minutesOf(stored)?.let { it / 60 to it % 60 } ?: return stored
    return clockLabel(hour, minute, is24Hour)
}

/** Minutes since midnight of a stored "15:39". */
internal fun minutesOf(stored: String): Int? {
    val parts = stored.split(':').map { it.toIntOrNull() ?: return null }
    return if (parts.size == 2) parts[0] * 60 + parts[1] else null
}

private fun clockLabel(hour: Int, minute: Int, is24Hour: Boolean): String = if (is24Hour) {
    String.format(Locale.ROOT, "%02d:%02d", hour, minute)
} else {
    String.format(Locale.ROOT, "%d:%02d%s", if (hour % 12 == 0) 12 else hour % 12, minute, if (hour < 12) "AM" else "PM")
}
