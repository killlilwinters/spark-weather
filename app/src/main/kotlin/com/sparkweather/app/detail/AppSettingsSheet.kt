package com.sparkweather.app.detail

import android.graphics.RenderEffect
import android.graphics.Shader
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.app.hdrIntensityEnd
import com.sparkweather.app.isHdrLightSupported
import com.sparkweather.core.data.PreferencesRepository
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.HdrIntensity
import com.sparkweather.core.model.PixelScale
import com.sparkweather.core.model.TypographyMode
import com.sparkweather.core.model.WeatherSceneState
import com.sparkweather.core.shaders.LiquidGlassBackdropState
import com.sparkweather.core.shaders.LocalAccessibilityStyle
import com.sparkweather.core.shaders.LocalGlassBackdrop
import com.sparkweather.core.shaders.LocalHdrLight
import com.sparkweather.core.shaders.PixelLiquidGlassCard
import com.sparkweather.core.shaders.PixelLiquidGlassCircleButton
import com.sparkweather.core.shaders.PixelLiquidGlassSlider
import com.sparkweather.core.shaders.PixelLiquidGlassSurface
import com.sparkweather.core.shaders.PixelLiquidGlassSwitch
import com.sparkweather.core.shaders.WeatherSkyShaderHolder
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The look of the app: readability, glass opacity and pixel size, opened from the city list's menu. */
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
    val draft = remember { SliderDraft() }
    val pixels = remember { SliderDraft { PixelScale.position(PixelScale.atPosition(it)) } }
    val context = LocalContext.current
    val hdrEnd = remember(context) { hdrIntensityEnd(context) }
    val hdr = remember(hdrEnd) { SliderDraft { HdrIntensity.position(HdrIntensity.atPosition(it, hdrEnd), hdrEnd) } }
    val hdrLight = LocalHdrLight.current
    val dragHdr = { position: Float ->
        hdr.drag(position)
        // At once, so the slider's own glass shows under the finger what it does
        hdrLight.intensity = HdrIntensity.atPosition(position, hdrEnd)
    }
    val commit by rememberUpdatedState {
        draft.takePending()?.let { value -> scope.launch { prefsRepository.setTintAmount(value) } }
        pixels.takePending()?.let { value ->
            scope.launch { prefsRepository.setPixelSizePx(PixelScale.atPosition(value)) }
        }
        hdr.takePending()?.let { value ->
            scope.launch { prefsRepository.setHdrIntensity(HdrIntensity.atPosition(value, hdrEnd)) }
        }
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
                pixels.clear()
                hdr.clear()
            }
        }
    }
    DisposableEffect(Unit) { onDispose { commit() } }
    LaunchedEffect(prefs.tintAmount) { draft.onStored(prefs.tintAmount) }
    val storedPixels = PixelScale.position(prefs.pixelSizePx)
    LaunchedEffect(storedPixels) { pixels.onStored(storedPixels) }
    val storedHdr = HdrIntensity.position(prefs.hdrIntensity, hdrEnd)
    LaunchedEffect(storedHdr) { hdr.onStored(storedHdr) }
    if (!shown) return

    DetailSheetShell(state = sheet, interactive = visible, pixelSizePx = prefs.pixelSizePx) {
        AppSettingsContent(
            prefs = prefs,
            tint = draft.shown(prefs.tintAmount),
            pixels = pixels.shown(storedPixels),
            hdr = hdr.shown(storedHdr),
            hdrEnd = hdrEnd,
            scene = scene,
            onEasierText = { on -> scope.launch { prefsRepository.setTypographyMode(typographyFor(on)) } },
            onStore = { change -> scope.launch { prefsRepository.change() } },
            onTintChange = draft::drag,
            onPixelsChange = pixels::drag,
            onHdrIntensityChange = dragHdr,
            onCommit = { commit() },
            onReset = {
                val defaults = AppPreferences()
                draft.drag(defaults.tintAmount)
                pixels.drag(PixelScale.position(defaults.pixelSizePx))
                dragHdr(HdrIntensity.position(defaults.hdrIntensity, hdrEnd))
                commit()
                scope.launch {
                    prefsRepository.setTypographyMode(defaults.typographyMode)
                    prefsRepository.setFrozenGlass(defaults.frozenGlass)
                    prefsRepository.setGravityEffects(defaults.gravityEffects)
                    prefsRepository.setCityLandmarks(defaults.cityLandmarks)
                    prefsRepository.setHdrEnabled(defaults.hdrEnabled)
                    prefsRepository.setVibrations(defaults.vibrations)
                }
            },
            onDismiss = onDismiss
        )
    }
}

internal fun typographyFor(easierText: Boolean): TypographyMode =
    if (easierText) TypographyMode.HYBRID_PIXEL_SANS else TypographyMode.CRISP_PIXEL_SANS

