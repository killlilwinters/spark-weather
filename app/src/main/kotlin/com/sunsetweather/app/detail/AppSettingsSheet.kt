package com.sunsetweather.app.detail

import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.data.PreferencesRepository
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelTinyIcon
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.model.AppPreferences
import com.sunsetweather.core.model.TypographyMode
import com.sunsetweather.core.model.WeatherSceneState
import com.sunsetweather.core.shaders.LiquidGlassBackdropState
import com.sunsetweather.core.shaders.LocalAccessibilityStyle
import com.sunsetweather.core.shaders.LocalGlassBackdrop
import com.sunsetweather.core.shaders.PixelLiquidGlassCard
import com.sunsetweather.core.shaders.PixelLiquidGlassCircleButton
import com.sunsetweather.core.shaders.PixelLiquidGlassSurface
import com.sunsetweather.core.shaders.WeatherSkyShaderHolder
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The look of the app: readability and glass opacity, opened from the city list's menu. */
@Composable
internal fun AppSettingsSheet(
    visible: Boolean,
    prefs: AppPreferences,
    prefsRepository: PreferencesRepository,
    scene: WeatherSceneState,
    onDismiss: () -> Unit
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    val sheet = rememberDetailSheetState(onDismiss)
    var shown by remember { mutableStateOf(false) }

    // Held out here so that a write started as the sheet leaves is not cancelled with its content
    val scope = rememberCoroutineScope()
    val draft = remember { TintDraft() }
    val commit by rememberUpdatedState {
        draft.takePending()?.let { value -> scope.launch { prefsRepository.setTintAmount(value) } }
        Unit
    }

    LaunchedEffect(visible) {
        if (visible) {
            shown = true
            withFrameNanos { }
            sheet.animateTo(0f)
        } else if (shown) {
            // Dismissed with a finger still on the slider
            commit()
            sheet.animateTo(1f) {
                shown = false
                draft.clear()
            }
        }
    }
    DisposableEffect(Unit) { onDispose { commit() } }
    LaunchedEffect(prefs.tintAmount) { draft.onStored(prefs.tintAmount) }
    if (!shown) return

    DetailSheetShell(state = sheet, interactive = visible, pixelSizePx = prefs.pixelSizePx) {
        AppSettingsContent(
            prefs = prefs,
            tint = draft.shown(prefs.tintAmount),
            scene = scene,
            onEasierText = { on -> scope.launch { prefsRepository.setTypographyMode(typographyFor(on)) } },
            onTintChange = draft::drag,
            onTintCommit = { commit() },
            onReset = {
                val defaults = AppPreferences()
                draft.drag(defaults.tintAmount)
                commit()
                scope.launch { prefsRepository.setTypographyMode(defaults.typographyMode) }
            },
            onDismiss = onDismiss
        )
    }
}

internal fun typographyFor(easierText: Boolean): TypographyMode =
    if (easierText) TypographyMode.HYBRID_PIXEL_SANS else TypographyMode.CRISP_PIXEL_SANS

/**
 * The glass opacity while it is being scrubbed. It lives in memory and is written once, when the
 * finger lifts, and it stays on screen until the stored value has caught up.
 */
@Stable
internal class TintDraft {
    private var value by mutableStateOf<Float?>(null)
    private var isPending = false

    fun shown(stored: Float): Float = value ?: stored

    fun drag(to: Float) {
        value = to.coerceIn(0f, 1f)
        isPending = true
    }

    /** The value still to be written, handed out once. */
    fun takePending(): Float? {
        if (!isPending) return null
        isPending = false
        return value
    }

    fun onStored(stored: Float) {
        if (!isPending && value == stored) value = null
    }

    fun clear() {
        value = null
        isPending = false
    }
}

