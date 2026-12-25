package com.sparkweather.app

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.PixelScale
import com.sparkweather.core.model.TypographyMode
import com.sparkweather.core.model.WeatherCondition
import com.sparkweather.core.model.WindUnit
import com.sparkweather.core.shaders.GlassTouchState
import com.sparkweather.core.shaders.PixelLiquidGlassControl
import com.sparkweather.core.shaders.PixelLiquidGlassPanel
import com.sparkweather.core.shaders.PixelLiquidGlassSegmentedPill
import com.sparkweather.core.shaders.PixelLiquidGlassSlider
import com.sparkweather.core.shaders.ScreenGravity
import com.sparkweather.core.shaders.trackGlassTouch
import kotlin.math.roundToInt

/**
 * Developer Display Lab drawer (hidden in release builds unless `-PdisplayLab=true`).
 * Intentionally stays in English.
 */
@Composable
internal fun ShaderTuningSheet(
    demoOverride: WeatherCondition?,
    onSelectLive: () -> Unit,
    onSelectCondition: (WeatherCondition) -> Unit,
    labColdC: Float?,
    onLabCold: (Float?) -> Unit,
    onRefresh: () -> Unit,
    prefs: AppPreferences,
    onSelectTypography: (TypographyMode) -> Unit,
    onToggleTempUnit: (Boolean) -> Unit,
    onSelectWindUnit: (WindUnit) -> Unit,
    onTintAmountChange: (Float) -> Unit,
    onPixelSizeChange: (Float) -> Unit,
    pose: ScreenGravity.Pose?,
    onPoseChange: (ScreenGravity.Pose?) -> Unit,
    onStrikeBolt: () -> Unit,
    onFlashCloud: () -> Unit,
    motionReducedBySystem: Boolean,
    onReduceTransparency: (Boolean) -> Unit,
    onReduceMotion: (Boolean) -> Unit,
    onIncreaseContrast: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val typo = PixelTheme.typography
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
                Text(text = "Sky Mode (Live or a demo sky)", style = typo.caption)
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
                Text(text = "Lightning (under a thunderstorm sky)", style = typo.caption)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LabChip("Bolt", active = false, onClick = onStrikeBolt)
                    LabChip("Cloud flash", active = false, onClick = onFlashCloud)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Frozen Glass (test the ice of the last city seen)", style = typo.caption)
                LabSwitch(
                    labels = LabColds.map { cold -> cold?.let { "${it.toInt()}°C" } ?: "Weather" },
                    selected = LabColds.indexOf(labColdC),
                    onSelect = { onLabCold(LabColds[it]) },
                    modifier = Modifier.fillMaxWidth()
                )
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

            // How the phone is held, without holding it so. Not stored: a new start follows the sensor
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = pose?.let { "Lean ${it.lean.roundToInt()}°, pitch ${it.pitch.roundToInt()}°" } ?: "Lean and pitch",
                        style = typo.caption
                    )
                    LabChip("Follow phone", active = pose == null, onClick = { onPoseChange(null) })
                }
                val held = pose ?: ScreenGravity.Pose(0f, 0f)
                LabAngle("Lean", held.lean) { onPoseChange(held.copy(lean = it)) }
                // To the right the screen faces the ground, to the left the ceiling
                LabAngle("Pitch", held.pitch) { onPoseChange(held.copy(pitch = it)) }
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

/** From -90 to 90 degrees, 0 in the middle. */
@Composable
private fun LabAngle(name: String, degrees: Float, onChange: (Float) -> Unit) {
    PixelLiquidGlassSlider(
        value = degrees / 180f + 0.5f,
        onValueChange = { onChange(((it - 0.5f) * 180f).roundToInt().toFloat()) },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = name }
    )
}

private val PixelSizes = listOf(PixelScale.FINEST, PixelScale.DEFAULT, PixelScale.BOLDEST)

/** Null leaves it to the weather. Then a hint of ice, half of it and all of it. */
private val LabColds = listOf(null, -1f, -5f, -12f)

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
