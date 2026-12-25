package com.pixelweather.app.detail

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pixelweather.core.data.PreferencesRepository
import com.pixelweather.core.model.AppPreferences
import com.pixelweather.core.model.DetailMetric
import com.pixelweather.core.model.DetailRequest
import com.pixelweather.core.model.WeatherSnapshot
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Saved data older than this is labelled with when it was fetched. */
private const val STALE_AFTER_MS = 2 * 60 * 60 * 1000L

@Composable
internal fun MetricDetailSheet(
    request: DetailRequest,
    snapshot: WeatherSnapshot,
    store: DetailStore,
    prefs: AppPreferences,
    prefsRepository: PreferencesRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val location = snapshot.location
    var metric by remember { mutableStateOf(request.metric) }
    val units = remember(prefs) { prefs.unitFormat() }
    val is24Hour = remember { DateFormat.is24HourFormat(context) }
    val zone = remember(location.timezoneId) {
        runCatching { ZoneId.of(location.timezoneId) }.getOrDefault(ZoneId.systemDefault())
    }
    // Moves the "now" marker and the figures for the present hour once a minute
    val nowSec by produceState(System.currentTimeMillis() / 1000) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000)
            value = System.currentTimeMillis() / 1000
        }
    }

    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(location.id, attempt) { store.refreshForecast(location) }
    if (metric == DetailMetric.AVERAGES) {
        LaunchedEffect(location.id, attempt) { store.refreshClimate(location) }
    }

    val scroll = rememberScrollState()
    val contentLayer = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    var menu by remember { mutableStateOf<MenuSpec?>(null) }
    val openMenu = remember { { spec: MenuSpec -> menu = spec } }
    val glass = remember(contentLayer, prefs.pixelSizePx, prefs.tintAmount) {
        SheetGlass(contentLayer, { origin }, prefs.pixelSizePx, prefs.tintAmount)
    }
    val navBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val forecast = store.forecast(location.id)
    val sheetContext = forecast.value?.takeIf { it.days.isNotEmpty() }?.let { data ->
        remember(data, snapshot, units, zone, is24Hour, nowSec, prefsRepository) {
            SheetContext(data, snapshot, units, zone, is24Hour, nowSec, prefsRepository, scope, openMenu)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // Kept as a layer for the header and menus to blur and refract
                .drawWithContent {
                    contentLayer.record {
                        drawRect(DetailColors.Sheet)
                        this@drawWithContent.drawContent()
                    }
                    drawLayer(contentLayer)
                }
                .verticalScroll(scroll)
                .padding(top = DetailHeaderHeight, bottom = navBar + 28.dp)
        ) {
            val retry: () -> Unit = { attempt++ }
            when (metric) {
                DetailMetric.SUN -> {
                    val today = Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate()
                    val sun = remember(location.id, location.latitude, location.longitude, today) {
                        NoaaSun.state(location.latitude, location.longitude, zone, today)
                    }
                    val summaries = remember(units, zone, is24Hour) { DetailSummaries(units, zone, is24Hour) }
                    SunScreen(sun, summaries, is24Hour, nowSec)
                }

                DetailMetric.AVERAGES -> {
                    val climate = store.climate(location.id)
                    val normals = climate.value
                    when {
                        normals != null -> {
                            if (climate.failed) {
                                StaleBanner("Couldn't update the history.", climate.isLoading, retry)
                            }
                            val summaries = remember(units, zone, is24Hour) {
                                DetailSummaries(units, zone, is24Hour)
                            }
                            // Today's forecast high, or the live snapshot's, never sample data
                            val todayHigh = sheetContext?.data?.day(0)?.high()
                                ?: snapshot.current.highC.toFloat().takeIf { snapshot.fetchedAtEpochMs > 0L }
                            val options = sheetContext
                                ?: SheetContext(
                                    com.pixelweather.core.model.WeatherDetailData(
                                        location.id, location.timezoneId, 0L, emptyList()
                                    ),
                                    snapshot, units, zone, is24Hour, nowSec, prefsRepository, scope, openMenu
                                )
                            AveragesScreen(
                                normals = normals,
                                ctx = sheetContext,
                                units = units,
                                summaries = summaries,
                                todayHighC = todayHigh,
                                openMenu = openMenu,
                                options = listOf(options.temperatureOption(), options.precipOption())
                            )
                        }
                        climate.failed -> LoadFailed("Couldn't load climate history", retry)
                        else -> LoadingSkeleton()
                    }
                }

                else -> when {
                    sheetContext != null -> {
                        val data = sheetContext.data
                        val old = nowSec * 1000 - data.fetchedAtEpochMs > STALE_AFTER_MS
                        if (forecast.failed || old) {
                            StaleBanner(
                                staleMessage(data.fetchedAtEpochMs, forecast.failed, zone, is24Hour),
                                forecast.isLoading,
                                retry
                            )
                        }
                        HourlyScreen(sheetContext, metric, request.dayOffset) { metric = it }
                    }
                    forecast.isLoading -> LoadingSkeleton()
                    else -> LoadFailed("Couldn't load the forecast", retry)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        DetailHeader(metric.icon, metric.title, glass, { scroll.value }, onDismiss)
        menu?.let { spec -> GlassMenuOverlay(spec, glass) { menu = null } }
    }
}

private fun staleMessage(fetchedAtMs: Long, failed: Boolean, zone: ZoneId, is24Hour: Boolean): String {
    val fetched = Instant.ofEpochMilli(fetchedAtMs).atZone(zone)
    val isToday = fetched.toLocalDate() == Instant.now().atZone(zone).toLocalDate()
    val time = if (is24Hour) "HH:mm" else "h:mm a"
    val saved = fetched.format(DateTimeFormatter.ofPattern(if (isToday) time else "d MMM, $time", Locale.US))
    val lead = if (failed) "Couldn't update. " else ""
    return "${lead}Showing the forecast saved at $saved."
}
