package com.sunsetweather.app

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunsetweather.app.detail.UnitFormat
import com.sunsetweather.app.detail.DetailStore
import com.sunsetweather.app.detail.WeatherDetailHost
import com.sunsetweather.app.detail.unitFormat
import com.sunsetweather.app.detail.AppSettingsSheet
import com.sunsetweather.app.detail.UnitsSheet
import com.sunsetweather.app.detail.visibleWhen
import com.sunsetweather.app.map.WeatherMapCard
import com.sunsetweather.app.map.WeatherMapHost
import com.sunsetweather.app.widget.WidgetSync
import com.sunsetweather.core.data.PreferencesRepository
import com.sunsetweather.core.data.WeatherRepository
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelTinyIcon
import com.sunsetweather.core.designsystem.PixelWeatherIcon
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.designsystem.PixelWeatherTheme
import com.sunsetweather.core.model.AppPreferences
import com.sunsetweather.core.model.DailyForecastItem
import com.sunsetweather.core.model.DefaultLocations
import com.sunsetweather.core.model.DetailMetric
import com.sunsetweather.core.model.DetailRequest
import com.sunsetweather.core.model.ForecastTab
import com.sunsetweather.core.model.HourlyForecastItem
import com.sunsetweather.core.model.HourlyIconKind
import com.sunsetweather.core.model.SampleWeatherData
import com.sunsetweather.core.model.SavedLocation
import com.sunsetweather.core.model.TypographyMode
import com.sunsetweather.core.model.WeatherCondition
import com.sunsetweather.core.model.WeatherMapLayer
import com.sunsetweather.core.model.WeatherSnapshot
import com.sunsetweather.core.data.shortAirportName
import com.sunsetweather.core.model.LocationList
import com.sunsetweather.core.model.WindUnit
import com.sunsetweather.core.model.formatTemp
import com.sunsetweather.core.shaders.CardPinLine
import com.sunsetweather.core.shaders.HoistedBackdropHost
import com.sunsetweather.core.shaders.LocalAccessibilityStyle
import com.sunsetweather.core.shaders.LocalCardPinLine
import com.sunsetweather.core.shaders.LocalHdrLight
import com.sunsetweather.core.shaders.PinnedCardColumn
import com.sunsetweather.core.shaders.PixelLiquidGlassCard
import com.sunsetweather.core.shaders.PixelLiquidGlassCircleButton
import com.sunsetweather.core.shaders.PixelLiquidGlassSegmentedPill
import com.sunsetweather.core.shaders.cutUnderPinnedHeader
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun Phase1ShowcaseScreen(
    launchCityId: String? = null,
    onLaunchCityShown: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(context) { WeatherRepository(context.applicationContext) }
    val prefsRepo = remember(context) { PreferencesRepository(context.applicationContext) }
    val prefs by prefsRepo.preferences.collectAsState(initial = AppPreferences())

    var savedLocations by remember { mutableStateOf(DefaultLocations.initialList()) }
    val snapshotsById = remember {
        mutableStateMapOf<String, WeatherSnapshot>().apply {
            DefaultLocations.initialList().forEach { loc ->
                put(loc.id, DefaultLocations.fallbackSnapshot(loc, WeatherCondition.PARTLY_CLOUDY_NIGHT))
            }
        }
    }
    var demoOverride by remember { mutableStateOf<WeatherCondition?>(null) }
    var forecastTab by remember { mutableStateOf(ForecastTab.CONDITIONS) }
    var showTuningDrawer by remember { mutableStateOf(false) }
    var showUnits by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var openDetail by remember { mutableStateOf<DetailRequest?>(null) }
    var showMap by remember { mutableStateOf(false) }
    var detailCovering by remember { mutableStateOf(false) }
    val detailStore = remember(context) { DetailStore.get(context) }
    var mapLayer by remember { mutableStateOf<WeatherMapLayer?>(null) }
    var mapCovering by remember { mutableStateOf(false) }
    var isRefreshing by remember { mutableStateOf(false) }
    var locationsLoaded by remember { mutableStateOf(false) }
    val statusNotes = remember { mutableStateMapOf<String, String>() }

    val transitionState = rememberWeatherTransitionState(DefaultLocations.MY_LOCATION_ID)
    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { savedLocations.size.coerceAtLeast(1) }
    )

    suspend fun refreshLocation(location: SavedLocation, checkGpsIfPermitted: Boolean = false) {
        val resolved = if (checkGpsIfPermitted && location.isCurrentLocation && repository.locationProvider.hasLocationPermission()) {
            repository.refreshCurrentGpsLocation() ?: location
        } else {
            location
        }
        if (resolved.id == location.id && resolved != location) {
            savedLocations = savedLocations.map { if (it.id == resolved.id) resolved else it }
        }
        repository.refresh(resolved).onSuccess { liveSnap ->
            // An airport arrives without a time zone; the forecast is what knows it
            val zone = liveSnap.location.timezoneId
            if (savedLocations.any { it.id == resolved.id && it.timezoneId != zone }) {
                savedLocations = savedLocations.map { if (it.id == resolved.id) it.copy(timezoneId = zone) else it }
            }
            snapshotsById[liveSnap.location.id] = liveSnap
            statusNotes[liveSnap.location.id] = "Live · ${formatEpochTime(liveSnap.fetchedAtEpochMs)}"
        }.onFailure {
            val existing = snapshotsById[resolved.id]
            statusNotes[resolved.id] = if (existing?.isLive == true) "Cached · Offline" else "Offline Fallback"
        }
    }

    suspend fun refreshAllLocations(checkGps: Boolean) {
        isRefreshing = true
        val curList = savedLocations
        val activeIdx = pagerState.currentPage.coerceIn(0, curList.lastIndex.coerceAtLeast(0))
        val activeLoc = curList.getOrNull(activeIdx)
        if (activeLoc != null) {
            refreshLocation(activeLoc, checkGpsIfPermitted = checkGps)
        }
        coroutineScope {
            curList.forEachIndexed { idx, loc ->
                if (idx != activeIdx) {
                    launch { refreshLocation(loc, checkGpsIfPermitted = checkGps && loc.isCurrentLocation) }
                }
            }
        }
        isRefreshing = false
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        scope.launch {
            val first = savedLocations.firstOrNull() ?: return@launch
            refreshLocation(first, checkGpsIfPermitted = granted)
        }
    }

    // Hydrate SQLite cache for every saved city, then refresh active page first & siblings in parallel
    LaunchedEffect(Unit) {
        val loaded = repository.getSavedLocations()
        savedLocations = loaded
        locationsLoaded = true
        loaded.forEach { loc ->
            val cached = repository.loadCachedOrFallback(loc)
            snapshotsById[loc.id] = cached
            if (cached.isLive) {
                statusNotes[loc.id] = "Cached · ${formatEpochTime(cached.fetchedAtEpochMs)}"
            }
        }
        refreshAllLocations(checkGps = true)
    }

    LaunchedEffect(launchCityId, locationsLoaded) {
        val id = launchCityId ?: return@LaunchedEffect
        if (!locationsLoaded) return@LaunchedEffect
        val index = savedLocations.indexOfFirst { it.id == id }
        if (index >= 0) {
            openDetail = null
            showMap = false
            showTuningDrawer = false
            showUnits = false
            showSettings = false
            pagerState.scrollToPage(index)
            if (transitionState.isShowingLocations) transitionState.openFromCard(id)
        }
        onLaunchCityShown()
    }

    WidgetSync(prefs = prefs, locations = savedLocations, snapshots = snapshotsById)

    val safePage = pagerState.currentPage.coerceIn(0, savedLocations.lastIndex.coerceAtLeast(0))
    val activeLocation = savedLocations.getOrNull(safePage) ?: DefaultLocations.losAngeles
    val activeSnapshot = snapshotsById[activeLocation.id] ?: DefaultLocations.fallbackSnapshot(activeLocation)

    val activeCondition = demoOverride ?: activeSnapshot.current.condition
    val scene = remember(demoOverride, activeSnapshot) {
        demoOverride?.toSceneState(moonPhase = activeSnapshot.astronomy.moonPhase)
            ?: activeSnapshot.toSceneState()
    }

    val skyTransition = remember { Animatable(1f) }
    LaunchedEffect(activeCondition, activeLocation.id) {
        skyTransition.snapTo(0f)
        skyTransition.animateTo(1f, animationSpec = tween(durationMillis = 480))
    }

    WeatherBackHandler(
        transitionState = transitionState,
        isDrawerOpen = { showTuningDrawer },
        onCloseDrawer = { showTuningDrawer = false },
        onOpenDetail = {
            scope.launch { transitionState.openFromCard(activeLocation.id) }
        }
    )

    val statusBarPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    val accessibility = accessibilityStyle(prefs, rememberAnimatorDurationScale())
    SideEffect { transitionState.reduceMotion = accessibility.reduceMotion }
    val hdrLight = rememberHdrLight(
        isEnabled = prefs.hdrEnabled,
        scene = scene,
        isCovered = detailCovering || mapCovering || !transitionState.showDetailLayer
    )

    PixelWeatherTheme(typographyMode = prefs.typographyMode, increaseContrast = accessibility.increaseContrast) {
        CompositionLocalProvider(LocalAccessibilityStyle provides accessibility, LocalHdrLight provides hdrLight) {
        Box(modifier = Modifier.fillMaxSize()) {
            WeatherMorphHost(
                // Not drawn at all behind an open sheet or map, so the sky and rain cost no GPU time
                modifier = Modifier.visibleWhen { !detailCovering && !mapCovering },
                transitionState = transitionState,
                locations = savedLocations,
                snapshots = snapshotsById,
                activeLocation = activeLocation,
                useFahrenheit = prefs.useFahrenheit,
                pixelSizePx = prefs.pixelSizePx,
                tintAmount = prefs.tintAmount,
                onSelectLocation = { idx, locId ->
                    scope.launch {
                        pagerState.scrollToPage(idx.coerceIn(0, savedLocations.lastIndex.coerceAtLeast(0)))
                        transitionState.openFromCard(locId)
                    }
                },
                onEditLocations = edit@{ updated ->
                    if (!locationsLoaded) return@edit
                    val old = savedLocations
                    val page = LocationList.pageAfterChange(old, updated, pagerState.currentPage)
                    savedLocations = updated
                    (old.map { it.id } - updated.mapTo(HashSet()) { it.id }).forEach { id ->
                        snapshotsById.remove(id)
                        statusNotes.remove(id)
                    }
                    pagerState.requestScrollToPage(page)
                    scope.launch { repository.saveLocationList(updated) }
                },
                onSearch = repository::search,
                onSelectFahrenheit = { scope.launch { prefsRepo.setUseFahrenheit(it) } },
                onOpenUnits = { showUnits = true },
                onOpenSettings = { showSettings = true },
                onAddCity = { geo ->
                    val newId = geo.locationId
                    val existingIdx = savedLocations.indexOfFirst { it.id == newId }
                    if (existingIdx >= 0) {
                        scope.launch {
                            pagerState.scrollToPage(existingIdx)
                            transitionState.openFromCard(newId)
                        }
                    } else {
                        val nextOrder = (savedLocations.maxOfOrNull { it.sortOrder } ?: 0) + 1
                        val newLoc = SavedLocation(
                            id = newId,
                            name = if (geo.isAirport) shortAirportName(geo.name) else geo.name,
                            airportCode = geo.iata,
                            admin1 = geo.admin1,
                            country = geo.country,
                            latitude = geo.latitude,
                            longitude = geo.longitude,
                            timezoneId = geo.timezoneId,
                            isCurrentLocation = false,
                            sortOrder = nextOrder
                        )
                        val updated = savedLocations + newLoc
                        savedLocations = updated
                        snapshotsById[newId] = DefaultLocations.fallbackSnapshot(
                            newLoc,
                            WeatherCondition.PARTLY_CLOUDY_NIGHT
                        )
                        val newIndex = updated.lastIndex
                        scope.launch {
                            repository.upsertLocation(newLoc)
                            pagerState.scrollToPage(newIndex)
                            transitionState.openFromCard(newId)
                            refreshLocation(newLoc, checkGpsIfPermitted = false)
                        }
                    }
                },
                onOpenLab = { showTuningDrawer = true }
            ) { morphTProvider ->
                HoistedBackdropHost(
                    scene = scene,
                    pixelSizePx = prefs.pixelSizePx,
                    transitionProgress = skyTransition.value,
                    tintAmount = prefs.tintAmount,
                    isDark = true,
                    modifier = Modifier.fillMaxSize(),
                    isPaused = detailCovering || mapCovering,
                    scrollableContent = {
                        // White text over a bright daytime sky needs the sky turned down
                        if (accessibility.increaseContrast) {
                            Box(Modifier.fillMaxSize().background(Color(0xA6060B12)))
                        }
                        CompositionLocalProvider(LocalOverscrollFactory provides null) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize()
                            ) { pageIdx ->
                                val loc = savedLocations.getOrNull(pageIdx) ?: activeLocation
                                val snap = snapshotsById[loc.id] ?: DefaultLocations.fallbackSnapshot(loc)
                                val hourlyItems = demoOverride?.let { SampleWeatherData.hourlyFor(it) } ?: snap.hourly
                                val dailyItems = demoOverride?.let { SampleWeatherData.dailyFor(it) } ?: snap.daily
                                val note = statusNotes[loc.id] ?: if (snap.isLive) "Live" else "Cached"
                                val pageScrollState = rememberScrollState()
                                val pinLine = remember(pageScrollState) { CardPinLine { pageScrollState.value } }

                                CompositionLocalProvider(LocalCardPinLine provides pinLine) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .verticalScroll(state = pageScrollState, overscrollEffect = null)
                                        .onPlaced { pinLine.content = it }
                                        .padding(
                                            top = statusBarPad + 18.dp,
                                            bottom = navBarPad + 112.dp,
                                            start = 14.dp,
                                            end = 14.dp
                                        ),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                CollapsingWeatherHeader(
                                    snapshot = snap,
                                    demoOverride = demoOverride,
                                    useFahrenheit = prefs.useFahrenheit,
                                    scrollState = pageScrollState,
                                    pinLine = pinLine,
                                    placement = HeaderPlacement(
                                        windowHeightPx = LocalWindowInfo.current.containerSize.height,
                                        columnTop = statusBarPad + 18.dp,
                                        pinnedTop = statusBarPad + 6.dp,
                                        bottomCover = navBarPad + 112.dp,
                                        skyTop = statusBarPad
                                    )
                                )

                                HourlyForecastCard(
                                    selectedTab = forecastTab,
                                    onSelectTab = { forecastTab = it },
                                    onOpenDetail = { openDetail = DetailRequest(forecastTab.detailMetric) },
                                    items = hourlyItems,
                                    useFahrenheit = prefs.useFahrenheit,
                                    windUnit = prefs.windUnit
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                TenDayForecastCard(
                                    selectedTab = forecastTab,
                                    onOpenDay = { openDetail = DetailRequest(forecastTab.detailMetric, it) },
                                    items = dailyItems,
                                    useFahrenheit = prefs.useFahrenheit,
                                    windUnit = prefs.windUnit,
                                    units = prefs.unitFormat()
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                WeatherMapCard(
                                    location = loc,
                                    layer = WeatherMapLayer.PRECIPITATION,
                                    prefs = prefs,
                                    snapshot = snap,
                                    onClick = {
                                        mapLayer = WeatherMapLayer.PRECIPITATION
                                        showMap = true
                                    },
                                    modifier = Modifier.fillMaxWidth().height(200.dp).cutUnderPinnedHeader(16.dp)
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                WeatherBentoGrid(
                                    metrics = snap.current,
                                    astronomy = snap.astronomy,
                                    airQuality = snap.airQuality,
                                    useFahrenheit = prefs.useFahrenheit,
                                    windUnit = prefs.windUnit,
                                    units = prefs.unitFormat(),
                                    normals = detailStore.todaysNormals(snap.location),
                                    normalsLoading = detailStore.isLoadingClimate(snap.location),
                                    onAveragesShown = { detailStore.requestClimate(snap.location) },
                                    averagesKey = snap.location to snap.fetchedAtEpochMs,
                                    todayHighC = snap.current.highC.toFloat().takeIf { snap.fetchedAtEpochMs > 0L },
                                    isSouthernHemisphere = loc.latitude < 0.0,
                                    onOpenDetail = { openDetail = DetailRequest(it) }
                                )

                                Spacer(modifier = Modifier.height(12.dp))
                                ReportIssueCard()
                                Spacer(modifier = Modifier.height(20.dp))
                                OpenInMapsRow(loc)
                                Spacer(modifier = Modifier.height(20.dp))

                                    Text(
                                        text = if (demoOverride != null) {
                                            "Demo Preview · ${demoOverride?.displayName}  ·  Tap Live in Lab"
                                        } else if (isRefreshing) {
                                            "Updating from Open-Meteo…"
                                        } else {
                                            "Open-Meteo · SunCalc · $note"
                                        },
                                        style = PixelTheme.typography.caption.copy(
                                            color = if (accessibility.increaseContrast) {
                                                PixelWeatherPalette.TextMuted
                                            } else {
                                                Color(0x99DDE7F2)
                                            }
                                        ),
                                        textAlign = TextAlign.Center
                                    )
                                }
                                }
                            }
                        }
                    },
                    overlayChrome = {
                        // Top status-bar gradient scrim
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

                        // Bottom vignette
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(navBarPad + 100.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color(0x2E0B131C))
                                    )
                                )
                        )

                        // Floating page-dot capsule above a level 3-button circular Liquid Glass dock
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(
                                    start = 24.dp,
                                    end = 24.dp,
                                    bottom = navBarPad + 12.dp
                                )
                                .graphicsLayer {
                                    alpha = (1f - morphTProvider() * 2.5f).coerceIn(0f, 1f)
                                }
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .padding(bottom = 10.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        if (accessibility.reduceTransparency) Color(0xFF0B131C) else Color(0x880B131C)
                                    )
                                    .border(0.5.dp, Color(0x38FFFFFF), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                                    .clearAndSetSemantics {
                                        contentDescription =
                                            "City ${safePage + 1} of ${savedLocations.size}, ${activeLocation.name}"
                                    }
                            ) {
                                savedLocations.forEachIndexed { idx, loc ->
                                    val isCurrent = idx == safePage
                                    val tint = when {
                                        isCurrent -> Color(0xFFF6FAFF)
                                        accessibility.increaseContrast -> Color(0xB3DDE7F2)
                                        else -> Color(0x66DDE7F2)
                                    }
                                    if (loc.isCurrentLocation) {
                                        PixelTinyIcon(
                                            type = "nav",
                                            tint = tint,
                                            modifier = Modifier.size(10.dp)
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(if (isCurrent) 6.dp else 5.dp)
                                                .background(tint)
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(60.dp)
                            ) {
                                PixelLiquidGlassCircleButton(
                                    size = 60.dp,
                                    onClick = {
                                        mapLayer = null
                                        showMap = true
                                    },
                                    modifier = Modifier
                                        .align(Alignment.CenterStart)
                                        .semantics { contentDescription = "Weather map" }
                                ) {
                                    PixelTinyIcon(type = "map", modifier = Modifier.size(24.dp))
                                }

                                PixelLiquidGlassCircleButton(
                                    size = 60.dp,
                                    onClick = {
                                        demoOverride = null
                                        scope.launch {
                                            if (accessibility.reduceMotion) {
                                                pagerState.scrollToPage(0)
                                            } else {
                                                pagerState.animateScrollToPage(0)
                                            }
                                        }
                                        if (repository.locationProvider.hasLocationPermission()) {
                                            scope.launch {
                                                refreshAllLocations(checkGps = true)
                                            }
                                        } else {
                                            locationPermissionLauncher.launch(
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        }
                                    },
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .semantics { contentDescription = "My location and refresh" }
                                ) {
                                    PixelTinyIcon(type = "nav", modifier = Modifier.size(22.dp))
                                }

                                PixelLiquidGlassCircleButton(
                                    size = 60.dp,
                                    onClick = {
                                        scope.launch {
                                            transitionState.closeToLocations(activeLocation.id)
                                        }
                                    },
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .semantics { contentDescription = "Your cities" }
                                ) {
                                    PixelTinyIcon(type = "list", modifier = Modifier.size(24.dp))
                                }
                            }
                        }
                    }
                )
            }

            // Taps pass through the drawer to the cards under it, and it draws above the sheets
            LaunchedEffect(openDetail) {
                if (openDetail != null) showTuningDrawer = false
            }

            WeatherDetailHost(
                request = openDetail,
                snapshot = activeSnapshot,
                store = detailStore,
                prefs = prefs,
                prefsRepository = prefsRepo,
                onOpenWindMap = {
                    mapLayer = WeatherMapLayer.WIND
                    showMap = true
                },
                onDismiss = { openDetail = null },
                onCoveringChange = { detailCovering = it }
            )

            // Above the sheets: the wind sheet opens it too
            WeatherMapHost(
                visible = showMap,
                activeLocation = activeLocation,
                locations = savedLocations,
                snapshots = snapshotsById,
                prefs = prefs,
                initialLayer = mapLayer,
                onDismiss = { showMap = false },
                onCoveringChange = { mapCovering = it }
            )

            UnitsSheet(
                visible = showUnits,
                prefs = prefs,
                prefsRepository = prefsRepo,
                onDismiss = { showUnits = false }
            )

            AppSettingsSheet(
                visible = showSettings,
                prefs = prefs,
                prefsRepository = prefsRepo,
                scene = scene,
                onDismiss = { showSettings = false }
            )

            // Shader, Units & Font Lab drawer rendered ABOVE both detail & locations screens
            AnimatedVisibility(
                visible = showTuningDrawer,
                enter = if (accessibility.reduceMotion) {
                    fadeIn(tween(180))
                } else {
                    fadeIn(tween(180)) + slideInVertically { it / 2 }
                },
                exit = if (accessibility.reduceMotion) {
                    fadeOut(tween(140))
                } else {
                    fadeOut(tween(140)) + slideOutVertically { it / 2 }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 14.dp, end = 14.dp, bottom = navBarPad + 84.dp)
            ) {
                ShaderTuningSheet(
                    demoOverride = demoOverride,
                    onSelectLive = {
                        demoOverride = null
                        scope.launch { refreshAllLocations(checkGps = true) }
                    },
                    onSelectCondition = { demoOverride = it },
                    onRefresh = {
                        demoOverride = null
                        scope.launch { refreshAllLocations(checkGps = true) }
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
                    motionReducedBySystem = accessibility.reduceMotion && !prefs.reduceMotion,
                    onReduceTransparency = { scope.launch { prefsRepo.setReduceTransparency(it) } },
                    onReduceMotion = { scope.launch { prefsRepo.setReduceMotion(it) } },
                    onIncreaseContrast = { scope.launch { prefsRepo.setIncreaseContrast(it) } },
                    onClose = { showTuningDrawer = false }
                )
            }
        }
        }
    }
}