@Composable
private fun AppSettingsContent(
    prefs: AppPreferences,
    tint: Float,
    scene: WeatherSceneState,
    onEasierText: (Boolean) -> Unit,
    onTintChange: (Float) -> Unit,
    onTintCommit: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val typo = PixelTheme.typography
    val layer = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    val easierText = prefs.typographyMode == TypographyMode.HYBRID_PIXEL_SANS
    val percent = (tint * 100).roundToInt()

    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // Kept as a layer for the close button to refract
                .drawWithContent {
                    layer.record {
                        drawRect(DetailColors.Sheet)
                        this@drawWithContent.drawContent()
                    }
                    drawLayer(layer)
                }
                .verticalScroll(rememberScrollState())
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 28.dp)
        ) {
            Box(Modifier.fillMaxWidth().height(DetailHeaderHeight), contentAlignment = Alignment.Center) {
                Text(text = "Settings", style = typo.heading)
            }

            DetailCard(padding = 0.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = easierText,
                            interactionSource = null,
                            indication = null,
                            role = Role.Switch,
                            onValueChange = onEasierText
                        )
                        .heightIn(min = 60.dp)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(text = "Easier-to-Read Text", style = typo.metricValue)
                        Text(
                            text = "Uses a regular font for small text. Headings stay pixelated.",
                            style = typo.caption
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    SettingsSwitch(
                        selectedIndex = if (easierText) 1 else 0,
                        onSelect = { onEasierText(it == 1) },
                        itemCount = 2,
                        pixelSizePx = prefs.pixelSizePx,
                        tintAmount = tint,
                        trackTint = if (easierText) SwitchOnTrack else DetailColors.CardRaised,
                        // The row is the switch as far as accessibility goes
                        modifier = Modifier.width(96.dp).clearAndSetSemantics { }
                    ) { index ->
                        Text(
                            text = if (index == 1) "On" else "Off",
                            style = typo.caption.copy(color = PixelWeatherPalette.TextPrimary),
                            maxLines = 1
                        )
                    }
                }
            }

            Text(
                text = "Liquid Glass",
                style = typo.heading,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 9.dp)
            )
            DetailCard {
                GlassPreview(scene, prefs.pixelSizePx, tint)
                Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Text(text = "Opacity", style = typo.metricValue, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(10.dp))
                    Text(text = "$percent%", style = typo.metricValue.copy(color = DetailColors.Muted))
                }
                val currentCommit by rememberUpdatedState(onTintCommit)
                val currentChange by rememberUpdatedState(onTintChange)
                val touch = remember { BooleanArray(1) }
                SettingsSlider(
                    value = tint,
                    onValueChange = {
                        currentChange(it)
                        // TalkBack sets a value with no finger to lift
                        if (!touch[0]) currentCommit()
                    },
                    height = 48.dp,
                    pixelSizePxOverride = prefs.pixelSizePx,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = "Liquid Glass opacity"
                            stateDescription = "$percent percent"
                        }
                        // Watches the finger from outside, so it works around any slider
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                touch[0] = true
                                try {
                                    do {
                                        val event = awaitPointerEvent(PointerEventPass.Final)
                                    } while (event.changes.any { it.pressed })
                                } finally {
                                    touch[0] = false
                                    currentCommit()
                                }
                            }
                        }
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(text = "Clear", style = typo.caption, modifier = Modifier.weight(1f))
                    Text(text = "Frosted", style = typo.caption)
                }
                if (LocalAccessibilityStyle.current.reduceTransparency) {
                    Text(
                        text = "Reduce Transparency is on, so glass stays solid.",
                        style = typo.caption,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }

            Spacer(Modifier.height(22.dp))
            DetailCard(padding = 0.dp) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onReset)
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "Reset to Defaults", style = typo.metricValue.copy(color = DetailColors.Accent))
                }
            }
        }
        PixelLiquidGlassCircleButton(
            onClick = onDismiss,
            size = 48.dp,
            customBackdropLayer = layer,
            customBackdropRootOrigin = origin,
            pixelSizePxOverride = prefs.pixelSizePx,
            tintAmountOverride = tint,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 12.dp)
                .semantics { contentDescription = "Close" }
        ) {
            PixelTinyIcon(type = "close", modifier = Modifier.align(Alignment.Center).size(20.dp))
        }
    }
}

/**
 * A strip of the current sky with the same glass the main screen uses on top of it: a card over the
 * blurred sky and a button refracting it, since the sheet hides the real ones.
 */
