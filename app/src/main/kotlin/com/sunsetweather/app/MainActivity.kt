package com.sunsetweather.app

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    /** City a home-screen widget asked to show, until the screen has moved there. */
    private var launchCityId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        // A restored activity or a relaunch from Recents must not jump back to the widget's city.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            launchCityId = intent.getStringExtra(EXTRA_LOCATION_ID)
        }
        setContent {
            Phase1ShowcaseScreen(
                launchCityId = launchCityId,
                onLaunchCityShown = { launchCityId = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_LOCATION_ID)?.let { launchCityId = it }
    }

    companion object {
        const val EXTRA_LOCATION_ID = "com.sunsetweather.app.extra.LOCATION_ID"
    }
}
