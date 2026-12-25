package com.pixelweather.core.shaders

import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.pixelweather.core.model.WeatherSceneState
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Shared triple-layer hoisted rendering state (zero CPU readback, zero glass recursion):
 *  - [skyLowResLayer]: virtual pixel grid resolution (e.g. 540x1080 at 2px)
 *  - [skyBlurLayer]:   fixed compact 180x360 hardware-blurred sky (0.3ms constant cost!)
 *  - [sceneLayer]:     composited sky + scrollable foreground UI (cards, text, bars),
 *                      sampled by the floating bottom circular Liquid Glass dock buttons
 *                      so they genuinely magnify, bend & refract everything scrolling behind them!
 */
@Stable
class LiquidGlassBackdropState(
    val skyLowResLayer: GraphicsLayer,
    val skyBlurLayer: GraphicsLayer,
    val sceneLayer: GraphicsLayer,
    val pixelSizePx: Float,
    val tintAmount: Float,
    val isDark: Boolean
) {
    val lowResScale: Float get() = pixelSizePx
    var blurScaleX by mutableFloatStateOf(6f)
    var blurScaleY by mutableFloatStateOf(6f)
    var revision by mutableLongStateOf(0L)
    var rootOrigin by mutableStateOf(Offset.Zero)
}

val LocalGlassBackdrop = staticCompositionLocalOf<LiquidGlassBackdropState?> { null }

/** Live root-space bounds of one card. Mutated in place during layout; never observed by Compose. */
class CardWeatherBounds(var rectInRoot: Rect, var cornerRadiusPx: Float)

/**
 * Cards that rain and snow can land on. Deliberately plain, main-thread-only state: scrolling
 * rewrites bounds every frame, and [PixelPrecipitationOverlay] polls them while drawing, so no
 * snapshot invalidation is ever triggered.
 */
class WeatherCardBoundsRegistry {
    private val boundsByKey: MutableMap<Any, CardWeatherBounds> = LinkedHashMap()
    val cards: Map<Any, CardWeatherBounds> get() = boundsByKey

    /** Bumped only when a card is added or removed, not when one moves. */
    var structureVersion = 0
        private set

    fun register(cardKey: Any, bounds: CardWeatherBounds) {
        if (boundsByKey.put(cardKey, bounds) !== bounds) structureVersion++
    }

    fun unregister(cardKey: Any, bounds: CardWeatherBounds) {
        if (boundsByKey[cardKey] === bounds) {
            boundsByKey.remove(cardKey)
            structureVersion++
        }
    }
}

val LocalWeatherCardRegistry = staticCompositionLocalOf<WeatherCardBoundsRegistry?> { null }