@Composable
private fun GlassPreview(scene: WeatherSceneState, pixelSizePx: Float, tintAmount: Float) {
    val cell = pixelSizePx.coerceAtLeast(2f)
    val lowRes = rememberGraphicsLayer()
    val blurSource = rememberGraphicsLayer()
    val blurred = rememberGraphicsLayer()
    val sharp = rememberGraphicsLayer()
    val sky = remember { WeatherSkyShaderHolder() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val backdrop = remember(tintAmount, cell, origin) {
        LiquidGlassBackdropState(lowRes, blurred, sharp, cell, tintAmount, isDark = true).also {
            it.rootOrigin = origin
            it.blurScaleX = BLUR_DOWNSCALE
            it.blurScaleY = BLUR_DOWNSCALE
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .clearAndSetSemantics { contentDescription = "Glass preview" }
    ) {
        Spacer(
            modifier = Modifier
                .matchParentSize()
                .drawWithContent {
                    sharp.record { this@drawWithContent.drawContent() }
                    drawLayer(sharp)
                }
                .graphicsLayer {
                    sky.upscaleShader.setFloatUniform("uPixelSize", cell)
                    sky.upscaleShader.setFloatUniform("uGridSize", ceil(size.width / cell), ceil(size.height / cell))
                    renderEffect = RenderEffect.createRuntimeShaderEffect(sky.upscaleShader, "uLowRes")
                        .asComposeRenderEffect()
                    clip = true
                }
                .drawWithCache {
                    val grid = IntSize(
                        ceil(size.width / cell).toInt().coerceAtLeast(1),
                        ceil(size.height / cell).toInt().coerceAtLeast(1)
                    )
                    val small = IntSize(
                        ceil(size.width / BLUR_DOWNSCALE).toInt().coerceAtLeast(1),
                        ceil(size.height / BLUR_DOWNSCALE).toInt().coerceAtLeast(1)
                    )
                    lowRes.record(size = grid) {
                        sky.drawLowRes(
                            this, grid.width.toFloat(), grid.height.toFloat(), scene,
                            timeSeconds = PREVIEW_SKY_SECONDS, transitionProgress = 1f
                        )
                    }
                    blurSource.renderEffect =
                        RenderEffect.createBlurEffect(5f, 5f, Shader.TileMode.CLAMP).asComposeRenderEffect()
                    blurSource.record(size = small) {
                        scale(cell / BLUR_DOWNSCALE, cell / BLUR_DOWNSCALE, Offset.Zero) { drawLayer(lowRes) }
                    }
                    blurred.record(size = small) { drawLayer(blurSource) }
                    onDrawBehind { drawLayer(lowRes) }
                }
        )
        CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PixelLiquidGlassCard(cornerRadius = 22.dp, modifier = Modifier.weight(1f)) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 16.dp)) {
                        Text(text = "Preview", style = PixelTheme.typography.metricValue)
                        Text(text = "Glass over the sky", style = PixelTheme.typography.caption)
                    }
                }
                Spacer(Modifier.width(12.dp))
                PixelLiquidGlassSurface(
                    cornerRadius = 28.dp,
                    customBackdropLayer = sharp,
                    customBackdropRootOrigin = origin,
                    modifier = Modifier.size(56.dp)
                ) {
                    PixelTinyIcon(type = "settings", modifier = Modifier.align(Alignment.Center).size(22.dp))
                }
            }
        }
    }
}

/**
 * A plain two position switch with the parameters of PixelLiquidGlassToggle, which can replace it.
 */
@Composable
private fun SettingsSwitch(
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    itemCount: Int,
    pixelSizePx: Float,
    tintAmount: Float,
    trackTint: Color,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    label: @Composable (index: Int) -> Unit
) {
    val accessibility = LocalAccessibilityStyle.current
    val position by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = if (accessibility.reduceMotion) snap() else spring(dampingRatio = 0.82f, stiffness = 500f),
        label = "switch"
    )
    Row(
        modifier = modifier
            .heightIn(min = height)
            .drawBehind {
                val cell = pixelSizePx.coerceAtLeast(1f)
                val inset = cell * 2
                val segment = (size.width - 2 * inset) / itemCount
                // Increase Contrast rims the track and makes the thumb stand clear of it
                if (accessibility.increaseContrast) {
                    steppedPill(Color.White, Offset.Zero, size, cell)
                    steppedPill(trackTint, Offset(cell, cell), Size(size.width - 2 * cell, size.height - 2 * cell), cell)
                } else {
                    steppedPill(trackTint, Offset.Zero, size, cell)
                }
                steppedPill(
                    Color.White.copy(alpha = if (accessibility.increaseContrast) 0.5f else 0.22f + 0.16f * tintAmount),
                    Offset(inset + ((position * segment) / cell).roundToInt() * cell, inset),
                    Size(segment, size.height - 2 * inset),
                    cell
                )
            }
    ) {
        repeat(itemCount) { index ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = height)
                    .clickable(interactionSource = null, indication = null) { onSelect(index) }
            ) { label(index) }
        }
    }
}