/**
 * The value of a slider, 0..1, while it is being scrubbed. It lives in memory and is written once,
 * when the finger lifts, and it stays on screen until the stored value has caught up. [snap] moves
 * the value to the nearest one that can be stored.
 */
@Stable
internal class SliderDraft(private val snap: (Float) -> Float = { it }) {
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
        value = value?.let(snap)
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

/** The whole row is the switch as far as touch and accessibility go. */
@Composable
private fun SwitchRow(
    title: String,
    caption: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    pixelSizePx: Float,
    tint: Float,
    enabled: Boolean = true
) {
    val typo = PixelTheme.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                interactionSource = null,
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .alpha(if (enabled) 1f else 0.5f)
            .heightIn(min = 60.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = typo.metricValue)
            Text(text = caption, style = typo.caption)
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.clearAndSetSemantics { }) {
            PixelLiquidGlassSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
                pixelSizePxOverride = pixelSizePx,
                tintAmountOverride = tint
            )
        }
    }
}

@Composable
private fun AppSettingsContent(
    prefs: AppPreferences,
    tint: Float,
    pixels: Float,
    hdr: Float,
    hdrEnd: Float,
    scene: WeatherSceneState,
    onEasierText: (Boolean) -> Unit,
    onStore: (suspend PreferencesRepository.() -> Unit) -> Unit,
    onTintChange: (Float) -> Unit,
    onPixelsChange: (Float) -> Unit,
    onHdrIntensityChange: (Float) -> Unit,
    onCommit: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val typo = PixelTheme.typography
    val layer = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    val easierText = prefs.typographyMode == TypographyMode.HYBRID_PIXEL_SANS
    val percent = (tint * 100).roundToInt()
    val pixelSize = PixelScale.atPosition(pixels)
    val closeCd = stringResource(R.string.action_close)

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
                Text(text = stringResource(R.string.settings_title), style = typo.heading)
            }

            DetailCard(padding = 0.dp, margin = 12.dp) {
                SwitchRow(
                    title = stringResource(R.string.settings_easier_text_title),
                    caption = stringResource(R.string.settings_easier_text_summary),
                    checked = easierText,
                    onCheckedChange = onEasierText,
                    pixelSizePx = prefs.pixelSizePx,
                    tint = tint
                )
                SwitchRow(
                    title = stringResource(R.string.settings_vibrations_title),
                    caption = stringResource(R.string.settings_vibrations_summary),
                    checked = prefs.vibrations,
                    onCheckedChange = { on -> onStore { setVibrations(on) } },
                    pixelSizePx = prefs.pixelSizePx,
                    tint = tint
                )
            }

            Text(
                text = stringResource(R.string.settings_section_immersive),
                style = typo.heading,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 9.dp)
            )
            ImmersiveEffects(prefs, tint, hdr, hdrEnd, onStore, onHdrIntensityChange, onCommit)

            Text(
                text = stringResource(R.string.settings_section_appearance),
                style = typo.heading,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 9.dp)
            )
            DetailCard(margin = 12.dp) {
                GlassPreview(scene, pixelSize, tint)
                LabelledSlider(
                    title = stringResource(R.string.settings_glass_opacity),
                    value = tint,
                    shown = stringResource(R.string.percent, percent),
                    spoken = stringResource(R.string.settings_percent_spoken, percent),
                    ends = stringResource(R.string.settings_opacity_clear) to stringResource(R.string.settings_opacity_frosted),
                    pixelSizePx = prefs.pixelSizePx,
                    onChange = onTintChange,
                    onCommit = onCommit
                )
                if (LocalAccessibilityStyle.current.reduceTransparency) {
                    Text(
                        text = stringResource(R.string.settings_reduce_transparency_note),
                        style = typo.caption,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                LabelledSlider(
                    title = stringResource(R.string.settings_pixel_size),
                    value = pixels,
                    shown = PixelScale.label(pixelSize),
                    spoken = stringResource(
                        R.string.settings_pixel_scale_spoken,
                        PixelScale.label(pixelSize).removeSuffix("x")
                    ),
                    ends = stringResource(R.string.settings_pixel_fine) to stringResource(R.string.settings_pixel_bold),
                    pixelSizePx = prefs.pixelSizePx,
                    onChange = onPixelsChange,
                    onCommit = onCommit
                )
            }

            Spacer(Modifier.height(22.dp))
            DetailCard(padding = 0.dp, margin = 12.dp) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onReset)
                        .heightIn(min = 52.dp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.settings_reset),
                        style = typo.metricValue.copy(color = DetailColors.Accent)
                    )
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
                .semantics { contentDescription = closeCd }
        ) {
            PixelTinyIcon(type = "close", modifier = Modifier.align(Alignment.Center).size(20.dp))
        }
    }
}

/**
 * The effects that bring the weather on to the screen itself, one [SwitchRow] each. A new one needs
 * its row here and its line in the sheet's reset.
 */
