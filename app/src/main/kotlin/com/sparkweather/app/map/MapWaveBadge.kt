package com.sparkweather.app.map

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sparkweather.app.detail.pixelBackground
import com.sparkweather.app.detail.unitFormat
import com.sparkweather.app.rememberAppStrings
import com.sparkweather.app.rememberEpochMinute
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.WeatherSnapshot

/** Same cached marine hour as the forecast sheet. Map playback supplies its own clock. */
@Composable
internal fun currentWaveLabel(snapshot: WeatherSnapshot?, prefs: AppPreferences): String? {
    val waves = snapshot?.waves?.takeIf { it.isCoastal } ?: return null
    val minute by rememberEpochMinute()
    return waveLabel(waves.heightAt(minute * 60L), prefs)
}

/** Null without a reading: a badge has no room for dashes. */
@Composable
internal fun waveLabel(heightM: Float?, prefs: AppPreferences): String? {
    if (heightM == null) return null
    val strings = rememberAppStrings()
    val units = remember(prefs, strings) { prefs.unitFormat(strings) }
    return remember(units, heightM) { units.waveHeight(heightM) }
}

/** On the cells of the map it stands on, [cellPx] screen pixels each. */
@Composable
internal fun MapWaveBadge(value: String, cellPx: Int, modifier: Modifier = Modifier) {
    Row(
        modifier.pixelBackground(Color(0xE0102E45), 9.dp, cellPx.toFloat()).padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        PixelTinyIcon(type = "wave_blue", modifier = Modifier.size(15.dp))
        Text(value, modifier = Modifier.padding(start = 4.dp), style = PixelTheme.typography.caption.copy(color = Color.White), maxLines = 1)
    }
}
