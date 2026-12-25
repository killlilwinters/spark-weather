package com.sparkweather.app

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
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.app.detail.DetailStore
import com.sparkweather.app.detail.WeatherDetailHost
import com.sparkweather.app.detail.unitFormat
import com.sparkweather.app.detail.AppSettingsSheet
import com.sparkweather.app.detail.UnitsSheet
import com.sparkweather.app.detail.drawnAboveSheet
import com.sparkweather.app.detail.visibleWhen
import com.sparkweather.app.map.MapOrigin
import com.sparkweather.app.map.PrecipitationMapCard
import com.sparkweather.app.map.WeatherMapHost
import com.sparkweather.app.map.WindMapCard
import com.sparkweather.app.map.fadesBehindMap
import com.sparkweather.app.map.rememberMapMorph
import com.sparkweather.app.widget.WidgetSync
import com.sparkweather.core.data.PreferencesRepository
import com.sparkweather.core.data.WeatherRepository
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.designsystem.PixelWeatherIcon
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.designsystem.PixelWeatherTheme
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.DailyForecastItem
import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.DetailMetric
import com.sparkweather.core.model.DetailRequest
import com.sparkweather.core.model.ForecastTab
import com.sparkweather.core.model.HourlyForecastItem
import com.sparkweather.core.model.HourlyIconKind
import com.sparkweather.core.model.SampleWeatherData
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.TypographyMode
import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WeatherMapLayer
import com.sparkweather.core.model.WeatherSnapshot
import com.sparkweather.core.data.shortAirportName
import com.sparkweather.core.model.LocationList
import com.sparkweather.core.model.WindUnit
import com.sparkweather.core.model.formatTemp
import com.sparkweather.core.shaders.CardPinLine
import com.sparkweather.core.shaders.HoistedBackdropHost
import com.sparkweather.core.shaders.GlassTouchState
import com.sparkweather.core.shaders.PixelLiquidGlassControl
import com.sparkweather.core.shaders.PixelLiquidGlassPanel
import com.sparkweather.core.shaders.PixelLiquidGlassSlider
import com.sparkweather.core.shaders.RecordedBackdropProvider
import com.sparkweather.core.shaders.recordBackdropOnce
import com.sparkweather.core.shaders.trackGlassTouch
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.rememberGraphicsLayer
import com.sparkweather.core.shaders.LocalAccessibilityStyle
import com.sparkweather.core.shaders.LocalCardPinLine
import com.sparkweather.core.shaders.LocalHdrLight
import com.sparkweather.core.shaders.PinnedCardColumn
import com.sparkweather.core.shaders.PixelLiquidGlassCard
import com.sparkweather.core.shaders.PixelLiquidGlassCircleButton
import com.sparkweather.core.shaders.PixelLiquidGlassSegmentedPill
import kotlinx.coroutines.coroutineScope
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.drop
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
    val mapMorph = rememberMapMorph()
    val dockMapOrigin = remember { MapOrigin(30.dp) }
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
    // Offered after the list has opened a city, until the page is touched, as on the iPhone
    var isBackShown by remember { mutableStateOf(false) }
    LaunchedEffect(transitionState) {
        snapshotFlow { transitionState.isShowingLocations }.drop(1).collect { isBackShown = !it }
    }

    SideEffect { transitionState.reduceMotion = accessibility.reduceMotion }
    val hdrLight = rememberHdrLight(
        isEnabled = prefs.hdrEnabled,
        scene = scene,
        isCovered = detailCovering || mapCovering || !transitionState.showDetailLayer
    )

    val appLayer = key(hdrLight.layerEpoch) { rememberGraphicsLayer() }
    // A texture: every piece of glass in the drawer samples it without replaying the app below
    remember(appLayer) { appLayer.compositingStrategy = CompositingStrategy.Offscreen }

    PixelWeatherTheme(typographyMode = prefs.typographyMode, increaseContrast = accessibility.increaseContrast) {
        CompositionLocalProvider(LocalAccessibilityStyle provides accessibility, LocalHdrLight provides hdrLight) {
        Box(modifier = Modifier.fillMaxSize()) {
            WeatherMorphHost(
                // Not drawn at all behind an open map and only above an open sheet, where it stands
                // still, so the sky and rain cost no GPU time
                modifier = Modifier
                    .visibleWhen { !mapCovering }
                    .drawnAboveSheet(statusBarPad) { detailCovering }
                    // A screen reader stays in the sheet
                    .then(if (detailCovering) Modifier.clearAndSetSemantics {} else Modifier)
                    // Both screens at once, so the drawer's glass stays right while one turns into the other
                    .then(if (showTuningDrawer) Modifier.recordBackdropOnce(appLayer) else Modifier),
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
                    isPaused = detailCovering || mapCovering || !transitionState.showDetailLayer,
                    scrollableContent = {
                        // White text over a bright daytime sky needs the sky turned down
                        if (accessibility.increaseContrast) {
                            Box(Modifier.fillMaxSize().background(Color(0xA6060B12)))
                        }
                        CompositionLocalProvider(LocalOverscrollFactory provides null) {
                            HorizontalPager(
                                state = pagerState,
                                modifier = Modifier.fillMaxSize().onTouch { isBackShown = false }
                            ) { pageIdx ->
                                val loc = savedLocations.getOrNull(pageIdx) ?: activeLocation
                                val snap = snapshotsById[loc.id] ?: DefaultLocations.fallbackSnapshot(loc)
                                val hourlyItems = demoOverride?.let { SampleWeatherData.hourlyFor(it) } ?: snap.hourly
                                val dailyItems = demoOverride?.let { SampleWeatherData.dailyFor(it) } ?: snap.daily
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
                                            bottom = Dock.cover(navBarPad),
                                            start = CardSide,
                                            end = CardSide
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
                                        bottomCover = Dock.cover(navBarPad),
                                        skyTop = statusBarPad
                                    )
                                )

                                // All but the header makes way for the map
                                Column(
                                    modifier = Modifier.fadesBehindMap(mapMorph),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                HourlyForecastCard(
                                    selectedTab = forecastTab,
                                    onSelectTab = { forecastTab = it },
                                    onOpenDetail = { openDetail = DetailRequest(forecastTab.detailMetric) },
                                    hours = hourlyItems,
                                    sunEvents = if (demoOverride == null) snap.sunEvents else emptyList(),
                                    timezoneId = snap.location.timezoneId,
                                    useFahrenheit = prefs.useFahrenheit,
                                    windUnit = prefs.windUnit
                                )

                                Spacer(modifier = Modifier.height(CardGap))

                                TenDayForecastCard(
                                    selectedTab = forecastTab,
                                    onOpenDay = { openDetail = DetailRequest(forecastTab.detailMetric, it) },
                                    items = dailyItems,
                                    nowC = demoOverride?.defaultTempC ?: snap.current.tempC,
                                    timezoneId = snap.location.timezoneId,
                                    useFahrenheit = prefs.useFahrenheit,
                                    windUnit = prefs.windUnit,
                                    units = prefs.unitFormat()
                                )

                                Spacer(modifier = Modifier.height(CardGap))

                                if (forecastTab == ForecastTab.WIND) {
                                    WindMapCard(loc, prefs, snap) {
                                        mapMorph.from(it)
                                        mapLayer = WeatherMapLayer.WIND
                                        showMap = true
                                    }
                                } else {
                                    PrecipitationMapCard(
                                        location = loc,
                                        locations = savedLocations,
                                        prefs = prefs,
                                        snapshot = snap,
                                        morph = mapMorph,
                                        onOpen = {
                                            mapMorph.from(it)
                                            mapLayer = WeatherMapLayer.PRECIPITATION
                                            showMap = true
                                        }
                                    )
                                }

                                Spacer(modifier = Modifier.height(CardGap))

                                WeatherBentoGrid(
                                    metrics = snap.current,
                                    astronomy = snap.astronomy,
                                    airQuality = snap.airQuality,
                                    daily = snap.daily,
                                    sunEvents = snap.sunEvents,
                                    timezoneId = snap.location.timezoneId,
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

                                    DataCredits(
                                        note = when {
                                            demoOverride != null ->
                                                "Demo Preview · ${demoOverride?.displayName}  ·  Tap Live in Lab"
                                            isRefreshing -> "Updating from Open-Meteo…"
                                            snap.isLive -> null
                                            else -> statusNotes[loc.id] ?: "Cached"
                                        }
                                    )
                                }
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

                        if (isBackShown) {
                            BackToCitiesButton(
                                onClick = { scope.launch { transitionState.closeToLocations(activeLocation.id) } },
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(start = BackButton.Side, top = statusBarPad + BackButton.Top)
                                    .graphicsLayer { alpha = (1f - morphTProvider() * 2.5f).coerceIn(0f, 1f) }
                            )
                        }

                        // Three pieces of glass in a row; the middle one shows the pages, as on the iPhone
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(start = Dock.Side, end = Dock.Side, bottom = Dock.bottom(navBarPad))
                                .graphicsLayer {
                                    alpha = (1f - morphTProvider() * 2.5f).coerceIn(0f, 1f)
                                }
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(Dock.Height)
                            ) {
                                PixelLiquidGlassCircleButton(
                                    size = Dock.Height,
                                    onClick = {
                                        mapMorph.from(dockMapOrigin)
                                        mapLayer = null
                                        showMap = true
                                    },
                                    modifier = dockMapOrigin.follow(Modifier)
                                        .align(Alignment.CenterStart)
                                        .semantics { contentDescription = "Weather map" }
                                ) {
                                    PixelTinyIcon(type = "map", modifier = Modifier.size(24.dp))
                                }

                                PixelLiquidGlassCircleButton(
                                    size = Dock.Height,
                                    width = Dock.pagesWidth(savedLocations, safePage),
                                    onClick = {
                                        demoOverride = null
                                        isBackShown = false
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
                                        .semantics {
                                            contentDescription = "City ${safePage + 1} of ${savedLocations.size}, " +
                                                "${activeLocation.name}. My location and refresh"
                                        }
                                ) {
                                    Dock.Pages(savedLocations, safePage)
                                }

                                PixelLiquidGlassCircleButton(
                                    size = Dock.Height,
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

            // The drawer would draw above whatever opens, and its glass shows only the screens below
            val isCovered = openDetail != null || showMap || showUnits
            LaunchedEffect(isCovered) {
                if (isCovered) showTuningDrawer = false
            }

            WeatherDetailHost(
                request = openDetail,
                snapshot = activeSnapshot,
                store = detailStore,
                prefs = prefs,
                prefsRepository = prefsRepo,
                onOpenWindMap = {
                    mapMorph.from(it)
                    mapLayer = WeatherMapLayer.WIND
                    showMap = true
                },
                onDismiss = { openDetail = null },
                onCoveringChange = { detailCovering = it }
            )

            // Above the sheets: the wind sheet opens it too
            WeatherMapHost(
                visible = showMap,
                morph = mapMorph,
                activeLocation = activeLocation,
                locations = savedLocations,
                snapshots = snapshotsById,
                prefs = prefs,
                initialLayer = mapLayer,
                onDismiss = { showMap = false },
                onReopen = { showMap = true },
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
                    .padding(start = 14.dp, end = 14.dp, bottom = Dock.bottom(navBarPad) + Dock.Height + 12.dp)
            ) {
                RecordedBackdropProvider(appLayer, prefs.pixelSizePx, prefs.tintAmount) {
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
}

/** The iPhone's margin beside the cards, and the gap between them. */
private val CardSide = 20.dp
internal val CardGap = 10.dp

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

    PixelLiquidGlassPanel(
        cornerRadius = 32.dp,
        // Its controls light up themselves
        touchGlow = false,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            // A touch between the controls must not reach the cards below
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } }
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabChip("Refresh", active = false, onClick = onRefresh)
                    LabChip("Done", active = true, onClick = onClose)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Sky Mode (Live or Bayer dissolve preview)", style = typo.caption)
                // Lazy, so that chips scrolled out of sight cost nothing
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    item(key = "live") {
                        LabChip(label = "Live", active = demoOverride == null, onClick = onSelectLive)
                    }
                    items(WeatherCondition.entries, key = { it.name }) { item ->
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
                LabSwitch(
                    labels = TypographyMode.entries.map { it.label },
                    selected = prefs.typographyMode.ordinal,
                    onSelect = { onSelectTypography(TypographyMode.entries[it]) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LabSwitch(
                    labels = listOf("°C", "°F"),
                    selected = if (prefs.useFahrenheit) 1 else 0,
                    onSelect = { onToggleTempUnit(it == 1) },
                    modifier = Modifier.width(104.dp)
                )
                LabSwitch(
                    labels = WindUnit.entries.map { it.label },
                    selected = prefs.windUnit.ordinal,
                    onSelect = { onSelectWindUnit(WindUnit.entries[it]) },
                    modifier = Modifier.width(186.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "Glass Opacity", style = typo.caption)
                    Text(text = "${(prefs.tintAmount * 100).roundToInt()}", style = typo.caption)
                }
                PixelLiquidGlassSlider(
                    value = prefs.tintAmount,
                    onValueChange = onTintAmountChange,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Glass transparency" }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Pixel Grid Size", style = typo.caption)
                LabSwitch(
                    labels = PixelSizes.map { "${it.toInt()}px" },
                    selected = PixelSizes.indexOf(prefs.pixelSizePx).coerceAtLeast(0),
                    onSelect = { onPixelSizeChange(PixelSizes[it]) },
                    modifier = Modifier.width(156.dp)
                )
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

private val PixelSizes = listOf(2f, 3f, 4f)

/** The segmented lens with words in it. */
@Composable
private fun LabSwitch(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    PixelLiquidGlassSegmentedPill(
        selectedIndex = selected,
        onSelect = onSelect,
        itemCount = labels.size,
        height = 34.dp,
        modifier = modifier,
        itemLabel = { labels[it] }
    ) { index, isSelected ->
        Text(
            text = labels[index],
            style = PixelTheme.typography.caption.copy(
                color = if (isSelected) Color.White else PixelWeatherPalette.TextMuted,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
            ),
            maxLines = 1
        )
    }
}

@Composable
private fun LabChip(label: String, active: Boolean, onClick: () -> Unit) {
    val touch = remember { GlassTouchState() }
    PixelLiquidGlassControl(
        touch = touch,
        customTint = if (active) Color(0xD92F86C4) else Color(0x4DB4C8DC),
        modifier = Modifier
            .trackGlassTouch(touch)
            .selectable(
                selected = active,
                interactionSource = null,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
    ) {
        Text(
            text = label,
            style = PixelTheme.typography.caption.copy(
                color = Color.White,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
            ),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
        )
    }
}

private val UpdatedTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun formatEpochTime(epochMs: Long): String = runCatching {
    Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(UpdatedTimeFormatter)
}.getOrDefault("--:--")
