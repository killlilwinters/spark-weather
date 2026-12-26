package com.sparkweather.app

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.sparkweather.core.data.SearchResults
import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.GeocodingResult
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.model.WeatherSnapshot
import com.sparkweather.core.shaders.LocalHdrLight
import com.sparkweather.core.shaders.rememberCitySkies
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Card <-> fullscreen flight state.
 *
 * Every animated value is a plain float state that is written synchronously (by the finger while
 * pinching, by ONE spring while settling) and read only from draw / graphicsLayer lambdas, so a
 * moving frame never recomposes or relayouts anything.
 */
@Stable
internal class WeatherTransitionState(initialCityId: String = DefaultLocations.MY_LOCATION_ID) {
    // Discrete state. Flips at most twice per transition.
    var isShowingLocations by mutableStateOf(false)
        private set
    var activeCityId by mutableStateOf(initialCityId)
        private set
    var isPinching by mutableStateOf(false)
        private set
    /** True from the first pinch/flight frame until the spring has fully settled. */
    var inMotion by mutableStateOf(false)
        private set

    val showLocationsLayer by derivedStateOf { isShowingLocations || inMotion }
    val showDetailLayer by derivedStateOf { !isShowingLocations || inMotion }

    /** 0 = fullscreen detail, 1 = settled in the city card. May overshoot 1 slightly. */
    var morphT by mutableFloatStateOf(0f)
        private set
    var pinchScale by mutableFloatStateOf(1f)
        private set
    var pinchOffsetX by mutableFloatStateOf(0f)
        private set
    var pinchOffsetY by mutableFloatStateOf(0f)
        private set
    var pinchRotationDeg by mutableFloatStateOf(0f)
        private set

    /** Reduce Motion: the list and the city cross-fade where they are, with nothing flying. */
    var reduceMotion = false

    /** True while such a cross-fade is running. */
    var isFading by mutableStateOf(false)
        private set

    // Plain layout data: written during layout, read while drawing, never observed.
    private val cardBounds = HashMap<String, Rect>()
    var viewport: Size = Size.Zero
    var fallbackRect: Rect = Rect.Zero

    private var settleJob: Job? = null
    private var settleToken = 0

    // Release velocity, per millisecond
    private var lastPinchUptime = 0L
    private var velScale = 0f
    private var velX = 0f
    private var velY = 0f

    val targetRect: Rect get() = cardBounds[activeCityId] ?: fallbackRect

    fun setCardBounds(cityId: String, rect: Rect?) {
        if (rect == null) cardBounds.remove(cityId) else cardBounds[cityId] = rect
    }

    /** Fades the detail dock / dims the city list: follows both the pinch and the flight. */
    fun chromeProgress(): Float =
        maxOf(morphT, (1f - pinchScale) / 0.35f).coerceIn(0f, 1f)

    suspend fun closeToLocations(cityId: String) {
        activeCityId = cityId
        settle(toCard = true, initialVelocity = 0f, spec = FlightSpring)
    }

    suspend fun openFromCard(cityId: String) {
        // Redirecting to another city mid-flight: that card is still sitting in its slot
        if (cityId != activeCityId) morphT = 1f
        activeCityId = cityId
        settle(toCard = false, initialVelocity = 0f, spec = FlightSpring)
    }

    fun canBeginPinch(): Boolean = !isShowingLocations && morphT < 0.35f

    fun beginPinch(cityId: String, uptimeMillis: Long) {
        settleToken++
        settleJob?.cancel()
        settleJob = null
        if (!inMotion) activeCityId = cityId
        lastPinchUptime = uptimeMillis
        velScale = 0f
        velX = 0f
        velY = 0f
        isPinching = true
        inMotion = true
    }