/** Own scope: opening or closing the city list must not recompose the whole showcase screen. */
private val ForecastTab.detailMetric: DetailMetric
    get() = when (this) {
        ForecastTab.CONDITIONS -> DetailMetric.CONDITIONS
        ForecastTab.PRECIPITATION -> DetailMetric.PRECIPITATION
        ForecastTab.WIND -> DetailMetric.WIND
    }

@Composable
private fun WeatherBackHandler(
    transitionState: WeatherTransitionState,
    isDrawerOpen: () -> Boolean,
    onCloseDrawer: () -> Unit,
    onOpenDetail: () -> Unit
) {
    BackHandler(enabled = isDrawerOpen() || transitionState.isShowingLocations) {
        if (isDrawerOpen()) onCloseDrawer() else onOpenDetail()
    }
}

@Composable
private fun HourlyForecastCard(
    selectedTab: ForecastTab,
    onSelectTab: (ForecastTab) -> Unit,
    onOpenDetail: () -> Unit,
    items: List<HourlyForecastItem>,
    useFahrenheit: Boolean,
    windUnit: WindUnit
) {
    val typo = PixelTheme.typography
    val tabTransition = updateTransition(targetState = selectedTab, label = "hourlyTab")
    val hourlyScrollState = rememberScrollState()

    PixelLiquidGlassCard(
        cornerRadius = 30.dp,
        participatesInWeatherPhysics = true,
        modifier = Modifier.fillMaxWidth()
    ) {
        PinnedCardColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            header = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                tabTransition.AnimatedContent(
                    transitionSpec = {
                        fadeIn(tween(300, easing = FastOutSlowInEasing)) togetherWith
                            fadeOut(tween(240, easing = FastOutSlowInEasing)) using
                            SizeTransform(clip = false)
                    },
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) { tab ->
                    val headerIcon = when (tab) {
                        ForecastTab.CONDITIONS -> "cloud"
                        ForecastTab.PRECIPITATION -> "drop"
                        ForecastTab.WIND -> "wind"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PixelTinyIcon(
                            type = headerIcon,
                            tint = PixelWeatherPalette.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (tab == ForecastTab.CONDITIONS) {
                                "${tab.title} / °${if (useFahrenheit) "F" else "C"}"
                            } else {
                                tab.title
                            },
                            style = typo.heading.copy(
                                fontSize = 14.sp,
                                lineHeight = 18.sp,
                                color = PixelWeatherPalette.TextSecondary
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                }

                PixelLiquidGlassSegmentedPill(
                    selectedIndex = selectedTab.ordinal,
                    onSelect = { onSelectTab(ForecastTab.entries[it]) },
                    height = 38.dp,
                    modifier = Modifier.width(132.dp),
                    itemLabel = { ForecastTab.entries[it].title.replace(" · ", " and ") }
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
            }
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = PixelWeatherPalette.Divider, thickness = 1.dp)
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClickLabel = "open the details",
                        onClick = onOpenDetail
                    )
                    .horizontalScroll(hourlyScrollState),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items.forEach { item ->
                    val spoken = item.spoken(selectedTab, useFahrenheit, windUnit)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        // Its own stop for a screen reader, not one run-on line with the whole row
                        modifier = Modifier
                            .width(56.dp)
                            .semantics(mergeDescendants = true) {}
                            .clearAndSetSemantics { contentDescription = spoken }
                    ) {
                        Text(
                            text = item.time,
                            style = typo.caption.copy(color = PixelWeatherPalette.TextPrimary),
                            maxLines = 1
                        )
                        // Uneven on purpose: the pixel font leaves more room above the text below
                        // than under the time, so this puts the icon midway between the two.
                        Spacer(modifier = Modifier.height(9.dp))
                        PixelWeatherIcon(
                            kind = item.icon,
                            modifier = Modifier.size(30.dp)
                        )
                        Spacer(modifier = Modifier.height(7.dp))
                        // Fixed height keeps HourlyForecastCard stationary across Conditions / Precip / Wind
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            tabTransition.AnimatedContent(
                                transitionSpec = {
                                    fadeIn(tween(300, easing = FastOutSlowInEasing)) togetherWith
                                        fadeOut(tween(240, easing = FastOutSlowInEasing)) using
                                        SizeTransform(clip = false)
                                },
                                contentAlignment = Alignment.Center
                            ) { tab ->
                                when (tab) {
                                    ForecastTab.CONDITIONS -> {
                                        Text(
                                            text = formatTemp(item.tempC, useFahrenheit),
                                            style = typo.metricValue
                                        )
                                    }
                                    ForecastTab.PRECIPITATION -> {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
                                    }
                                    ForecastTab.WIND -> {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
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
        }
    }
}

@Composable
private fun TenDayForecastCard(
    selectedTab: ForecastTab,
    onOpenDay: (dayOffset: Int) -> Unit,
    items: List<DailyForecastItem>,
    useFahrenheit: Boolean,
    windUnit: WindUnit,
    units: UnitFormat
) {
    val typo = PixelTheme.typography
    val tabTransition = updateTransition(targetState = selectedTab, label = "tenDayTab")
    val minLow = items.minOfOrNull { it.lowC } ?: 0
    val maxHigh = (items.maxOfOrNull { it.highC } ?: 1).coerceAtLeast(minLow + 1)
    val maxWind = (items.maxOfOrNull { it.windMaxMs } ?: 12).coerceAtLeast(10)

    // DotGothic16 draws its glyphs 0.056em below the middle of the line box; Inter is centred.
    val textLiftEm = if (typo.metricValue.fontFamily == typo.kicker.fontFamily) 0f else -0.056f

    PixelLiquidGlassCard(
        cornerRadius = 30.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        PinnedCardColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            header = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PixelTinyIcon(
                    type = "calendar",
                    tint = PixelWeatherPalette.TextMuted,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(7.dp))
                Text(
                    text = "10-DAY FORECAST",
                    style = typo.cardHeader,
                    modifier = Modifier.semantics { heading() }
                )
            }
            }
        ) {
            Spacer(modifier = Modifier.height(10.dp))

            items.forEachIndexed { idx, day ->
                if (idx > 0) {
                    HorizontalDivider(color = PixelWeatherPalette.Divider, thickness = 1.dp)
                }
                val spoken = day.spoken(selectedTab, useFahrenheit, windUnit, units)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .quietClickable { onOpenDay(idx) }
                        .clearAndSetSemantics {
                            role = Role.Button
                            contentDescription = spoken
                            onClick("open the details") {
                                onOpenDay(idx)
                                true
                            }
                        }
                        .padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = day.day,
                        style = typo.metricValueLarge,
                        modifier = Modifier
                            .shiftByEm(typo.metricValueLarge, textLiftEm)
                            .width(66.dp),
                        maxLines = 1
                    )

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        // The percentage has more empty space under it than the icon has above,
                        // so the pair moves down to sit on the row's centre line.
                        modifier = Modifier
                            .shiftByEm(typo.precipAccent, 0.1f)
                            .width(44.dp)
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

                    tabTransition.AnimatedContent(
                        transitionSpec = {
                            fadeIn(tween(300, easing = FastOutSlowInEasing)) togetherWith
                                fadeOut(tween(240, easing = FastOutSlowInEasing)) using
                                SizeTransform(clip = false)
                        },
                        modifier = Modifier.weight(1f)
                    ) { tab ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            when (tab) {
                                ForecastTab.CONDITIONS -> {
                                    Text(
                                        text = formatTemp(day.lowC, useFahrenheit),
                                        style = typo.metricValue.copy(color = PixelWeatherPalette.TextMuted),
                                        modifier = Modifier.shiftByEm(typo.metricValue, textLiftEm).width(36.dp),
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
                                        modifier = Modifier.shiftByEm(typo.metricValue, textLiftEm).width(36.dp),
                                        textAlign = TextAlign.End
                                    )
                                }
                                ForecastTab.PRECIPITATION -> {
                                    Text(
                                        text = units.precipAmount(day.precipMm.toFloat()),
                                        style = typo.metricValue.copy(color = PixelWeatherPalette.RainBlue),
                                        modifier = Modifier.shiftByEm(typo.metricValue, textLiftEm).width(62.dp),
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
                                        modifier = Modifier.shiftByEm(typo.caption, textLiftEm).width(74.dp),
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
    }
}

private fun HourlyForecastItem.spoken(tab: ForecastTab, useFahrenheit: Boolean, windUnit: WindUnit): String {
    val sky = icon.spokenName
    val reading = when (tab) {
        ForecastTab.CONDITIONS -> spokenTemp(formatTemp(tempC, useFahrenheit))
        ForecastTab.PRECIPITATION -> "$intensityLabel, $precipChancePct percent chance"
        ForecastTab.WIND -> "wind ${windUnit.formatSpeed(windMs.toFloat())}, gusts ${windUnit.formatSpeed(gustMs.toFloat())}"
    }
    return "$time, $sky, $reading"
}

private fun DailyForecastItem.spoken(
    tab: ForecastTab,
    useFahrenheit: Boolean,
    windUnit: WindUnit,
    units: UnitFormat
): String {
    val reading = when (tab) {
        ForecastTab.CONDITIONS -> "low ${spokenTemp(formatTemp(lowC, useFahrenheit))}, " +
            "high ${spokenTemp(formatTemp(highC, useFahrenheit))}"
        ForecastTab.PRECIPITATION -> units.precipAmount(precipMm.toFloat())
        ForecastTab.WIND -> "wind ${windUnit.formatSpeedValue(windMinMs.toFloat())} to " +
            windUnit.formatSpeed(windMaxMs.toFloat())
    }
    val kind = if (isSnow) "snow" else "rain"
    return "$day, ${icon.spokenName}, $precipChancePct percent chance of $kind, $reading"
}

private val HourlyIconKind.spokenName: String
    get() = when (this) {
        HourlyIconKind.SUN -> "sunny"
        HourlyIconKind.PARTLY_CLOUDY_NIGHT -> "partly cloudy"
        HourlyIconKind.CLOUDY -> "cloudy"
        HourlyIconKind.LIGHT_RAIN -> "light rain"
        HourlyIconKind.MOD_RAIN -> "rain"
        HourlyIconKind.HEAVY_RAIN -> "heavy rain"
        HourlyIconKind.THUNDERSTORM -> "thunderstorm"
        HourlyIconKind.SNOW -> "snow"
        HourlyIconKind.FOG -> "fog"
        HourlyIconKind.CLEAR_NIGHT -> "clear"
    }

/** Moves an element vertically by a fraction of [style]'s font size, without affecting layout. */
private fun Modifier.shiftByEm(style: TextStyle, em: Float): Modifier =
    offset { IntOffset(0, (style.fontSize.toPx() * em).roundToInt()) }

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
    motionReducedBySystem: Boolean,
    onReduceTransparency: (Boolean) -> Unit,
    onReduceMotion: (Boolean) -> Unit,
    onIncreaseContrast: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val typo = PixelTheme.typography
    val accessibility = LocalAccessibilityStyle.current
    // Scrolls when the switches do not fit above the dock
    val maxHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } * 0.74f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .clip(RoundedCornerShape(30.dp))
            .background(if (accessibility.reduceTransparency || accessibility.increaseContrast) Color(0xFF111A24) else Color(0xEC111A24))
            .border(1.dp, Color(if (accessibility.increaseContrast) 0xC8FFFFFF else 0x4AFFFFFF), RoundedCornerShape(30.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SHADER, UNITS & FONT LAB",
                    style = typo.cardHeader,
                    modifier = Modifier.semantics { heading() }
                )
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
                                .selectable(selected = active, role = Role.RadioButton) { onSelectTypography(mode) }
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
                    Text(text = "Glass Opacity", style = typo.caption)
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

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "ACCESSIBILITY",
                    style = typo.cardHeader,
                    modifier = Modifier.semantics { heading() }
                )
                PixelSwitchRow("Reduce Transparency", prefs.reduceTransparency, onReduceTransparency)
                PixelSwitchRow(
                    label = "Reduce Motion",
                    checked = prefs.reduceMotion || motionReducedBySystem,
                    onCheckedChange = onReduceMotion,
                    note = if (motionReducedBySystem) "On: the system has animations removed" else null
                )
                PixelSwitchRow("Increase Contrast", prefs.increaseContrast, onIncreaseContrast)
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
            .selectable(selected = active, role = Role.Button, onClick = onClick)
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
            .semantics {
                contentDescription = "Glass transparency"
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { target ->
                    onValueChange(target.coerceIn(0f, 1f))
                    true
                }
            }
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
