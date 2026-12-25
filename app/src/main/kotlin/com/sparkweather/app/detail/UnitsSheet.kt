package com.sparkweather.app.detail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.app.rememberAppStrings
import com.sparkweather.core.data.PreferencesRepository
import com.sparkweather.core.data.RegionalUnits
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.shaders.PixelLiquidGlassCircleButton
import com.sparkweather.core.shaders.glassButtonTint
import kotlinx.coroutines.launch

private val UnitsMargin = 12.dp
private val RowHeight = 52.dp
private val CheckBlue = Color(0xFF0091FF)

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
    val strings = rememberAppStrings()
    val units = remember(prefs, strings) { prefs.unitFormat(strings) }
    val pickers = remember(units, prefs.usesSystemTemperature, prefsRepository) {
        UnitPickers(units, prefs.usesSystemTemperature, prefsRepository, scope)
    }
    val menus = remember { MenuHost() }
    val layer = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    val doneCd = stringResource(R.string.action_done)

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
                Text(
                    text = stringResource(R.string.units_title),
                    style = PixelTheme.typography.heading,
                    modifier = Modifier.offset(y = HeaderCentre - DetailHeaderHeight / 2)
                )
            }
            GroupLabel(stringResource(R.string.units_temperature), top = 10.dp)
            ChoiceCard(pickers.temperature())
            GroupLabel(stringResource(R.string.units_other))
            OptionsSection(
                menus,
                pickers.wind(),
                pickers.precipitation(),
                pickers.pressure(),
                pickers.distance(),
                title = null,
                margin = UnitsMargin
            )
            Spacer(Modifier.height(26.dp))
            RestoreDefaults(enabled = !prefs.hasDefaultUnits()) {
                scope.launch { prefsRepository.restoreDefaultUnits() }
            }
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
                .padding(top = HeaderCentre - 22.dp, end = SheetMargin)
                .semantics { contentDescription = doneCd }
        ) {
            PixelTinyIcon(type = "check", modifier = Modifier.align(Alignment.Center).size(24.dp))
        }
        GlassMenus(menus, SheetGlass(layer, { origin }, prefs.pixelSizePx, prefs.tintAmount))
    }
}

private fun AppPreferences.hasDefaultUnits(): Boolean =
    usesSystemTemperature && RegionalUnits(windUnit, precipUnit, pressureUnit, distanceUnit) == RegionalUnits.current()

@Composable
private fun GroupLabel(text: String, top: Dp = 22.dp) {
    Text(
        text = text,
        style = SheetText.subtitle,
        modifier = Modifier.padding(start = UnitsMargin + 16.dp, top = top, bottom = 9.dp)
    )
}

/** Every choice on its own row, with a check mark at the chosen one. */
@Composable
private fun ChoiceCard(option: UnitOption) {
    DetailCard(padding = 0.dp, margin = UnitsMargin) {
        option.choices.forEachIndexed { index, choice ->
            if (index > 0) RowRule()
            val isSelected = index == option.selected
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(RowHeight)
                    .selectable(
                        selected = isSelected,
                        interactionSource = null,
                        indication = null,
                        role = Role.RadioButton
                    ) { option.onSelect(index) }
                    .padding(start = 16.dp, end = 12.dp)
            ) {
                Text(text = choice, style = SheetText.row, modifier = Modifier.weight(1f))
                if (isSelected) {
                    PixelTinyIcon(type = "check", tint = CheckBlue, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@Composable
private fun RestoreDefaults(enabled: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = UnitsMargin)
            .height(RowHeight)
            .pixelBackground(DetailColors.Card, RowHeight / 2)
            .clickable(interactionSource = null, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp)
    ) {
        Text(
            text = stringResource(R.string.units_restore_defaults),
            style = SheetText.row,
            color = if (enabled) PixelWeatherPalette.TextPrimary else DetailColors.Muted
        )
    }
    Text(
        text = stringResource(R.string.units_restore_defaults_note),
        style = SheetText.note,
        modifier = Modifier.padding(start = UnitsMargin + 16.dp, end = UnitsMargin + 16.dp, top = 10.dp)
    )
}