@Composable
private fun ImmersiveEffects(
    prefs: AppPreferences,
    tint: Float,
    hdrIntensity: Float,
    hdrEnd: Float,
    onStore: (suspend PreferencesRepository.() -> Unit) -> Unit,
    onHdrIntensityChange: (Float) -> Unit,
    onCommit: () -> Unit
) {
    val context = LocalContext.current
    val isHdrSupported = remember(context) { isHdrLightSupported(context) }
    DetailCard(padding = 0.dp, margin = 12.dp) {
        SwitchRow(
            title = stringResource(R.string.settings_frozen_glass_title),
            caption = stringResource(R.string.settings_frozen_glass_summary),
            checked = prefs.frozenGlass,
            onCheckedChange = { on -> onStore { setFrozenGlass(on) } },
            pixelSizePx = prefs.pixelSizePx,
            tint = tint
        )
        SwitchRow(
            title = stringResource(R.string.settings_gravity_title),
            caption = stringResource(R.string.settings_gravity_summary),
            checked = prefs.gravityEffects,
            onCheckedChange = { on -> onStore { setGravityEffects(on) } },
            pixelSizePx = prefs.pixelSizePx,
            tint = tint
        )
        SwitchRow(
            title = stringResource(R.string.settings_landmarks_title),
            caption = stringResource(R.string.settings_landmarks_summary),
            checked = prefs.cityLandmarks,
            onCheckedChange = { on -> onStore { setCityLandmarks(on) } },
            pixelSizePx = prefs.pixelSizePx,
            tint = tint
        )
        SwitchRow(
            title = stringResource(R.string.settings_hdr_title),
            caption = stringResource(
                if (isHdrSupported) R.string.settings_hdr_summary else R.string.settings_hdr_unavailable
            ),
            checked = isHdrSupported && prefs.hdrEnabled,
            onCheckedChange = { on -> onStore { setHdrEnabled(on) } },
            pixelSizePx = prefs.pixelSizePx,
            tint = tint,
            enabled = isHdrSupported
        )
        if (isHdrSupported && prefs.hdrEnabled) {
            val intensity = HdrIntensity.percent(HdrIntensity.atPosition(hdrIntensity, hdrEnd))
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                LabelledSlider(
                    title = stringResource(R.string.settings_hdr_intensity),
                    value = hdrIntensity,
                    shown = stringResource(R.string.percent, intensity),
                    spoken = stringResource(R.string.settings_percent_spoken, intensity),
                    ends = stringResource(R.string.percent, 0) to
                        stringResource(R.string.percent, HdrIntensity.percent(hdrEnd)),
                    pixelSizePx = prefs.pixelSizePx,
                    onChange = onHdrIntensityChange,
                    onCommit = onCommit
                )
            }
        }
    }
}

/** A name, the value on the right, the slider and what its two ends mean. [onCommit] comes once per scrub. */
@Composable
private fun LabelledSlider(
    title: String,
    value: Float,
    shown: String,
    spoken: String,
    ends: Pair<String, String>,
    pixelSizePx: Float,
    onChange: (Float) -> Unit,
    onCommit: () -> Unit
) {
    val typo = PixelTheme.typography
    val currentCommit by rememberUpdatedState(onCommit)
    val currentChange by rememberUpdatedState(onChange)
    val touch = remember { BooleanArray(1) }
    Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text(text = title, style = typo.metricValue, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        Text(text = shown, style = typo.metricValue.copy(color = DetailColors.Muted))
    }
    PixelLiquidGlassSlider(
        value = value,
        onValueChange = {
            currentChange(it)
            // TalkBack sets a value with no finger to lift
            if (!touch[0]) currentCommit()
        },
        height = 48.dp,
        pixelSizePxOverride = pixelSizePx,
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = title
                stateDescription = spoken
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
        Text(text = ends.first, style = typo.caption, modifier = Modifier.weight(1f))
        Text(text = ends.second, style = typo.caption)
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
    val sky = remember { WeatherSkyShaderHolder(hasLightning = false) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val backdrop = remember(tintAmount, cell, origin) {
        LiquidGlassBackdropState(lowRes, blurred, sharp, cell, tintAmount, isDark = true).also {
            it.rootOrigin = origin
            it.blurScaleX = BLUR_DOWNSCALE
            it.blurScaleY = BLUR_DOWNSCALE
        }
    }

    val previewCd = stringResource(R.string.settings_preview_cd)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .clearAndSetSemantics { contentDescription = previewCd }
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
                            timeSeconds = PREVIEW_SKY_SECONDS,
                            pixelSizePx = cell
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
                        Text(text = stringResource(R.string.settings_preview_title), style = PixelTheme.typography.metricValue)
                        Text(text = stringResource(R.string.settings_preview_caption), style = PixelTheme.typography.caption)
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

private const val BLUR_DOWNSCALE = 6f
private const val PREVIEW_SKY_SECONDS = 12f