@Composable
fun HoistedBackdropHost(
    scene: WeatherSceneState,
    pixelSizePx: Float,
    transitionProgress: Float,
    tintAmount: Float,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    scrollableContent: @Composable BoxScope.() -> Unit,
    overlayChrome: @Composable BoxScope.() -> Unit
) {
    val skyLowResLayer = rememberGraphicsLayer()
    val skyBlurLayer = rememberGraphicsLayer()
    val sceneLayer = rememberGraphicsLayer()
    val skyHolder = remember { WeatherSkyShaderHolder() }
    val weatherCardRegistry = remember { WeatherCardBoundsRegistry() }

    val blurComposeEffect = remember {
        RenderEffect.createBlurEffect(5.0f, 5.0f, Shader.TileMode.CLAMP).asComposeRenderEffect()
    }
    LaunchedEffect(skyBlurLayer, blurComposeEffect) {
        skyBlurLayer.renderEffect = blurComposeEffect
    }

    val safePx = pixelSizePx.coerceAtLeast(2f)
    val state = remember(skyLowResLayer, skyBlurLayer, sceneLayer, safePx, tintAmount, isDark) {
        LiquidGlassBackdropState(
            skyLowResLayer = skyLowResLayer,
            skyBlurLayer = skyBlurLayer,
            sceneLayer = sceneLayer,
            pixelSizePx = safePx,
            tintAmount = tintAmount,
            isDark = isDark
        )
    }

    val upscaleEffect = remember(safePx) {
        skyHolder.upscaleShader.setFloatUniform("uPixelSize", safePx)
        RenderEffect.createRuntimeShaderEffect(skyHolder.upscaleShader, "uLowRes")
            .asComposeRenderEffect()
    }

    val timeSecondsState = remember { mutableStateOf(0f) }
    val skyRevisionState = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var startNanos = -1L
        while (true) {
            withFrameNanos { frameNanos ->
                if (startNanos < 0L) startNanos = frameNanos
                timeSecondsState.value = (frameNanos - startNanos) / 1_000_000_000f
                skyRevisionState.longValue = frameNanos
                state.revision = frameNanos
            }
            delay(38L)
        }
    }

    var lastRecordedKey by remember { mutableStateOf("") }

    CompositionLocalProvider(
        LocalGlassBackdrop provides state,
        LocalWeatherCardRegistry provides weatherCardRegistry
    ) {
        Box(
            modifier = modifier.onGloballyPositioned { coords ->
                state.rootOrigin = coords.positionInRoot()
            }
        ) {
            // Recorded full scene (sky + scrollable cards/text/bars) — sibling BELOW overlayChrome
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        @Suppress("UNUSED_EXPRESSION")
                        state.revision
                        state.sceneLayer.record {
                            this@drawWithContent.drawContent()
                        }
                        drawLayer(state.sceneLayer)
                    }
            ) {
                // Layer 1: Low-res Bayer-dithered sky (30 Hz) + compact fixed 180x360 blur layer
                Spacer(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            renderEffect = upscaleEffect
                            clip = true
                        }
                        .drawBehind {
                            val skyRev = skyRevisionState.longValue
                            val key = "$skyRev|${scene.condition.ordinal}|$safePx|$transitionProgress|${size.width}|${size.height}"
                            if (key != lastRecordedKey) {
                                lastRecordedKey = key
                                val t = timeSecondsState.value
                                val gridW = ceil(size.width / safePx).toInt().coerceAtLeast(1)
                                val gridH = ceil(size.height / safePx).toInt().coerceAtLeast(1)
                                val blurW = 180
                                val blurH = 360
                                state.blurScaleX = size.width / blurW.toFloat()
                                state.blurScaleY = size.height / blurH.toFloat()

                                skyLowResLayer.record(
                                    density = this,
                                    layoutDirection = layoutDirection,
                                    size = IntSize(gridW, gridH)
                                ) {
                                    skyHolder.drawLowRes(
                                        drawScope = this,
                                        gridW = gridW.toFloat(),
                                        gridH = gridH.toFloat(),
                                        scene = scene,
                                        timeSeconds = t,
                                        transitionProgress = transitionProgress
                                    )
                                }

                                skyBlurLayer.record(
                                    density = this,
                                    layoutDirection = layoutDirection,
                                    size = IntSize(blurW, blurH)
                                ) {
                                    scale(
                                        scaleX = blurW.toFloat() / gridW.toFloat(),
                                        scaleY = blurH.toFloat() / gridH.toFloat(),
                                        pivot = Offset.Zero
                                    ) {
                                        drawLayer(skyLowResLayer)
                                    }
                                }
                            }

                            drawLayer(skyLowResLayer)
                        }
                )

                // Layer 2: Scrollable weather content (hero, Hourly, 10-Day, Bento cards)
                scrollableContent()
            }

            // Layer 3: 60 Hz precipitation. Kept OUT of the sceneLayer Box so its ticks never
            // re-record the 24 Hz sky or the cards.
            PixelPrecipitationOverlay(
                scene = scene,
                backdrop = state,
                registry = weatherCardRegistry,
                modifier = Modifier.matchParentSize()
            )

            // Layer 4: Floating chrome (dock circular buttons + tuning sheet) refracting sceneLayer
            overlayChrome()
        }
    }
}

/**
 * 1-tap high-DPI pixel quantizer wrapper for tall iOS-proportioned hero typography.
 */
@Composable
fun PixelQuantizedBox(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val backdrop = LocalGlassBackdrop.current
    val pixelSizePx = backdrop?.pixelSizePx ?: 2f
    val shader = remember { createPixelTextQuantizeShader() }
    val quantizeEffect = remember(pixelSizePx) {
        shader.setFloatUniform("uPixelSize", pixelSizePx)
        RenderEffect.createRuntimeShaderEffect(shader, "uContent").asComposeRenderEffect()
    }
    Box(
        modifier = modifier.graphicsLayer {
            renderEffect = quantizeEffect
            clip = false
        },
        content = content
    )
}

/**
 * Full refractive pixelated iOS 27 Liquid Glass surface (used for the floating dock
 * circular buttons with sampleFullScene = true, and the 3-tab capsule + lifted lens).
 */
