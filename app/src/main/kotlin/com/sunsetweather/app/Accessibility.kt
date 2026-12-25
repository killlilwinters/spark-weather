package com.sunsetweather.app

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.model.AppPreferences
import com.sunsetweather.core.shaders.AccessibilityStyle

/** The user's switches, plus the system's "Remove animations", which also asks for less motion. */
internal fun accessibilityStyle(prefs: AppPreferences, animatorDurationScale: Float) = AccessibilityStyle(
    reduceTransparency = prefs.reduceTransparency,
    reduceMotion = prefs.reduceMotion || animatorDurationScale == 0f,
    increaseContrast = prefs.increaseContrast
)

/** The system's animator duration scale, followed while the screen is up. */
@Composable
internal fun rememberAnimatorDurationScale(): Float {
    val resolver = LocalContext.current.contentResolver
    var scale by remember(resolver) { mutableStateOf(animatorDurationScale(resolver)) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scale = animatorDurationScale(resolver)
            }
        }
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer
        )
        scale = animatorDurationScale(resolver)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return scale
}

private fun animatorDurationScale(resolver: ContentResolver): Float =
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)

/** A labelled on/off switch on square cells. The whole row toggles it. */
@Composable
internal fun PixelSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, note: String? = null) {
    val typo = PixelTheme.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = label, style = typo.caption)
            if (note != null) Text(text = note, style = typo.caption.copy(color = Color(0xFFDCE7F3)))
        }
        Box(
            modifier = Modifier
                .size(width = 42.dp, height = 22.dp)
                .drawBehind {
                    val cell = 2.dp.toPx()
                    // A rounded track: the end columns are one cell shorter at the top and bottom
                    val track = if (checked) Color(0xFF4CA8E0) else Color(0x4DFFFFFF)
                    drawRect(track, Offset(cell, 0f), Size(size.width - 2 * cell, size.height))
                    drawRect(track, Offset(0f, cell), Size(cell, size.height - 2 * cell))
                    drawRect(track, Offset(size.width - cell, cell), Size(cell, size.height - 2 * cell))
                    val thumb = size.height - 4 * cell
                    val x = if (checked) size.width - thumb - 2 * cell else 2 * cell
                    drawRect(Color(0xFFF6FAFF), Offset(x, 2 * cell), Size(thumb, thumb))
                }
        )
    }
}