/** A plain slider with the parameters of PixelLiquidGlassSlider, which can replace it. */
@Composable
private fun SettingsSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 28.dp,
    trackColor: Color = Color(0x5C05090E),
    startColor: Color = Color(0xFF5DC4FF),
    endColor: Color = Color(0xFF7CD4FF),
    pixelSizePxOverride: Float? = null
) {
    val cell = (pixelSizePxOverride ?: LocalPixelCell.current).coerceAtLeast(1f)
    val accessibility = LocalAccessibilityStyle.current
    val track = when {
        accessibility.increaseContrast -> ContrastTrack
        accessibility.reduceTransparency -> SolidTrack
        else -> trackColor
    }
    val change by rememberUpdatedState(onValueChange)
    Spacer(
        modifier = modifier
            .height(height)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { goal ->
                    change(goal.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val inset = ThumbWidth.toPx() / 2f
                    val usable = (size.width - 2f * inset).coerceAtLeast(1f)
                    fun report(x: Float) = change(((x - inset) / usable).coerceIn(0f, 1f))
                    var isDragging = false
                    while (true) {
                        val event = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        // The sheet started scrolling
                        if (event.isConsumed) break
                        if (!event.pressed) {
                            event.consume()
                            report(event.position.x)
                            break
                        }
                        val moved = event.position - down.position
                        if (!isDragging && kotlin.math.abs(moved.x) > viewConfiguration.touchSlop / 2 &&
                            kotlin.math.abs(moved.x) > kotlin.math.abs(moved.y)
                        ) isDragging = true
                        if (isDragging) {
                            event.consume()
                            report(event.position.x)
                        }
                    }
                }
            }
            .drawBehind {
                fun snap(px: Float) = (px / cell).roundToInt() * cell
                val thumb = Size(snap(ThumbWidth.toPx()), snap(22.dp.toPx()))
                val barHeight = snap(8.dp.toPx())
                val barTop = snap((size.height - barHeight) / 2f)
                val thumbLeft = snap((size.width - thumb.width) * value.coerceIn(0f, 1f))
                steppedPill(track, Offset(0f, barTop), Size(snap(size.width), barHeight), cell)
                var x = cell * 2
                val end = thumbLeft + thumb.width / 2f
                while (x < end) {
                    drawRect(lerp(startColor, endColor, x / size.width), Offset(x, barTop), Size(cell, barHeight))
                    x += cell
                }
                steppedPill(Color.White, Offset(thumbLeft, snap((size.height - thumb.height) / 2f)), thumb, cell)
            }
    )
}

/** A capsule cut to the virtual pixel grid. */
private fun DrawScope.steppedPill(color: Color, topLeft: Offset, size: Size, cell: Float) {
    val insets = cornerInsets(minOf(size.width, size.height) / 2f, cell)
    // No row is filled twice, which a translucent colour would show as a seam
    val rows = minOf(insets.size, (size.height / cell / 2f).toInt())
    for (row in 0 until rows) {
        val inset = insets[row]
        val width = Size(size.width - 2 * inset, cell)
        drawRect(color, topLeft + Offset(inset, row * cell), width)
        drawRect(color, topLeft + Offset(inset, size.height - (row + 1) * cell), width)
    }
    val middle = size.height - 2 * rows * cell
    if (middle > 0f) drawRect(color, topLeft + Offset(0f, rows * cell), Size(size.width, middle))
}

private val ThumbWidth = 34.dp
private val SwitchOnTrack = Color(0xFF2F9E5B)
private val SolidTrack = Color(0xFF0D1620)
private val ContrastTrack = Color(0xFF6B7C8F)
private const val BLUR_DOWNSCALE = 6f
private const val PREVIEW_SKY_SECONDS = 12f
