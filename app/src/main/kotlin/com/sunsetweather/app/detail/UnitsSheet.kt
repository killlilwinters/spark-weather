package com.sunsetweather.app.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sunsetweather.core.data.PreferencesRepository
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelTinyIcon
import com.sunsetweather.core.model.AppPreferences
import com.sunsetweather.core.shaders.PixelLiquidGlassCircleButton
import com.sunsetweather.core.shaders.glassButtonTint

/** Every unit preference in one place, opened from the city list's menu. */
@Composable
internal fun UnitsSheet(
    visible: Boolean,
    prefs: AppPreferences,
    prefsRepository: PreferencesRepository,
    onDismiss: () -> Unit
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    val sheet = rememberDetailSheetState(onDismiss)
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            shown = true
            withFrameNanos { }
            sheet.animateTo(0f)
        } else if (shown) {
            sheet.animateTo(1f) { shown = false }
        }
    }
    if (!shown) return

    DetailSheetShell(state = sheet, interactive = visible, pixelSizePx = prefs.pixelSizePx) {
        UnitsContent(prefs, prefsRepository, onDismiss)
    }
}

@Composable
private fun UnitsContent(prefs: AppPreferences, prefsRepository: PreferencesRepository, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val units = remember(prefs) { prefs.unitFormat() }
    val pickers = remember(units, prefsRepository) { UnitPickers(units, prefsRepository, scope) }
    var menu by remember { mutableStateOf<MenuSpec?>(null) }
    val layer = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }

    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // Kept as a layer for the menu and the close button to refract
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
                Text(text = "Units", style = PixelTheme.typography.heading)
            }
            OptionsSection(
                { menu = it },
                pickers.temperature(),
                pickers.wind(),
                pickers.precipitation(),
                pickers.pressure(),
                pickers.distance(),
                title = null,
                margin = 12.dp
            )
        }
        PixelLiquidGlassCircleButton(
            onClick = onDismiss,
            size = 44.dp,
            customBackdropLayer = layer,
            customBackdropRootOrigin = origin,
            pixelSizePxOverride = prefs.pixelSizePx,
            tintAmountOverride = prefs.tintAmount,
            customTint = glassButtonTint(prefs.tintAmount),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 10.dp, end = 14.dp)
                .semantics { contentDescription = "Close" }
        ) {
            PixelTinyIcon(type = "close", modifier = Modifier.align(Alignment.Center).size(20.dp))
        }
        menu?.let { spec ->
            GlassMenuOverlay(
                spec = spec,
                glass = SheetGlass(layer, { origin }, prefs.pixelSizePx, prefs.tintAmount),
                onDismiss = { menu = null }
            )
        }
    }
}