    /**
     * Similarity transform of the view about the finger centroid, so the pixels under the fingers
     * stay under the fingers. No coroutine, no allocation.
     */
    fun pinchBy(scaleMul: Float, prevCentroid: Offset, centroid: Offset, dDeg: Float, uptimeMillis: Long) {
        val prevScale = pinchScale
        val nextScale = if (prevScale * scaleMul > 1f && scaleMul > 1f) {
            (prevScale * scaleMul.pow(0.35f)).coerceAtMost(1.12f) // rubber-band past fullscreen
        } else {
            (prevScale * scaleMul).coerceAtLeast(0.2f)
        }
        val f = nextScale / prevScale
        val rad = dDeg * DegToRad
        val cosA = cos(rad) * f
        val sinA = sin(rad) * f
        val homeX = viewport.width * 0.5f
        val homeY = viewport.height * 0.5f
        val relX = homeX + pinchOffsetX - prevCentroid.x
        val relY = homeY + pinchOffsetY - prevCentroid.y
        val nextX = centroid.x + relX * cosA - relY * sinA - homeX
        val nextY = centroid.y + relX * sinA + relY * cosA - homeY

        val dt = (uptimeMillis - lastPinchUptime).coerceIn(1L, 64L).toFloat()
        lastPinchUptime = uptimeMillis
        velScale = lerpFloat(velScale, (nextScale - prevScale) / dt, 0.45f)
        velX = lerpFloat(velX, (nextX - pinchOffsetX) / dt, 0.45f)
        velY = lerpFloat(velY, (nextY - pinchOffsetY) / dt, 0.45f)

        pinchScale = nextScale
        pinchOffsetX = nextX
        pinchOffsetY = nextY
        pinchRotationDeg += dDeg
        // Grabbed while still opening: melt the rest of the card morph into the pinch
        if (morphT > 0f) morphT = if (morphT < 0.01f) 0f else morphT * 0.6f
    }

    suspend fun finishPinch(uptimeMillis: Long) {
        isPinching = false
        if (uptimeMillis - lastPinchUptime > 60L) { // fingers rested before lifting
            velScale = 0f
            velX = 0f
            velY = 0f
        }
        val toCard = pinchScale + velScale * 110f < 0.8f
        val goalX = if (toCard) targetRect.center.x - viewport.width * 0.5f else 0f
        val goalY = if (toCard) targetRect.center.y - viewport.height * 0.5f else 0f
        val dx = goalX - pinchOffsetX
        val dy = goalY - pinchOffsetY
        val distSq = dx * dx + dy * dy
        val velocity = if (distSq < 64f) 0f else (velX * dx + velY * dy) * 1000f / distSq
        settle(
            toCard = toCard,
            initialVelocity = velocity.coerceIn(-2f, 7f),
            spec = if (toCard) FlightSpring else CancelSpring
        )
    }

    /** One spring (0 -> 1) drives scale, position, twist and morph in lockstep. */
    private suspend fun settle(toCard: Boolean, initialVelocity: Float, spec: AnimationSpec<Float>) {
        if (reduceMotion) {
            fade(toCard)
            return
        }
        isFading = false
        val token = ++settleToken
        settleJob?.cancel()
        isPinching = false
        isShowingLocations = toCard
        inMotion = true

        val t0 = morphT
        val scale0 = pinchScale
        val x0 = pinchOffsetX
        val y0 = pinchOffsetY
        val rot0 = pinchRotationDeg
        val rot1 = (rot0 / 360f).roundToInt() * 360f // untwist the short way round

        // Child job: a newer gesture cancels this flight without cancelling the caller
        coroutineScope {
            settleJob = launch {
                animate(0f, 1f, initialVelocity, spec) { u, _ ->
                    if (token != settleToken) return@animate
                    pinchRotationDeg = lerpFloat(rot0, rot1, u)
                    if (toCard) {
                        // The pinched pose stays put as the start pose; morphT flies it into the slot
                        morphT = lerpFloat(t0, 1f, u)
                    } else {
                        morphT = lerpFloat(t0, 0f, u).coerceAtLeast(0f)
                        pinchScale = lerpFloat(scale0, 1f, u)
                        pinchOffsetX = lerpFloat(x0, 0f, u)
                        pinchOffsetY = lerpFloat(y0, 0f, u)
                    }
                }
                if (token == settleToken) {
                    morphT = if (toCard) 1f else 0f
                    pinchScale = 1f
                    pinchOffsetX = 0f
                    pinchOffsetY = 0f
                    pinchRotationDeg = 0f
                    inMotion = false
                }
            }
        }
    }

