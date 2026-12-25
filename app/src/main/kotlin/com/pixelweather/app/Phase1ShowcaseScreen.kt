package com.pixelweather.app

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixelweather.core.data.PreferencesRepository
import com.pixelweather.core.data.WeatherRepository
import com.pixelweather.core.designsystem.PixelTheme
import com.pixelweather.core.designsystem.PixelTinyIcon
import com.pixelweather.core.designsystem.PixelWeatherIcon
import com.pixelweather.core.designsystem.PixelWeatherPalette
import com.pixelweather.core.designsystem.PixelWeatherTheme
import com.pixelweather.core.model.AppPreferences
import com.pixelweather.core.model.DailyForecastItem
import com.pixelweather.core.model.DefaultLocations
import com.pixelweather.core.model.ForecastTab
import com.pixelweather.core.model.HourlyForecastItem
import com.pixelweather.core.model.SampleWeatherData
import com.pixelweather.core.model.SavedLocation
import com.pixelweather.core.model.TypographyMode
import com.pixelweather.core.model.WeatherCondition
import com.pixelweather.core.model.WeatherSnapshot
import com.pixelweather.core.model.WindUnit
import com.pixelweather.core.model.formatTemp
import com.pixelweather.core.shaders.HoistedBackdropHost
import com.pixelweather.core.shaders.PixelLiquidGlassCard
import com.pixelweather.core.shaders.PixelLiquidGlassCircleButton
import com.pixelweather.core.shaders.PixelLiquidGlassSegmentedPill
import com.pixelweather.core.shaders.PixelQuantizedBox
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun Phase1ShowcaseScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(context) { WeatherRepository(context.applicationContext) }
    val prefsRepo = remember(context) { PreferencesRepository(context.applicationContext) }
    val prefs by prefsRepo.preferences.collectAsState(initial = AppPreferences())

    var activeLocation by remember { mutableStateOf(DefaultLocations.losAngeles) }
    var snapshot by remember { mutableStateOf(DefaultLocations.fallbackSnapshot(DefaultLocations.losAngeles)) }
    var demoOverride by remember { mutableStateOf<WeatherCondition?>(null) }
    var forecastTab by remember { mutableStateOf(ForecastTab.CONDITIONS) }
    var showTuningDrawer by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var statusNote by remember { mutableStateOf("Cached") }

    suspend fun performRefresh(targetLocation: SavedLocation, checkGpsIfPermitted: Boolean) {
        isRefreshing = true
        val resolved = if (checkGpsIfPermitted && repository.locationProvider.hasLocationPermission()) {
            repository.refreshCurrentGpsLocation() ?: targetLocation
        } else {
            targetLocation
        }
        activeLocation = resolved
        val result = repository.refresh(resolved)
        result.onSuccess { liveSnap ->
            snapshot = liveSnap
            statusNote = "Live · ${formatEpochTime(liveSnap.fetchedAtEpochMs)}"
        }.onFailure {
            statusNote = if (snapshot.isLive) "Cached · Offline" else "Offline Fallback"
        }
        isRefreshing = false
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        scope.launch {
            performRefresh(activeLocation, checkGpsIfPermitted = granted)
        }
    }

    // Hydrate from SQLite cache immediately, then fetch live Open-Meteo + SunCalc data
    LaunchedEffect(Unit) {
        val saved = repository.getSavedLocations()
        val initialLoc = saved.firstOrNull { it.id == DefaultLocations.MY_LOCATION_ID }
            ?: saved.firstOrNull()
            ?: DefaultLocations.losAngeles
        activeLocation = initialLoc
        val cached = repository.loadCachedOrFallback(initialLoc)
        snapshot = cached
        if (cached.isLive) {
            statusNote = "Cached · ${formatEpochTime(cached.fetchedAtEpochMs)}"
        }
        performRefresh(initialLoc, checkGpsIfPermitted = true)
    }

    val activeCondition = demoOverride ?: snapshot.current.condition
    val scene = remember(demoOverride, snapshot) {
        demoOverride?.toSceneState(moonPhase = snapshot.astronomy.moonPhase)
            ?: snapshot.toSceneState()
    }
    val hourlyItems = remember(demoOverride, snapshot) {
        if (demoOverride != null) SampleWeatherData.hourlyFor(demoOverride!!) else snapshot.hourly
    }
    val dailyItems = remember(demoOverride, snapshot) {
        if (demoOverride != null) SampleWeatherData.dailyFor(demoOverride!!) else snapshot.daily
    }

    val transition = remember { Animatable(1f) }
    LaunchedEffect(activeCondition) {
        transition.snapTo(0f)
        transition.animateTo(1f, animationSpec = tween(durationMillis = 520))
    }

    val scrollState = rememberScrollState()
    val statusBarPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    PixelWeatherTheme(typographyMode = prefs.typographyMode) {
        HoistedBackdropHost(
            scene = scene,
            pixelSizePx = prefs.pixelSizePx,
            transitionProgress = transition.value,
            tintAmount = prefs.tintAmount,
            isDark = true,
            modifier = Modifier.fillMaxSize(),
            scrollableContent = {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(
                            top = statusBarPad + 18.dp,
                            bottom = navBarPad + 108.dp,
                            start = 14.dp,
                            end = 14.dp
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    HeroWeatherHeader(
                        snapshot = snapshot,
                        demoOverride = demoOverride,
                        useFahrenheit = prefs.useFahrenheit
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    HourlyForecastCard(
                        selectedTab = forecastTab,
                        onSelectTab = { forecastTab = it },
                        items = hourlyItems,
                        useFahrenheit = prefs.useFahrenheit,
                        windUnit = prefs.windUnit
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    TenDayForecastCard(
                        selectedTab = forecastTab,
                        items = dailyItems,
                        useFahrenheit = prefs.useFahrenheit,
                        windUnit = prefs.windUnit
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    WeatherBentoGrid(
                        metrics = snapshot.current,
                        astronomy = snapshot.astronomy,
                        airQuality = snapshot.airQuality,
                        useFahrenheit = prefs.useFahrenheit,
                        windUnit = prefs.windUnit
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = if (demoOverride != null) {
                            "Demo Preview · ${demoOverride!!.displayName}  ·  Tap Live in Lab"
                        } else if (isRefreshing) {
                            "Updating from Open-Meteo…"
                        } else {
                            "Open-Meteo · SunCalc · $statusNote"
                        },
                        style = PixelTheme.typography.caption.copy(color = Color(0x99DDE7F2)),
                        textAlign = TextAlign.Center
                    )
                }
            },
            overlayChrome = {
                // Subtle top status-bar gradient scrim so scrolled cards never clash with system icons
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(statusBarPad + 22.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0x7A09111A), Color.Transparent)
                            )
                        )
                )

                // Very subtle bottom vignette so scrolled rows stay vivid behind the glass dock
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(navBarPad + 96.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color(0x280B131C))
                            )
                        )
                )

                // Floating 3-button circular Liquid Glass dock refracting the FULL sceneLayer!
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(
                            start = 24.dp,
                            end = 24.dp,
                            bottom = navBarPad + 12.dp
                        ),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PixelLiquidGlassCircleButton(
                        size = 60.dp,
                        onClick = {
                            val entries = WeatherCondition.entries
                            demoOverride = when (val cur = demoOverride) {
                                null -> entries.first()
                                entries.last() -> null
                                else -> entries[cur.ordinal + 1]
                            }
                        }
                    ) {
                        PixelTinyIcon(type = "map", modifier = Modifier.size(24.dp))
                    }

                    PixelLiquidGlassCircleButton(
                        size = 60.dp,
                        onClick = {
                            scope.launch { scrollState.animateScrollTo(0) }
                            demoOverride = null
                            if (repository.locationProvider.hasLocationPermission()) {
                                scope.launch { performRefresh(activeLocation, checkGpsIfPermitted = true) }
                            } else {
                                locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                            }
                        }
                    ) {
                        PixelTinyIcon(type = "nav", modifier = Modifier.size(22.dp))
                    }

                    PixelLiquidGlassCircleButton(
                        size = 60.dp,
                        onClick = { showTuningDrawer = !showTuningDrawer }
                    ) {
                        PixelTinyIcon(type = "list", modifier = Modifier.size(24.dp))
                    }
                }

                // Compact Shader, Units & Font Lab drawer (excluded from rain/snow card physics)
                AnimatedVisibility(
                    visible = showTuningDrawer,
                    enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
                    exit = fadeOut(tween(140)) + slideOutVertically { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 14.dp, end = 14.dp, bottom = navBarPad + 86.dp)
                ) {
                    ShaderTuningSheet(
                        demoOverride = demoOverride,
                        onSelectLive = {
                            demoOverride = null
                            scope.launch { performRefresh(activeLocation, checkGpsIfPermitted = true) }
                        },
                        onSelectCondition = { demoOverride = it },
                        onRefresh = {
                            demoOverride = null
                            scope.launch { performRefresh(activeLocation, checkGpsIfPermitted = true) }
                        },
                        prefs = prefs,
                        onSelectTypography = { mode ->
                            scope.launch { prefsRepo.setTypographyMode(mode) }
                        },
                        onToggleTempUnit = { useF ->
                            scope.launch { prefsRepo.setUseFahrenheit(useF) }
                        },
                        onSelectWindUnit = { unit ->
                            scope.launch { prefsRepo.setWindUnit(unit) }
                        },
                        onTintAmountChange = { v ->
                            scope.launch { prefsRepo.setTintAmount(v) }
                        },
                        onPixelSizeChange = { px ->
                            scope.launch { prefsRepo.setPixelSizePx(px) }
                        },
                        onClose = { showTuningDrawer = false }
                    )
                }
            }
        )
    }
}

