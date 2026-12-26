package com.sparkweather.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.lifecycleScope
import com.sparkweather.app.ContextStrings
import com.sparkweather.app.ObeyVibrations
import com.sparkweather.app.accessibilityStyle
import com.sparkweather.app.detail.LocalGlassTint
import com.sparkweather.app.detail.LocalPixelCell
import com.sparkweather.app.rememberAnimatorDurationScale
import com.sparkweather.app.tellShownLanguage
import com.sparkweather.core.data.PreferencesRepository
import com.sparkweather.core.data.WeatherCacheDatabase
import com.sparkweather.core.designsystem.PixelWeatherTheme
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.shaders.LocalAccessibilityStyle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Sets one widget up, both when it is added and whenever its owner asks for it again. Its name is stored
 * with every placed widget and must stay.
 */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val none = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            // The wallpaper is behind it
            statusBarStyle = if (WidgetStudio.isWallpaperBright(this)) SystemBarStyle.light(none, none) else SystemBarStyle.dark(none),
            navigationBarStyle = SystemBarStyle.dark(none)
        )
        super.onCreate(savedInstanceState)
        tellShownLanguage()
        val widgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        setResult(RESULT_CANCELED, resultFor(widgetId))
        // Exported for the launcher, so only act on a widget that is ours.
        if (widgetId !in Widgets.placedIds(this)) {
            finish()
            return
        }
        val kind = Widgets.kindOf(this, widgetId)
        setContent {
            val stored by produceState<Stored?>(null) {
                val locations = WeatherCacheDatabase.get(applicationContext).getSavedLocations()
                val store = WidgetStore(applicationContext)
                val city = locations.firstOrNull { it.id == store.locationId(widgetId) }
                    ?: Widgets.cityFor(applicationContext, kind, locations, ContextStrings(applicationContext))
                    ?: locations.firstOrNull() ?: return@produceState
                value = Stored(locations, city, store.settings(widgetId), PreferencesRepository(applicationContext).preferences.first())
            }
            stored?.let { (locations, city, settings, prefs) ->
                val draft = remember { WidgetDraft(kind, city, settings) }
                Styled(prefs) {
                    WidgetSetupScreen(
                        widgetId, draft, locations, prefs, remember { Widgets.uprightSize(this, widgetId) },
                        onClose = ::finish,
                        onDone = { keep(widgetId, draft) }
                    )
                }
            }
        }
    }

    @Composable
    private fun Styled(prefs: AppPreferences, content: @Composable () -> Unit) {
        val accessibility = accessibilityStyle(prefs, rememberAnimatorDurationScale())
        ObeyVibrations(prefs.vibrations)
        PixelWeatherTheme(typographyMode = prefs.typographyMode, increaseContrast = accessibility.increaseContrast) {
            CompositionLocalProvider(
                LocalAccessibilityStyle provides accessibility,
                LocalPixelCell provides prefs.pixelSizePx,
                LocalGlassTint provides prefs.tintAmount,
                content = content
            )
        }
    }

    private fun keep(widgetId: Int, draft: WidgetDraft) {
        val app = applicationContext
        Widgets.onWatched()
        WidgetStore(app).apply {
            setLocationId(widgetId, draft.location.id)
            setSettings(widgetId, draft.settings)
            // Whatever moves on it is not what was chosen now
            setFilmStamp(widgetId, null)
        }
        lifecycleScope.launch {
            Widgets.update(app, intArrayOf(widgetId))
            if (draft.kind != WidgetKind.MOON) {
                WidgetWork.ensurePeriodic(app)
                WidgetWork.refreshNow(app)
            }
            setResult(RESULT_OK, resultFor(widgetId))
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        Widgets.offer = null
    }

    private fun resultFor(widgetId: Int) = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)

    private data class Stored(val locations: List<SavedLocation>, val city: SavedLocation, val settings: WidgetSettings, val prefs: AppPreferences)
}