    private suspend fun fade(toCard: Boolean) {
        val token = ++settleToken
        settleJob?.cancel()
        isPinching = false
        isShowingLocations = toCard
        isFading = true
        inMotion = true
        pinchScale = 1f
        pinchOffsetX = 0f
        pinchOffsetY = 0f
        pinchRotationDeg = 0f
        val from = morphT
        val goal = if (toCard) 1f else 0f
        coroutineScope {
            settleJob = launch {
                animate(from, goal, animationSpec = tween(FADE_MS)) { value, _ ->
                    if (token == settleToken) morphT = value
                }
                if (token == settleToken) {
                    morphT = goal
                    inMotion = false
                    isFading = false
                }
            }
        }
    }

    private companion object {
        const val FADE_MS = 180

        // Timed against the 60 fps reference capture: ~270 ms to the slot, about 1% overshoot
        val FlightSpring = spring(dampingRatio = 0.82f, stiffness = 380f, visibilityThreshold = 0.001f)
        val CancelSpring = spring(dampingRatio = 0.76f, stiffness = 420f, visibilityThreshold = 0.001f)
    }
}

@Composable
internal fun rememberWeatherTransitionState(
    initialCityId: String = DefaultLocations.MY_LOCATION_ID
): WeatherTransitionState = remember { WeatherTransitionState(initialCityId) }

/**
 * Hosts the city list and the fullscreen detail view.
 *
 * Both layers stay composed. The detail view and the flying card are recorded into
 * [GraphicsLayer]s, and one overlay draws them with the current flight transform. Transforming at
 * draw time (instead of with `Modifier.graphicsLayer`) matters: a moving layout layer makes Compose
 * re-dispatch `onGloballyPositioned` to every glass card below it on every frame, which re-records
 * them all and also feeds them wrong refraction origins.
 */
