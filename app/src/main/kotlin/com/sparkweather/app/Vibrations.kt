package com.sparkweather.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView

/**
 * The Vibrations switch in Settings, for everything this window lets the user feel. Android drops all
 * feedback of a view that does not allow it; whatever uses the vibrator itself asks the same view,
 * by its `isHapticFeedbackEnabled`.
 */
@Composable
internal fun ObeyVibrations(isOn: Boolean) {
    val view = LocalView.current
    LaunchedEffect(view, isOn) { view.isHapticFeedbackEnabled = isOn }
}