@Composable
fun PixelLiquidGlassSurface(
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    sampleFullScene: Boolean = false,
    customBackdropLayer: GraphicsLayer? = null,
    customBackdropOffset: Offset? = null,
    customBackdropRootOrigin: Offset? = null,
    pixelSizePxOverride: Float? = null,
    tintAmountOverride: Float? = null,
    maxLumaSdrOverride: Float? = null,
    backdropRevision: Long = 0L,
    isClear: Boolean = true,
    isLiftedLens: Boolean = false,
    foldStrength: Float = 0.50f,
    dispersion: Float = 0.028f,
    pressProgress: Float = 0f,
    touchPos: Offset = Offset.Zero,
    visualOffset: Offset = Offset.Zero,
    customTint: Color = Color.Transparent,
    specularBoost: Float = 1.6f,
    blurScale: Float = 0.24f,
    isCompactPill: Boolean = true,
    content: @Composable BoxScope.() -> Unit = {}
) {
    val backdrop = LocalGlassBackdrop.current
    val density = LocalDensity.current.density
    val shader = remember { createPixelLiquidGlassShader() }
    var originInRoot by remember { mutableStateOf(Offset.Zero) }
    var sizePx by remember { mutableStateOf(Size.Zero) }

    val w = sizePx.width
    val h = sizePx.height
    val cornerRadiusPx = with(LocalDensity.current) { cornerRadius.toPx() }
    val tintAmount = tintAmountOverride ?: backdrop?.tintAmount ?: 0.5f
    val pixelSizePx = pixelSizePxOverride ?: backdrop?.pixelSizePx ?: 2f
    val isDark = backdrop?.isDark ?: true
    val maxLuma = maxLumaSdrOverride ?: if (isDark) 0.725f else 0.97f
    val tintArgb = customTint.toArgb()

    val cachedEffect = remember(
        w, h, density, pixelSizePx, cornerRadiusPx,
        isClear, isLiftedLens, foldStrength, dispersion, isDark, maxLuma,
        tintAmount, pressProgress, touchPos, tintArgb, specularBoost, blurScale, isCompactPill
    ) {
        if (w <= 2f || h <= 2f) {
            null
        } else {
            val heightDp = h / density
            val minSideDp = min(w, h) / density
            val maxRadiusPx = min(w, h) * 0.5f
            val radiusPx = cornerRadiusPx.coerceIn(0f, maxRadiusPx)
            val gradRadiusPx = min(radiusPx * (5f / 3f), maxRadiusPx)
            val ovalization = if (heightDp > 66f && !isCompactPill) 0.5f else 0f
            val rawBevelPx = if (isLiftedLens) radiusPx * 0.48f else radiusPx * 0.6f
            val bevelPx = if (heightDp < 44f || isLiftedLens) {
                min(rawBevelPx, minSideDp * 0.24f * density)
            } else {
                rawBevelPx
            }
            val resolvedTouch = if (touchPos == Offset.Zero) {
                Offset(w * 0.5f, h * 0.5f)
            } else {
                touchPos
            }

            shader.setFloatUniform("uSize", w, h)
            shader.setFloatUniform("uDensity", density)
            shader.setFloatUniform("uPixelSize", pixelSizePx)
            shader.setFloatUniform("uPreBlurred", 0f)
            shader.setFloatUniform("uRadiusPx", radiusPx)
            shader.setFloatUniform("uGradRadiusPx", gradRadiusPx)
            shader.setFloatUniform("uOvalization", ovalization)
            shader.setFloatUniform("uBevelPx", bevelPx.coerceAtLeast(1f))
            shader.setFloatUniform("uFoldStrength", foldStrength)
            shader.setFloatUniform("uIsLiftedLens", if (isLiftedLens) 1f else 0f)
            shader.setFloatUniform("uDispersion", dispersion)
            shader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
            shader.setFloatUniform("uIsClear", if (isClear) 1f else 0f)
            shader.setFloatUniform("uTintAmount", tintAmount)
            shader.setFloatUniform("uMaxLumaSDR", maxLuma)
            shader.setFloatUniform("uBleedAmount", 0f)
            shader.setFloatUniform("uPressProgress", pressProgress)
            shader.setFloatUniform("uTouchPos", resolvedTouch.x, resolvedTouch.y)
            shader.setFloatUniform("uSpecularBoost", specularBoost)
            shader.setFloatUniform("uBlurScale", blurScale)
            shader.setColorUniform("uCustomTint", tintArgb)

            RenderEffect.createRuntimeShaderEffect(shader, "uSharp").asComposeRenderEffect()
        }
    }

    Box(
        modifier = modifier.onGloballyPositioned { coords ->
            val newPos = coords.positionInRoot()
            if (newPos != originInRoot) originInRoot = newPos
            val newSize = Size(coords.size.width.toFloat(), coords.size.height.toFloat())
            if (newSize != sizePx) sizePx = newSize
        }
    ) {
        val hasSource = customBackdropLayer != null || backdrop != null
        if (hasSource && cachedEffect != null) {
            Spacer(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        renderEffect = cachedEffect
                        clip = false
                    }
                    .drawBehind {
                        if (customBackdropLayer == null) {
                            @Suppress("UNUSED_EXPRESSION")
                            backdrop?.revision
                        }
                        @Suppress("UNUSED_EXPRESSION")
                        backdropRevision
                        if (customBackdropLayer != null) {
                            if (customBackdropOffset != null) {
                                translate(left = -customBackdropOffset.x, top = -customBackdropOffset.y) {
                                    drawLayer(customBackdropLayer)
                                }
                            } else {
                                val rootRef = customBackdropRootOrigin ?: Offset.Zero
                                val dx = -(originInRoot.x + visualOffset.x - rootRef.x)
                                val dy = -(originInRoot.y + visualOffset.y - rootRef.y)
                                translate(left = dx, top = dy) {
                                    drawLayer(customBackdropLayer)
                                }
                            }
                        } else if (backdrop != null) {
                            val dx = -(originInRoot.x + visualOffset.x - backdrop.rootOrigin.x)
                            val dy = -(originInRoot.y + visualOffset.y - backdrop.rootOrigin.y)
                            translate(left = dx, top = dy) {
                                if (sampleFullScene) {
                                    // Draw full sky + scrollable foreground cards/text/bars at 1:1
                                    drawLayer(backdrop.sceneLayer)
                                } else {
                                    scale(
                                        scaleX = backdrop.lowResScale,
                                        scaleY = backdrop.lowResScale,
                                        pivot = Offset.Zero
                                    ) {
                                        drawLayer(backdrop.skyLowResLayer)
                                    }
                                }
                            }
                        }
                    }
            )
        }
        content()
    }
}