@Composable
internal fun WeatherMorphHost(
    transitionState: WeatherTransitionState,
    locations: List<SavedLocation>,
    snapshots: Map<String, WeatherSnapshot>,
    activeLocation: SavedLocation,
    useFahrenheit: Boolean,
    pixelSizePx: Float,
    tintAmount: Float = 0.5f,
    modifier: Modifier = Modifier,
    onSelectLocation: (Int, String) -> Unit,
    onEditLocations: (List<SavedLocation>) -> Unit,
    onSearch: (String) -> Flow<SearchResults>,
    onAddCity: (GeocodingResult) -> Unit,
    onSelectFahrenheit: (Boolean) -> Unit,
    onOpenUnits: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLab: () -> Unit,
    /** Returns when the detail view has nothing left to build, and the list can take its turn. */
    awaitDetailBuilt: suspend () -> Unit,
    /** The weather that the sky of a city's card shows. */
    sceneOf: (SavedLocation, WeatherSnapshot?) -> WeatherSceneState,
    /** True while a sheet lies over the list: its skies then stand still. */
    isListCovered: () -> Boolean,
    detailContent: @Composable (morphTProvider: () -> Float) -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val epochMinute = rememberEpochMinute()
    // Carries the sky's light while it flies
    val detailLayer = key(LocalHdrLight.current.layerEpoch) { rememberGraphicsLayer() }
    val cardLayer = key(LocalHdrLight.current.layerEpoch) { rememberGraphicsLayer() }
    val geometry = remember { FlightGeometry() }
    val citySkies = rememberCitySkies(
        isRunning = { transitionState.isShowingLocations && !isListCovered() },
        isMoving = { transitionState.inMotion || listState.isScrollInProgress }
    )
    val listSkies = remember(citySkies, sceneOf) { ListSkies(citySkies, sceneOf) }
    val currentActiveId = rememberUpdatedState(activeLocation.id)
    val onCardBoundsChanged = remember(transitionState) {
        { id: String, rect: Rect? -> transitionState.setCardBounds(id, rect) }
    }
    val chromeProgress = remember(transitionState) { { transitionState.chromeProgress() } }

    // Compose the city list and compile its glass shaders while the app is idle, hidden behind the
    // opaque detail view, so the first pinch does not pay for a cold mount.
    // One part per frame, and after the pages of the detail view, which are wanted first.
    var warmParts by remember { mutableIntStateOf(0) }
    var isWarmingUp by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(WarmUpDelayMs)
        while (warmParts < CityListPart.CARDS + locations.size) {
            // Opened early, it has everything already and keeps it
            if (!transitionState.showLocationsLayer) awaitDetailBuilt()
            withFrameNanos { }
            if (transitionState.showLocationsLayer) break
            warmParts++
        }
        warmParts = Int.MAX_VALUE
        repeat(WarmUpFrames) { withFrameNanos { } }
        isWarmingUp = false
    }
    val mountLocations by remember(transitionState) {
        derivedStateOf { warmParts > 0 || transitionState.showLocationsLayer }
    }
    // Opened before its time, it is all there at once
    val listParts = remember(transitionState) {
        { if (transitionState.showLocationsLayer) Int.MAX_VALUE else warmParts }
    }

    KeepActiveCardOnScreen(transitionState, listState, activeLocation.id, locations)

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { px ->
                val width = px.width.toFloat()
                transitionState.viewport = Size(width, px.height.toFloat())
                // Where the first card sits; used until the real card has been laid out
                val side = with(density) { CityCardSidePadding.toPx() }
                val top = with(density) { 118.dp.toPx() }
                transitionState.fallbackRect =
                    Rect(side, top, width - side, top + with(density) { CityCardHeight.toPx() })
            }
            // On the untransformed parent, so pinch coordinates never move with the view
            .twoFingerPinchToClose(transitionState, scope) { currentActiveId.value }
    ) {
        // Source of the flying card: bottom-most, exact slot size, never drawn in place
        Box(
            modifier = Modifier
                .placementZIndex { -2f }
                .clearAndSetSemantics { }
                .padding(horizontal = CityCardSidePadding)
                .fillMaxWidth()
                .height(CityCardHeight)
                .recordInto(cardLayer)
        ) {
            CityCardSummaryContent(
                location = activeLocation,
                snapshot = snapshots[activeLocation.id],
                useFahrenheit = useFahrenheit,
                epochMinute = epochMinute,
                pixelSizePx = pixelSizePx,
                skies = listSkies
            )
        }

        if (mountLocations) {
            SemanticsGate(
                isHidden = { !transitionState.showLocationsLayer },
                modifier = Modifier
                    .placementZIndex { 0f }
                    // Alpha only: the layer keeps its display lists and glass textures while hidden
                    .graphicsLayer {
                        alpha = if (transitionState.showLocationsLayer || isWarmingUp) 1f else 0f
                    }
            ) {
                WeatherLocationsScreen(
                    locations = locations,
                    snapshots = snapshots,
                    useFahrenheit = useFahrenheit,
                    epochMinute = epochMinute,
                    listState = listState,
                    pixelSizePx = pixelSizePx,
                    tintAmount = tintAmount,
                    isActive = { transitionState.isShowingLocations },
                    hiddenLocationId = {
                        if (transitionState.inMotion && !transitionState.isFading) transitionState.activeCityId else null
                    },
                    searchBarMorphProvider = { if (transitionState.isFading) 1f else transitionState.morphT },
                    skies = listSkies,
                    onCardBoundsChanged = onCardBoundsChanged,
                    onSelectLocation = onSelectLocation,
                    onEditLocations = onEditLocations,
                    onSearch = onSearch,
                    onAddCity = onAddCity,
                    onSelectFahrenheit = onSelectFahrenheit,
                    onOpenUnits = onOpenUnits,
                    onOpenSettings = onOpenSettings,
                    onOpenLab = onOpenLab,
                    parts = listParts
                )
            }
        }

        // Fullscreen detail: laid out at identity forever, drawn only through detailLayer.
        // It drops below the city list for hit-testing the moment the list becomes the destination.
        SemanticsGate(
            isHidden = { !transitionState.showDetailLayer },
            modifier = Modifier
                .placementZIndex { if (transitionState.isShowingLocations) -1f else 1f }
                .recordInto(detailLayer)
        ) {
            detailContent(chromeProgress)
        }

        // The only node invalidated by a moving frame. No pointer input: touches fall through it.
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .placementZIndex { 3f }
                .graphicsLayer { }
                .drawBehind { drawFlight(transitionState, geometry, detailLayer, cardLayer) }
        )
    }
}