@Composable
private fun HeroWeatherHeader(
    snapshot: WeatherSnapshot,
    demoOverride: WeatherCondition?,
    useFahrenheit: Boolean
) {
    val typo = PixelTheme.typography
    val shadow = Shadow(
        color = PixelWeatherPalette.TextShadow,
        offset = Offset(0f, 3f),
        blurRadius = 2f
    )
    val tempC = demoOverride?.defaultTempC ?: snapshot.current.tempC
    val feelsC = demoOverride?.feelsLikeC ?: snapshot.current.feelsLikeC
    val highC = demoOverride?.highC ?: snapshot.current.highC
    val lowC = demoOverride?.lowC ?: snapshot.current.lowC
    val condLabel = demoOverride?.displayName ?: snapshot.current.conditionLabel

    PixelQuantizedBox(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { scaleY = 0.98f }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (snapshot.location.isCurrentLocation) "MY LOCATION" else snapshot.location.country.uppercase(),
                style = typo.kicker.copy(shadow = shadow)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = snapshot.location.name,
                style = typo.cityTitle.copy(shadow = shadow)
            )
            Text(
                text = formatTemp(tempC, useFahrenheit),
                style = typo.heroTemp.copy(shadow = shadow),
                modifier = Modifier.padding(start = 18.dp)
            )
            Text(
                text = condLabel,
                style = typo.heroCondition.copy(shadow = shadow)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Feels Like: ${formatTemp(feelsC, useFahrenheit)}",
                style = typo.heroMeta.copy(shadow = shadow)
            )
            Text(
                text = "H:${formatTemp(highC, useFahrenheit)}  L:${formatTemp(lowC, useFahrenheit)}",
                style = typo.heroMeta.copy(shadow = shadow)
            )
        }
    }
}