/**
 * ZERO-FBO fast pixelated Liquid Glass platter card.
 * Draws the shared 180x360 blurred sky scaled directly, then composites CARD_GLASS_OVERLAY_AGSL
 * (pixelated rounded silhouette + opposing +45°/-135° specular rims + dark inner flank contour)
 * with ZERO RenderEffect FBO allocations!
 *
 * While [participatesInWeatherPhysics] is true the card collects rain splashes, snow and glass
 * droplets. [weatherPhysicsKey] optionally identifies it in the [WeatherCardBoundsRegistry].
 */
@Composable
fun PixelLiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 30.dp,
    customTint: Color = Color(0x281B2936),
    specularBoost: Float = 1.0f,
    weatherPhysicsKey: Any? = null,
    participatesInWeatherPhysics: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    val backdrop = LocalGlassBackdrop.current
    val density = LocalDensity.current.density
    val cornerRadiusPx = with(LocalDensity.current) { cornerRadius.toPx() }
    val overlayShader = remember { createCardGlassOverlayShader() }
    val overlayBrush = remember(overlayShader) { ShaderBrush(overlayShader) }
    var originInRoot by remember { mutableStateOf(Offset.Zero) }
    var sizePx by remember { mutableStateOf(Size.Zero) }

    val weatherRegistry = LocalWeatherCardRegistry.current
    val autoPhysicsKey = remember { Any() }
    val physicsKey = weatherPhysicsKey ?: autoPhysicsKey
    val weatherBounds = remember { CardWeatherBounds(Rect.Zero, cornerRadiusPx) }
    DisposableEffect(weatherRegistry, physicsKey, participatesInWeatherPhysics, cornerRadiusPx) {
        weatherBounds.cornerRadiusPx = cornerRadiusPx
        if (participatesInWeatherPhysics) weatherRegistry?.register(physicsKey, weatherBounds)
        onDispose { weatherRegistry?.unregister(physicsKey, weatherBounds) }
    }

    val tintAmount = backdrop?.tintAmount ?: 0.5f
    val pixelSizePx = backdrop?.pixelSizePx ?: 2f
    val isDark = backdrop?.isDark ?: true
    val tintArgb = customTint.toArgb()

    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                val newPos = coords.positionInRoot()
                val newSize = Size(coords.size.width.toFloat(), coords.size.height.toFloat())
                if (newPos != originInRoot || newSize != sizePx) {
                    originInRoot = newPos
                    sizePx = newSize
                    weatherBounds.rectInRoot = Rect(newPos, newSize)
                }
            }
            .clip(RoundedCornerShape(cornerRadius))
            .drawBehind {
                if (backdrop != null && size.width > 2f && size.height > 2f) {
                    @Suppress("UNUSED_EXPRESSION")
                    backdrop.revision
                    val dx = -(originInRoot.x - backdrop.rootOrigin.x)
                    val dy = -(originInRoot.y - backdrop.rootOrigin.y)
                    translate(left = dx, top = dy) {
                        scale(
                            scaleX = backdrop.blurScaleX,
                            scaleY = backdrop.blurScaleY,
                            pivot = Offset.Zero
                        ) {
                            drawLayer(backdrop.skyBlurLayer)
                        }
                    }

                    overlayShader.setFloatUniform("uSize", size.width, size.height)
                    overlayShader.setFloatUniform("uDensity", density)
                    overlayShader.setFloatUniform("uPixelSize", pixelSizePx)
                    overlayShader.setFloatUniform("uRadiusPx", cornerRadiusPx.coerceAtMost(min(size.width, size.height) * 0.5f))
                    overlayShader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)
                    overlayShader.setFloatUniform("uTintAmount", tintAmount)
                    overlayShader.setFloatUniform("uSpecularBoost", specularBoost)
                    overlayShader.setColorUniform("uCustomTint", tintArgb)
                    drawRect(brush = overlayBrush)
                }
            },
        content = content
    )
}

