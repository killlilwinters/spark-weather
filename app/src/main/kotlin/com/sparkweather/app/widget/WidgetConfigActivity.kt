package com.sparkweather.app.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.sparkweather.app.tellShownLanguage
import com.sparkweather.app.CityCardHeight
import com.sparkweather.app.CityCardSummaryContent
import com.sparkweather.app.R
import com.sparkweather.app.rememberEpochMinute
import com.sparkweather.core.data.PreferencesRepository
import com.sparkweather.core.data.WeatherCacheDatabase
import com.sparkweather.core.data.WeatherRepository
import com.sparkweather.core.data.readAt
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherTheme
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherSnapshot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Picks the city of one widget, both when it is added and on a later reconfigure. */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        tellShownLanguage()
        val widgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(RESULT_CANCELED, result)
        // Exported for the launcher, so only act on a widget that is ours.
        if (widgetId !in Widgets.placedIds(this)) {
            finish()
            return
        }
        setContent {
            val rows by produceState(emptyList<Pair<SavedLocation, WeatherSnapshot?>>()) {
                val cache = WeatherCacheDatabase.get(this@WidgetConfigActivity)
                val repository = WeatherRepository(this@WidgetConfigActivity)
                val now = System.currentTimeMillis()
                value = cache.getSavedLocations().map { it to repository.loadCachedOrClearSky(it).readAt(now) }
            }
            val prefs by produceState(AppPreferences()) {
                value = PreferencesRepository(applicationContext).preferences.first()
            }
            val minute = rememberEpochMinute()
            PixelWeatherTheme(typographyMode = prefs.typographyMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF070C13))
                        .safeDrawingPadding()
                ) {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item {
                            Text(text = stringResource(R.string.widget_config_title), style = PixelTheme.typography.metricValueLarge)
                        }
                        items(rows, key = { it.first.id }) { (location, snapshot) ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(CityCardHeight)
                                    .clickable(role = Role.Button) { choose(widgetId, location.id, result) }
                            ) {
                                CityCardSummaryContent(
                                    location = location,
                                    snapshot = snapshot,
                                    useFahrenheit = prefs.useFahrenheit,
                                    epochMinute = minute,
                                    pixelSizePx = prefs.pixelSizePx
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun choose(widgetId: Int, locationId: String, result: Intent) {
        WidgetStore(this).setLocationId(widgetId, locationId)
        lifecycleScope.launch {
            WidgetWork.ensurePeriodic(applicationContext)
            Widgets.update(applicationContext, intArrayOf(widgetId))
            WidgetWork.refreshNow(applicationContext)
            setResult(RESULT_OK, result)
            finish()
        }
    }
}
