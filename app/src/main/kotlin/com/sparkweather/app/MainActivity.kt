package com.sparkweather.app

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** City a home-screen widget asked to show, until the screen has moved there. */
    private var launchCityId by mutableStateOf<String?>(null)
    private var start by mutableStateOf<StartState?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        tellShownLanguage()
        // A restored activity or a relaunch from Recents must not jump back to the widget's city.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            launchCityId = intent.getStringExtra(EXTRA_LOCATION_ID)
        }
        lifecycleScope.launch {
            RequestHold.restore(applicationContext)
            start = StartState.load(applicationContext)
        }
        val firstFrame = FirstFrame(window.decorView)
        setContent {
            start?.let {
                Phase1ShowcaseScreen(
                    start = it,
                    launchCityId = launchCityId,
                    onLaunchCityShown = { launchCityId = null }
                )
                SideEffect { firstFrame.isReady = true }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_LOCATION_ID)?.let { launchCityId = it }
    }

    companion object {
        const val EXTRA_LOCATION_ID = "com.sparkweather.app.extra.LOCATION_ID"
    }
}

/** Keeps the system's splash screen up until the first real frame, instead of showing an empty one. */
private class FirstFrame(private val view: View) : ViewTreeObserver.OnPreDrawListener {
    var isReady = false

    init {
        view.viewTreeObserver.addOnPreDrawListener(this)
    }

    override fun onPreDraw(): Boolean {
        if (isReady) view.viewTreeObserver.removeOnPreDrawListener(this)
        return isReady
    }
}