@Composable
private fun HourlyForecastCard(
    selectedTab: ForecastTab,
    onSelectTab: (ForecastTab) -> Unit,
    items: List<HourlyForecastItem>,
    useFahrenheit: Boolean,
    windUnit: WindUnit
) {
    val typo = PixelTheme.typography
    val headerIcon = when (selectedTab) {
        ForecastTab.CONDITIONS -> "cloud"
        ForecastTab.PRECIPITATION -> "drop"
        ForecastTab.WIND -> "wind"
    }

    PixelLiquidGlassCard(
        cornerRadius = 30.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    PixelTinyIcon(
                        type = headerIcon,
                        tint = PixelWeatherPalette.TextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = selectedTab.title,
                        style = typo.sectionLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                PixelLiquidGlassSegmentedPill(
                    selectedIndex = selectedTab.ordinal,
                    onSelect = { onSelectTab(ForecastTab.entries[it]) },
                    height = 38.dp,
                    modifier = Modifier.width(132.dp)
                ) { index, isSelected ->
                    val type = when (index) {
                        0 -> "cloud"
                        1 -> if (isSelected) "drop_blue" else "drop"
                        else -> "wind"
                    }
                    PixelTinyIcon(
                        type = type,
                        tint = if (isSelected) Color.White else PixelWeatherPalette.TextMuted,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = PixelWeatherPalette.Divider, thickness = 1.dp)
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items.forEach { item ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(56.dp)
                    ) {
                        Text(
                            text = item.time,
                            style = typo.caption.copy(color = PixelWeatherPalette.TextPrimary),
                            maxLines = 1
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        PixelWeatherIcon(
                            kind = item.icon,
                            modifier = Modifier.size(30.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        when (selectedTab) {
                            ForecastTab.CONDITIONS -> {
                                Text(
                                    text = formatTemp(item.tempC, useFahrenheit),
                                    style = typo.metricValue
                                )
                            }
                            ForecastTab.PRECIPITATION -> {
                                Text(
                                    text = item.intensityLabel,
                                    style = typo.caption.copy(color = PixelWeatherPalette.TextPrimary),
                                    maxLines = 1
                                )
                                Text(
                                    text = "${item.precipChancePct}%",
                                    style = typo.precipAccent
                                )
                            }
                            ForecastTab.WIND -> {
                                Text(
                                    text = windUnit.formatSpeedValue(item.windMs.toFloat()),
                                    style = typo.caption.copy(color = PixelWeatherPalette.TextPrimary),
                                    maxLines = 1
                                )
                                Text(
                                    text = "G:${windUnit.formatSpeedValue(item.gustMs.toFloat())}",
                                    style = typo.caption.copy(color = PixelWeatherPalette.WindBarEnd)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TenDayForecastCard(
    selectedTab: ForecastTab,
    items: List<DailyForecastItem>,
    useFahrenheit: Boolean,
    windUnit: WindUnit
) {
    val typo = PixelTheme.typography
    val minLow = items.minOfOrNull { it.lowC } ?: 0
    val maxHigh = (items.maxOfOrNull { it.highC } ?: 1).coerceAtLeast(minLow + 1)
    val maxWind = (items.maxOfOrNull { it.windMaxMs } ?: 12).coerceAtLeast(10)

    PixelLiquidGlassCard(
        cornerRadius = 30.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PixelTinyIcon(
                    type = "calendar",
                    tint = PixelWeatherPalette.TextMuted,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = "10-DAY FORECAST",
                    style = typo.cardHeader
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            items.forEachIndexed { idx, day ->
                if (idx > 0) {
                    HorizontalDivider(color = PixelWeatherPalette.Divider, thickness = 1.dp)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = day.day,
                        style = typo.metricValueLarge,
                        modifier = Modifier.width(66.dp),
                        maxLines = 1
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.width(44.dp)
                    ) {
                        PixelTinyIcon(
                            type = if (day.isSnow) "snow" else "drop_blue",
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "${day.precipChancePct}%",
                            style = typo.precipAccent
                        )
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    PixelWeatherIcon(
                        kind = day.icon,
                        modifier = Modifier.size(28.dp)
                    )

                    Spacer(modifier = Modifier.width(12.dp))

                    when (selectedTab) {
                        ForecastTab.CONDITIONS -> {
                            Text(
                                text = formatTemp(day.lowC, useFahrenheit),
                                style = typo.metricValue.copy(color = PixelWeatherPalette.TextMuted),
                                modifier = Modifier.width(36.dp),
                                textAlign = TextAlign.End
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            val startFrac = (day.lowC - minLow).toFloat() / (maxHigh - minLow)
                            val endFrac = (day.highC - minLow).toFloat() / (maxHigh - minLow)
                            PixelRangeBar(
                                startFraction = startFrac,
                                endFraction = endFrac.coerceAtLeast(startFrac + 0.14f),
                                startColor = PixelWeatherPalette.TempBarStart,
                                endColor = PixelWeatherPalette.TempBarEnd,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(8.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = formatTemp(day.highC, useFahrenheit),
                                style = typo.metricValue,
                                modifier = Modifier.width(36.dp),
                                textAlign = TextAlign.End
                            )
                        }
                        ForecastTab.PRECIPITATION -> {
                            Text(
                                text = "${day.precipMm} mm",
                                style = typo.metricValue.copy(color = PixelWeatherPalette.RainBlue),
                                modifier = Modifier.width(62.dp),
                                textAlign = TextAlign.End
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            PixelRangeBar(
                                startFraction = 0.04f,
                                endFraction = (0.08f + day.intensityFraction * 0.90f).coerceIn(0.10f, 1f),
                                startColor = PixelWeatherPalette.TempBarStart,
                                endColor = PixelWeatherPalette.TempBarEnd,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(8.dp)
                            )
                        }
                        ForecastTab.WIND -> {
                            val startFrac = (day.windMinMs.toFloat() / maxWind).coerceIn(0f, 0.85f)
                            val endFrac = (day.windMaxMs.toFloat() / maxWind).coerceIn(startFrac + 0.12f, 1f)
                            PixelRangeBar(
                                startFraction = startFrac,
                                endFraction = endFrac,
                                startColor = PixelWeatherPalette.WindBarStart,
                                endColor = PixelWeatherPalette.WindBarEnd,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(8.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "${windUnit.formatSpeedValue(day.windMinMs.toFloat())}–${windUnit.formatSpeedValue(day.windMaxMs.toFloat())} ${windUnit.label}",
                                style = typo.caption.copy(color = PixelWeatherPalette.TextPrimary),
                                modifier = Modifier.width(74.dp),
                                textAlign = TextAlign.End,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PixelRangeBar(
    startFraction: Float,
    endFraction: Float,
    startColor: Color,
    endColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val pillRadius = CornerRadius(size.height * 0.5f, size.height * 0.5f)
        drawRoundRect(
            color = PixelWeatherPalette.TrackBg,
            topLeft = Offset.Zero,
            size = size,
            cornerRadius = pillRadius
        )
        val x0 = (size.width * startFraction).coerceIn(0f, size.width)
        val x1 = (size.width * endFraction).coerceIn(x0 + size.height, size.width)
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(startColor, endColor),
                startX = x0,
                endX = x1
            ),
            topLeft = Offset(x0, 0f),
            size = Size(x1 - x0, size.height),
            cornerRadius = pillRadius
        )
    }
}

@Composable
private fun ShaderTuningSheet(
    demoOverride: WeatherCondition?,
    onSelectLive: () -> Unit,
    onSelectCondition: (WeatherCondition) -> Unit,
    onRefresh: () -> Unit,
    prefs: AppPreferences,
    onSelectTypography: (TypographyMode) -> Unit,
    onToggleTempUnit: (Boolean) -> Unit,
    onSelectWindUnit: (WindUnit) -> Unit,
    onTintAmountChange: (Float) -> Unit,
    onPixelSizeChange: (Float) -> Unit,
    onClose: () -> Unit
) {
    val typo = PixelTheme.typography

    PixelLiquidGlassCard(
        cornerRadius = 30.dp,
        specularBoost = 1.25f,
        customTint = Color(0xA6141F2B),
        participatesInWeatherPhysics = false,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "SHADER, UNITS & FONT LAB", style = typo.cardHeader)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "REFRESH",
                        style = typo.cardHeader.copy(color = PixelWeatherPalette.TextSecondary),
                        modifier = Modifier.clickable(onClick = onRefresh).padding(4.dp)
                    )
                    Text(
                        text = "DONE",
                        style = typo.cardHeader.copy(color = PixelWeatherPalette.RainBlue),
                        modifier = Modifier.clickable(onClick = onClose).padding(4.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Sky Mode (Live or Bayer dissolve preview)", style = typo.caption)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LabChip(
                        label = "Live",
                        active = demoOverride == null,
                        onClick = onSelectLive
                    )
                    WeatherCondition.entries.forEach { item ->
                        LabChip(
                            label = item.displayName,
                            active = demoOverride == item,
                            onClick = { onSelectCondition(item) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Typography (hero temp stays pixel display)", style = typo.caption)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TypographyMode.entries.forEach { mode ->
                        val active = mode == prefs.typographyMode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(if (active) Color(0xFF4CA8E0) else Color(0x36FFFFFF))
                                .clickable { onSelectTypography(mode) }
                                .padding(vertical = 8.dp, horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                style = typo.caption.copy(
                                    color = Color.White,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                ),
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LabChip("°C", !prefs.useFahrenheit) { onToggleTempUnit(false) }
                    LabChip("°F", prefs.useFahrenheit) { onToggleTempUnit(true) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WindUnit.entries.forEach { unit ->
                        LabChip(unit.label, prefs.windUnit == unit) { onSelectWindUnit(unit) }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "iOS 27 Glass Transparency", style = typo.caption)
                    Text(text = "${(prefs.tintAmount * 100).roundToInt()}", style = typo.caption)
                }
                PixelTransparencySlider(
                    value = prefs.tintAmount,
                    onValueChange = onTintAmountChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Pixel Grid Size", style = typo.caption)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2f, 3f, 4f).forEach { px ->
                        LabChip("${px.toInt()}px", prefs.pixelSizePx == px) {
                            onPixelSizeChange(px)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabChip(label: String, active: Boolean, onClick: () -> Unit) {
    val typo = PixelTheme.typography
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) Color(0xFF4CA8E0) else Color(0x36FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = typo.caption.copy(
                color = Color.White,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun PixelTransparencySlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    Canvas(
        modifier = modifier
            .pointerInput(onValueChange) {
                detectTapGestures { offset ->
                    val pad = 9.dp.toPx()
                    val usable = (size.width - pad * 2).coerceAtLeast(1f)
                    onValueChange(((offset.x - pad) / usable).coerceIn(0f, 1f))
                }
            }
            .pointerInput(onValueChange) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val pad = 9.dp.toPx()
                    val usable = (size.width - pad * 2).coerceAtLeast(1f)
                    onValueChange(((change.position.x - pad) / usable).coerceIn(0f, 1f))
                }
            }
    ) {
        val trackHeight = with(density) { 8.dp.toPx() }
        val thumbSize = with(density) { 18.dp.toPx() }
        val pad = thumbSize * 0.5f
        val usable = (size.width - thumbSize).coerceAtLeast(1f)
        val trackTop = (size.height - trackHeight) * 0.5f
        val trackRadius = CornerRadius(with(density) { 4.dp.toPx() })
        val clamped = value.coerceIn(0f, 1f)
        val thumbCenterX = pad + usable * clamped

        drawRoundRect(
            color = PixelWeatherPalette.TrackBg,
            topLeft = Offset(pad * 0.35f, trackTop),
            size = Size(size.width - pad * 0.7f, trackHeight),
            cornerRadius = trackRadius
        )
        drawRoundRect(
            brush = Brush.horizontalGradient(
                colors = listOf(PixelWeatherPalette.TempBarStart, PixelWeatherPalette.RainBlue),
                startX = pad * 0.35f,
                endX = thumbCenterX
            ),
            topLeft = Offset(pad * 0.35f, trackTop),
            size = Size((thumbCenterX - pad * 0.35f).coerceAtLeast(trackHeight), trackHeight),
            cornerRadius = trackRadius
        )
        val thumbTop = (size.height - thumbSize) * 0.5f
        val thumbLeft = thumbCenterX - thumbSize * 0.5f
        val thumbRadius = CornerRadius(thumbSize * 0.5f)
        drawRoundRect(
            color = Color(0x990A121A),
            topLeft = Offset(thumbLeft - 2f, thumbTop - 2f),
            size = Size(thumbSize + 4f, thumbSize + 4f),
            cornerRadius = CornerRadius(thumbSize * 0.5f + 2f)
        )
        drawRoundRect(
            color = Color(0xFFEAF4FF),
            topLeft = Offset(thumbLeft, thumbTop),
            size = Size(thumbSize, thumbSize),
            cornerRadius = thumbRadius
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(thumbLeft + 3f, thumbTop + 3f),
            size = Size(thumbSize - 6f, (thumbSize - 6f) * 0.4f),
            cornerRadius = CornerRadius(with(density) { 3.dp.toPx() })
        )
    }
}

private val UpdatedTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun formatEpochTime(epochMs: Long): String = runCatching {
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(UpdatedTimeFormatter)
}.getOrDefault("--:--")