/**
 * Truly circular pixelated Liquid Glass dock button refracting the FULL scene (sky + scrolled
 * cards, text, icons, and bars!) with refined, dialed-down iOS 27 elastic hold-and-drag stretch.
 */
@Composable
fun PixelLiquidGlassCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 60.dp,
    isClear: Boolean = true,
    customBackdropLayer: GraphicsLayer? = null,
    customBackdropRootOrigin: Offset? = null,
    backdropRevision: Long = 0L,
    pixelSizePxOverride: Float? = null,
    tintAmountOverride: Float? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    // Dialed-down refined iOS 27 elastic stretch parameters
    val maxPullPx = with(density) { 14.dp.toPx() }
    val dragThresholdPx = with(density) { 6.dp.toPx() }
    val clickReleaseMaxPx = with(density) { 44.dp.toPx() }

    var isPressed by remember { mutableStateOf(false) }
    var lastTouch by remember { mutableStateOf(Offset.Zero) }
    var rawDrag by remember { mutableStateOf(Offset.Zero) }

    val targetPull = remember(rawDrag, maxPullPx) {
        val dist = hypot(rawDrag.x, rawDrag.y)
        if (dist < 0.001f) {
            Offset.Zero
        } else {
            val damped = maxPullPx * (1f - exp(-dist / (maxPullPx * 2.1f)))
            Offset(rawDrag.x / dist * damped, rawDrag.y / dist * damped)
        }
    }

    val refinedSpring = spring<Float>(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)
    val animPullX by animateFloatAsState(
        targetValue = targetPull.x,
        animationSpec = refinedSpring,
        label = "glassBtnPullX"
    )
    val animPullY by animateFloatAsState(
        targetValue = targetPull.y,
        animationSpec = refinedSpring,
        label = "glassBtnPullY"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMedium),
        label = "glassBtnPressScale"
    )
    val pressProg by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = tween(durationMillis = if (isPressed) 70 else 190),
        label = "glassBtnPressProg"
    )
    val glyphAlpha by animateFloatAsState(
        targetValue = if (isPressed) 0.56f else 1f,
        animationSpec = tween(durationMillis = if (isPressed) 24 else 90),
        label = "glassBtnGlyphAlpha"
    )

    val sx = (abs(animPullX) / maxPullPx).coerceIn(0f, 1.1f)
    val sy = (abs(animPullY) / maxPullPx).coerceIn(0f, 1.1f)
    val baseScale = 1f + 0.06f * pressScale
    val anisoX = (1f + 0.14f * sx - 0.05f * sy).coerceIn(0.92f, 1.18f)
    val anisoY = (1f + 0.14f * sy - 0.05f * sx).coerceIn(0.92f, 1.18f)
    val tPull = (hypot(animPullX, animPullY) / maxPullPx).coerceIn(0f, 1f)
    val transOffset = Offset(animPullX * 0.24f, animPullY * 0.24f)

    PixelLiquidGlassSurface(
        cornerRadius = size / 2,
        sampleFullScene = customBackdropLayer == null,
        customBackdropLayer = customBackdropLayer,
        customBackdropRootOrigin = customBackdropRootOrigin,
        backdropRevision = backdropRevision,
        pixelSizePxOverride = pixelSizePxOverride,
        tintAmountOverride = tintAmountOverride,
        maxLumaSdrOverride = 0.58f,
        isClear = isClear,
        isCompactPill = true,
        foldStrength = 0.30f + 0.45f * pressProg + 0.10f * tPull,
        dispersion = 0.045f * pressProg + 0.025f * tPull,
        pressProgress = (pressProg + 0.30f * tPull).coerceIn(0f, 1f),
        touchPos = lastTouch,
        visualOffset = transOffset,
        specularBoost = 1.0f + 0.45f * tPull,
        blurScale = 0.22f,
        customTint = Color(0x1C263442),
        modifier = modifier
            .size(size)
            .semantics {
                role = Role.Button
                this.onClick {
                    onClick()
                    true
                }
            }
            .graphicsLayer {
                scaleX = baseScale * anisoX
                scaleY = baseScale * anisoY
                translationX = transOffset.x
                translationY = transOffset.y
            }
            .pointerInput(onClick) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val pointerId = down.id
                    isPressed = true
                    lastTouch = downPos
                    rawDrag = Offset.Zero

                    var lastPos = downPos
                    var cancelled = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                            if (!change.pressed) {
                                lastPos = change.position
                                break
                            }
                            if (change.isConsumed) {
                                cancelled = true
                                break
                            }
                            lastPos = change.position
                            val delta = lastPos - downPos
                            lastTouch = Offset(
                                lastPos.x.coerceIn(0f, this.size.width.toFloat()),
                                lastPos.y.coerceIn(0f, this.size.height.toFloat())
                            )
                            rawDrag = delta
                            if (hypot(delta.x, delta.y) > dragThresholdPx) {
                                change.consume()
                            }
                        }

                        val releaseDist = hypot(lastPos.x - downPos.x, lastPos.y - downPos.y)
                        if (!cancelled && releaseDist < clickReleaseMaxPx) {
                            onClick()
                        }
                    } finally {
                        isPressed = false
                        rawDrag = Offset.Zero
                    }
                }
            }
    ) {
        // Keep the inner pixel icon un-stretched & un-sheared (PDF §4.4)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1f / anisoX
                    scaleY = 1f / anisoY
                    translationX = animPullX * 0.08f
                    translationY = animPullY * 0.08f
                    alpha = glyphAlpha
                },
            content = content
        )
    }
}