/** Pose of the flying container, in root pixels. Reused every frame. */
private class FlightGeometry {
    var centerX = 0f
    var centerY = 0f
    var width = 0f
    var height = 0f
    var cornerPx = 0f

    fun update(state: WeatherTransitionState, slot: Rect, fullCornerPx: Float, cardCornerPx: Float) {
        val fullW = state.viewport.width
        val fullH = state.viewport.height
        val s = state.pinchScale
        val t = state.morphT
        val tSize = t.coerceIn(0f, 1f) // only the position overshoots, the card never shrinks
        centerX = lerpFloat(fullW * 0.5f + state.pinchOffsetX, slot.center.x, t)
        centerY = lerpFloat(fullH * 0.5f + state.pinchOffsetY, slot.center.y, t)
        width = lerpFloat(fullW * s, slot.width, tSize).coerceAtLeast(1f)
        height = lerpFloat(fullH * s, slot.height, tSize).coerceAtLeast(1f)
        val rounding = maxOf((1f - s) / 0.10f, t / 0.08f).coerceIn(0f, 1f)
        cornerPx = lerpFloat(fullCornerPx * s, cardCornerPx, tSize) * rounding
    }
}

private fun DrawScope.drawFlight(
    state: WeatherTransitionState,
    geometry: FlightGeometry,
    detailLayer: GraphicsLayer,
    cardLayer: GraphicsLayer
) {
    val slot = state.targetRect
    if (state.isFading) {
        detailLayer.resetPose()
        detailLayer.alpha = (1f - state.morphT).coerceIn(0f, 1f)
        drawLayer(detailLayer)
        cardLayer.alpha = 0f
        drawLayer(cardLayer)
        return
    }
    if (!state.inMotion || slot.width < 1f || size.width < 1f) {
        if (state.showDetailLayer) {
            detailLayer.resetPose()
            drawLayer(detailLayer)
        }
        // Stays in the render tree (fully transparent) so its display list is ready for take-off
        cardLayer.alpha = 0f
        drawLayer(cardLayer)
        return
    }

    geometry.update(state, slot, fullCornerPx = 40.dp.toPx(), cardCornerPx = CityCardCorner.toPx())
    val t = state.morphT.coerceIn(0f, 1f)

    // The list brightens as the view leaves it
    drawRect(color = Color.Black, alpha = 0.6f * (1f - state.chromeProgress()))

    // Translucent slate sheet left behind by the fading detail, collapsing up into the card
    val sheetAlpha = 0.62f * smoothStep(0.02f, 0.16f, t) * (1f - smoothStep(0.72f, 0.98f, t))
    if (sheetAlpha > 0.004f) {
        withTransform({
            translate(geometry.centerX, geometry.centerY)
            rotate(state.pinchRotationDeg, Offset.Zero)
        }) {
            drawRoundRect(
                color = SheetColor,
                topLeft = Offset(-geometry.width * 0.5f, -geometry.height * 0.5f),
                size = Size(geometry.width, geometry.height),
                cornerRadius = CornerRadius(geometry.cornerPx),
                alpha = sheetAlpha
            )
        }
    }

    // Both layers scale uniformly to the container width, pinned to its top edge and clipped by its
    // height: text is never squashed while the container changes aspect ratio.
    val detailAlpha = 1f - smoothStep(0.12f, 0.58f, t)
    if (detailAlpha > 0.004f) {
        // Rasterise once and reuse the texture for frames where only the transform changed
        detailLayer.compositingStrategy = CompositingStrategy.Offscreen
        detailLayer.applyPose(geometry, state.pinchRotationDeg, size.width, size.height, detailAlpha)
        drawLayer(detailLayer)
    }
    cardLayer.applyPose(geometry, state.pinchRotationDeg, slot.width, slot.height, smoothStep(0.04f, 0.42f, t))
    drawLayer(cardLayer)
}