/**
 * Interactive pixelated Liquid Glass capsule (used for the Locations search bar and pill inputs).
 * Tracks press & finger drag on [PointerEventPass.Initial] without consuming events so nested
 * text fields and icon buttons retain normal focus, cursor, and tap handling.
 */
@Composable
fun PixelLiquidGlassCapsule(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    customBackdropLayer: GraphicsLayer? = null,
    customBackdropRootOrigin: Offset? = null,
    backdropRevision: Long = 0L,
    pixelSizePxOverride: Float? = null,
    enablePull: Boolean = true,
    tintAmountOverride: Float? = null,
    maxLumaSdr: Float = 0.46f,
    isClear: Boolean = true,
    customTint: Color = Color(0x36151F2A),
    content: @Composable BoxScope.() -> Unit
) {
    val density = LocalDensity.current
    val maxPullPx = with(density) { 8.dp.toPx() }

    var isPressed by remember { mutableStateOf(false) }
    var pressHold by remember { mutableStateOf(false) }
    var lastTouch by remember { mutableStateOf(Offset.Zero) }
    var rawDrag by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(isPressed) {
        if (isPressed) {
            pressHold = true
        } else if (pressHold) {
            delay(120L)
            pressHold = false
        }
    }

    val targetPull = remember(rawDrag, maxPullPx, enablePull) {
        if (!enablePull) {
            Offset.Zero
        } else {
            val dist = hypot(rawDrag.x, rawDrag.y)
            if (dist < 0.001f) {
                Offset.Zero
            } else {
                val damped = maxPullPx * (1f - exp(-dist / (maxPullPx * 2.2f)))
                Offset(rawDrag.x / dist * damped, rawDrag.y / dist * damped)
            }
        }
    }

    val pullSpring = spring<Float>(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium)
    val animPullX by animateFloatAsState(
        targetValue = targetPull.x,
        animationSpec = pullSpring,
        label = "glassCapsulePullX"
    )
    val animPullY by animateFloatAsState(
        targetValue = targetPull.y,
        animationSpec = pullSpring,
        label = "glassCapsulePullY"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.66f, stiffness = Spring.StiffnessMedium),
        label = "glassCapsulePressScale"
    )
    val glowActive = isPressed || pressHold
    val pressProg by animateFloatAsState(
        targetValue = if (glowActive) 1f else 0f,
        animationSpec = tween(durationMillis = if (glowActive) 60 else 200),
        label = "glassCapsulePressProg"
    )

    val sx = (abs(animPullX) / maxPullPx).coerceIn(0f, 1f)
    val sy = (abs(animPullY) / maxPullPx).coerceIn(0f, 1f)
    val baseScale = 1f + 0.025f * pressScale
    val anisoX = (1f + 0.035f * sx - 0.015f * sy).coerceIn(0.96f, 1.05f)
    val anisoY = (1f + 0.035f * sy - 0.015f * sx).coerceIn(0.96f, 1.05f)
    val transOffset = Offset(animPullX * 0.22f, animPullY * 0.22f)

    PixelLiquidGlassSurface(
        cornerRadius = cornerRadius,
        sampleFullScene = customBackdropLayer == null,
        customBackdropLayer = customBackdropLayer,
        customBackdropRootOrigin = customBackdropRootOrigin,
        backdropRevision = backdropRevision,
        pixelSizePxOverride = pixelSizePxOverride,
        tintAmountOverride = tintAmountOverride,
        maxLumaSdrOverride = maxLumaSdr,
        isClear = isClear,
        isCompactPill = true,
        foldStrength = 0.30f + 0.25f * pressProg,
        dispersion = 0.035f * pressProg,
        pressProgress = pressProg,
        touchPos = lastTouch,
        visualOffset = transOffset,
        specularBoost = 1.0f + 0.45f * pressProg,
        blurScale = 0.22f,
        customTint = customTint,
        modifier = modifier
            .graphicsLayer {
                scaleX = baseScale * anisoX
                scaleY = baseScale * anisoY
                translationX = transOffset.x
                translationY = transOffset.y
            }
            .pointerInput(enablePull) {
                awaitEachGesture {
                    val eventDown = awaitPointerEvent(pass = PointerEventPass.Initial)
                    val first = eventDown.changes.firstOrNull { it.pressed } ?: return@awaitEachGesture
                    val downPos = first.position
                    val pointerId = first.id
                    isPressed = true
                    lastTouch = Offset(
                        downPos.x.coerceIn(0f, size.width.toFloat()),
                        downPos.y.coerceIn(0f, size.height.toFloat())
                    )
                    rawDrag = Offset.Zero

                    try {
                        while (true) {
                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null || !change.pressed) {
                                break
                            }
                            val pos = change.position
                            lastTouch = Offset(
                                pos.x.coerceIn(0f, size.width.toFloat()),
                                pos.y.coerceIn(0f, size.height.toFloat())
                            )
                            rawDrag = if (enablePull) pos - downPos else Offset.Zero
                        }
                    } finally {
                        isPressed = false
                        rawDrag = Offset.Zero
                    }
                }
            }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1f / anisoX
                    scaleY = 1f / anisoY
                    translationX = animPullX * 0.08f
                    translationY = animPullY * 0.08f
                },
            content = content
        )
    }
}

/**
 * 3-tab pixelated Liquid Glass capsule pill matching iOS 27 _UILiquidLensView:
 *  - Recessed dark frosted pill track (0-FBO CARD_GLASS_OVERLAY_AGSL) + 3 icons are recorded
 *    into a tiny local [pillTrackLayer] — ZERO hole cut through the Hourly card to the moon!
 *  - The floating lifted glass lens thumb sits above [pillTrackLayer] and refracts/magnifies
 *    the pill well and icons cleanly underneath while sliding or dragging!
 */
@Composable
fun PixelLiquidGlassSegmentedPill(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    itemCount: Int = 3,
    modifier: Modifier = Modifier,
    height: Dp = 38.dp,
    content: @Composable (index: Int, isSelected: Boolean) -> Unit
) {
    val density = LocalDensity.current
    val backdrop = LocalGlassBackdrop.current
    val pillTrackLayer = rememberGraphicsLayer()
    val wellShader = remember { createCardGlassOverlayShader() }
    val wellBrush = remember(wellShader) { ShaderBrush(wellShader) }
    val wellTintArgb = Color(0x660D1620).toArgb()
    var lastTrackKey by remember { mutableStateOf("") }

    val currentSelected by rememberUpdatedState(selectedIndex)
    val currentOnSelect by rememberUpdatedState(onSelect)

    var isPressed by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(selectedIndex.toFloat()) }
    var touchLocalPos by remember { mutableStateOf(Offset.Zero) }

    val targetFraction = if (isDragging) dragFraction else selectedIndex.toFloat()
    val animFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (isDragging) {
            spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = 0.64f, stiffness = Spring.StiffnessMedium)
        },
        label = "lensThumbFraction"
    )
    val lensLift by animateFloatAsState(
        targetValue = if (isPressed || isDragging) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.60f, stiffness = Spring.StiffnessMedium),
        label = "lensLift"
    )
    val lensMotion = maxOf(
        abs(animFraction - selectedIndex.toFloat()).coerceIn(0f, 1f),
        lensLift
    )

    BoxWithConstraints(modifier = modifier.height(height)) {
        val totalW = maxWidth
        val pad = 3.dp
        val innerW = totalW - pad * 2
        val segW = innerW / itemCount
        val thumbHeight = height - pad * 2
        val padPx = with(density) { pad.toPx() }
        val innerWPx = with(density) { innerW.toPx() }
        val totalWPx = with(density) { totalW.toPx() }
        val segWPx = with(density) { segW.toPx() }
        val heightPx = with(density) { height.toPx() }
        val thumbHeightPx = with(density) { thumbHeight.toPx() }
        val dragSlopPx = with(density) { 4.dp.toPx() }
        val maxIdx = (itemCount - 1).coerceAtLeast(1)

        fun rawFractionFromX(xPx: Float): Float {
            return ((xPx - padPx) / innerWPx.coerceAtLeast(1f)) * itemCount - 0.5f
        }

        fun dampOvershoot(raw: Float): Float {
            val edgeMargin = padPx / segWPx.coerceAtLeast(1f)
            return when {
                raw < 0f -> (-edgeMargin * (1f - exp(raw * 1.6f))).coerceAtLeast(-edgeMargin)
                raw > maxIdx.toFloat() -> (maxIdx + edgeMargin * (1f - exp(-(raw - maxIdx) * 1.6f))).coerceAtMost(maxIdx + edgeMargin)
                else -> raw
            }
        }

        val activeDisplayIdx = animFraction.roundToInt().coerceIn(0, maxIdx)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(itemCount) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        val pointerId = down.id
                        isPressed = true
                        touchLocalPos = downPos
                        var hasDragged = false

                        val startRaw = rawFractionFromX(downPos.x).coerceIn(0f, maxIdx.toFloat())
                        val anchorFrac = currentSelected.toFloat()
                        val touchedActiveThumb = abs(startRaw - anchorFrac) < 0.65f
                        if (touchedActiveThumb) {
                            dragFraction = anchorFrac
                            isDragging = true
                        } else {
                            dragFraction = startRaw
                        }

                        var lastPos = downPos
                        var cancelled = false
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!change.pressed) {
                                    lastPos = change.position
                                    break
                                }
                                if (change.isConsumed) {
                                    cancelled = true
                                    break
                                }
                                lastPos = change.position
                                touchLocalPos = lastPos
                                val dx = lastPos.x - downPos.x
                                if (!hasDragged && abs(dx) > dragSlopPx) {
                                    hasDragged = true
                                    isDragging = true
                                }
                                if (isDragging) {
                                    change.consume()
                                    val raw = if (touchedActiveThumb) {
                                        anchorFrac + (lastPos.x - downPos.x) / segWPx.coerceAtLeast(1f)
                                    } else {
                                        rawFractionFromX(lastPos.x)
                                    }
                                    dragFraction = dampOvershoot(raw)
                                }
                            }

                            if (!cancelled) {
                                val finalIdx = if (hasDragged || isDragging) {
                                    dragFraction.roundToInt().coerceIn(0, maxIdx)
                                } else {
                                    (((lastPos.x - padPx) / innerWPx.coerceAtLeast(1f)) * itemCount)
                                        .toInt()
                                        .coerceIn(0, maxIdx)
                                }
                                currentOnSelect(finalIdx)
                            }
                        } finally {
                            isPressed = false
                            isDragging = false
                        }
                    }
                }
        ) {
            // 1. Recessed frosted pill track + icons recorded into tiny local pillTrackLayer
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(height / 2))
                    .drawWithContent {
                        val pxSize = backdrop?.pixelSizePx ?: 2f
                        val tintAmt = backdrop?.tintAmount ?: 0.5f
                        val trackKey = "$activeDisplayIdx|$pxSize|$tintAmt|${size.width}|${size.height}"
                        if (trackKey != lastTrackKey) {
                            lastTrackKey = trackKey
                            pillTrackLayer.record {
                                wellShader.setFloatUniform("uSize", size.width, size.height)
                                wellShader.setFloatUniform("uDensity", density.density)
                                wellShader.setFloatUniform("uPixelSize", pxSize)
                                wellShader.setFloatUniform("uRadiusPx", heightPx * 0.5f)
                                wellShader.setFloatUniform("uIsDark", 1f)
                                wellShader.setFloatUniform("uTintAmount", tintAmt)
                                wellShader.setFloatUniform("uSpecularBoost", 0.30f)
                                wellShader.setColorUniform("uCustomTint", wellTintArgb)
                                drawRect(brush = wellBrush)
                                this@drawWithContent.drawContent()
                            }
                        }
                        drawLayer(pillTrackLayer)
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = pad),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    for (i in 0 until itemCount) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            content(i, i == activeDisplayIdx)
                        }
                    }
                }
            }

            // 2. Floating lifted Liquid Glass lens thumb refracting ONLY pillTrackLayer (no moon hole!)
            val thumbXPx = (padPx + segWPx * animFraction).coerceIn(0f, (totalWPx - segWPx).coerceAtLeast(0f))
            val thumbScaleX = 1f + 0.14f * lensLift
            val thumbScaleY = 1f + 0.24f * lensLift
            val thumbTouchPos = if (isPressed || isDragging) {
                Offset(
                    (touchLocalPos.x - thumbXPx).coerceIn(0f, segWPx),
                    (touchLocalPos.y - padPx).coerceIn(0f, thumbHeightPx)
                )
            } else {
                Offset.Zero
            }

            PixelLiquidGlassSurface(
                cornerRadius = thumbHeight / 2,
                customBackdropLayer = pillTrackLayer,
                customBackdropOffset = Offset(thumbXPx, padPx),
                maxLumaSdrOverride = 0.95f,
                isClear = true,
                isLiftedLens = true,
                isCompactPill = true,
                foldStrength = 0.14f + 0.30f * lensMotion,
                dispersion = 0.030f * lensMotion,
                pressProgress = lensMotion,
                touchPos = thumbTouchPos,
                specularBoost = 1.0f + 0.35f * lensLift,
                blurScale = 0.12f,
                customTint = Color(0xFF8EB4D8).copy(alpha = (0.22f - 0.12f * lensLift).coerceIn(0.08f, 0.24f)),
                modifier = Modifier
                    .offset { IntOffset(thumbXPx.roundToInt(), padPx.roundToInt()) }
                    .width(segW)
                    .height(thumbHeight)
                    .graphicsLayer {
                        scaleX = thumbScaleX
                        scaleY = thumbScaleY
                    }
            )
        }
    }
}