private fun GraphicsLayer.applyPose(
    geometry: FlightGeometry,
    rotationDeg: Float,
    contentWidth: Float,
    contentHeight: Float,
    layerAlpha: Float
) {
    val scale = geometry.width / contentWidth
    val visibleHeight = geometry.height / scale
    val pivot = Offset(contentWidth * 0.5f, visibleHeight * 0.5f)
    pivotOffset = pivot
    scaleX = scale
    scaleY = scale
    rotationZ = rotationDeg
    translationX = geometry.centerX - pivot.x
    translationY = geometry.centerY - pivot.y
    alpha = layerAlpha
    setRoundRectOutline(
        topLeft = Offset.Zero,
        size = Size(contentWidth, visibleHeight.coerceAtMost(contentHeight)),
        cornerRadius = geometry.cornerPx / scale
    )
    clip = true
}

private fun GraphicsLayer.resetPose() {
    compositingStrategy = CompositingStrategy.Auto
    scaleX = 1f
    scaleY = 1f
    rotationZ = 0f
    translationX = 0f
    translationY = 0f
    alpha = 1f
    clip = false
}

/**
 * Records this node into [target] without drawing it in place. The content sits in its own render
 * node, so this records a single reference: content updates never re-run it.
 */
private fun Modifier.recordInto(target: GraphicsLayer): Modifier = this
    .graphicsLayer { }
    .drawWithContent { target.record { this@drawWithContent.drawContent() } }
    .graphicsLayer { }

/** zIndex read during placement, so flipping it costs a placement pass and no recomposition. */
private fun Modifier.placementZIndex(zIndex: () -> Float): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height) { placeable.place(0, 0, zIndex()) }
}

/** Hides a kept-alive layer from accessibility services. Isolates the state read to this scope. */
@Composable
private fun SemanticsGate(
    isHidden: () -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val gate = if (isHidden()) Modifier.clearAndSetSemantics { } else Modifier
    Box(modifier = modifier.fillMaxSize().then(gate)) { content() }
}

/** While the list is hidden, keeps the active city's card scrolled in so the flight has a real slot. */
@Composable
private fun KeepActiveCardOnScreen(
    transitionState: WeatherTransitionState,
    listState: LazyListState,
    activeId: String,
    locations: List<SavedLocation>
) {
    LaunchedEffect(transitionState, listState, activeId, locations) {
        val index = locations.indexOfFirst { it.id == activeId }
        if (index < 0) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
        snapshotFlow { transitionState.showLocationsLayer }.collect { isVisible ->
            if (isVisible) return@collect
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.key == activeId }
            val bottom = info.viewportEndOffset - info.afterContentPadding
            val fits = item != null && item.offset >= 0 && item.offset + item.size <= bottom
            // Item 0 is the "Weather" header; land one item early so the card is not under the clock
            if (!fits) listState.scrollToItem(index)
        }
    }
}

private fun Modifier.twoFingerPinchToClose(
    state: WeatherTransitionState,
    scope: CoroutineScope,
    activeCityId: () -> String
): Modifier = pointerInput(state) {
    val slopPx = 5.dp.toPx()
    awaitEachGesture {
        var idA = PointerId(-1L)
        var idB = PointerId(-1L)
        var hasPair = false
        var isPinch = false
        var isFinished = false
        var prevCentroid = Offset.Zero
        var prevSpan = 1f
        var prevAngle = 0f

        while (true) {
            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
            val uptime = event.changes[0].uptimeMillis
            val a = if (hasPair) event.pressedChange(idA) else event.firstPressedExcept(null)
            val b = if (hasPair) event.pressedChange(idB) else a?.let { event.firstPressedExcept(it.id) }

            if (!isFinished && a != null && b != null) {
                val centroid = (a.position + b.position) * 0.5f
                val dx = b.position.x - a.position.x
                val dy = b.position.y - a.position.y
                val span = hypot(dx, dy).coerceAtLeast(1f)
                val angle = atan2(dy, dx)

                if (!hasPair) {
                    hasPair = true
                    idA = a.id
                    idB = b.id
                    prevCentroid = centroid
                    prevSpan = span
                    prevAngle = angle
                } else if (!isPinch) {
                    val twistPx = abs(shortestAngleDelta(prevAngle, angle)) * span * 0.5f
                    if ((abs(span - prevSpan) > slopPx || twistPx > slopPx) && state.canBeginPinch()) {
                        isPinch = true
                        state.beginPinch(activeCityId(), uptime)
                        // Start from here, so crossing the slop does not make the view jump
                        prevCentroid = centroid
                        prevSpan = span
                        prevAngle = angle
                    }
                } else {
                    state.pinchBy(
                        scaleMul = span / prevSpan,
                        prevCentroid = prevCentroid,
                        centroid = centroid,
                        dDeg = shortestAngleDelta(prevAngle, angle) / DegToRad,
                        uptimeMillis = uptime
                    )
                    prevCentroid = centroid
                    prevSpan = span
                    prevAngle = angle
                }
            } else if (hasPair && !isFinished) {
                isFinished = true // one of the two fingers lifted
                if (isPinch) scope.launch { state.finishPinch(uptime) }
            }

            // Pager, scroll and buttons must not react to a pinch, nor to the last finger leaving it
            if (isPinch) for (i in event.changes.indices) event.changes[i].consume()
            if (!event.hasPressed()) break
        }
    }
}

private fun PointerEvent.pressedChange(id: PointerId): PointerInputChange? {
    for (i in changes.indices) if (changes[i].id == id && changes[i].pressed) return changes[i]
    return null
}

private fun PointerEvent.firstPressedExcept(id: PointerId?): PointerInputChange? {
    for (i in changes.indices) if (changes[i].id != id && changes[i].pressed) return changes[i]
    return null
}

private fun PointerEvent.hasPressed(): Boolean {
    for (i in changes.indices) if (changes[i].pressed) return true
    return false
}

private fun shortestAngleDelta(from: Float, to: Float): Float {
    var diff = to - from
    if (diff > PI.toFloat()) diff -= (2.0 * PI).toFloat()
    if (diff < -PI.toFloat()) diff += (2.0 * PI).toFloat()
    return diff
}

private fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

internal fun smoothStep(from: Float, to: Float, value: Float): Float {
    val x = ((value - from) / (to - from)).coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private const val DegToRad = (PI / 180.0).toFloat()
private const val WarmUpDelayMs = 900L
private const val WarmUpFrames = 12
private val SheetColor = Color(0xFF253243)
