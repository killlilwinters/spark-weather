package com.pixelweather.app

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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelweather.core.designsystem.PixelTheme
import com.pixelweather.core.designsystem.PixelTinyIcon
import com.pixelweather.core.designsystem.PixelWeatherIcon
import com.pixelweather.core.designsystem.PixelWeatherPalette
import com.pixelweather.core.designsystem.PixelWeatherTheme
import com.pixelweather.core.model.DailyForecastItem
import com.pixelweather.core.model.ForecastTab
import com.pixelweather.core.model.HourlyForecastItem
import com.pixelweather.core.model.SampleWeatherData
import com.pixelweather.core.model.TypographyMode
import com.pixelweather.core.model.WeatherCondition
import com.pixelweather.core.shaders.HoistedBackdropHost
import com.pixelweather.core.shaders.PixelLiquidGlassCard
import com.pixelweather.core.shaders.PixelLiquidGlassCircleButton
import com.pixelweather.core.shaders.PixelLiquidGlassSegmentedPill
import com.pixelweather.core.shaders.PixelQuantizedBox
import kotlin.math.roundToInt

@Composable
fun Phase1ShowcaseScreen() {
    var condition by remember { mutableStateOf(WeatherCondition.HEAVY_RAIN) }
    var forecastTab by remember { mutableStateOf(ForecastTab.PRECIPITATION) }
    var typographyMode by remember { mutableStateOf(TypographyMode.CRISP_PIXEL_SANS) }
    var tintAmount by remember { mutableFloatStateOf(0.50f) }
    // High-DPI default: 2px cells on 1080p = crisp 540x1080 virtual pixel grid
    var pixelSizePx by remember { mutableFloatStateOf(2f) }
    var showTuningDrawer by remember { mutableStateOf(false) }

    val transition = remember { Animatable(1f) }
    LaunchedEffect(condition) {
        transition.snapTo(0f)
        transition.animateTo(1f, animationSpec = tween(durationMillis = 520))
    }

    val scene = remember(condition) { condition.toSceneState() }
    val hourlyItems = remember(condition) { SampleWeatherData.hourlyFor(condition) }
    val dailyItems = remember(condition) { SampleWeatherData.dailyFor(condition) }
    val scrollState = rememberScrollState()
    val statusBarPad = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarPad = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    PixelWeatherTheme(typographyMode = typographyMode) {
        HoistedBackdropHost(
            scene = scene,
            pixelSizePx = pixelSizePx,
            transitionProgress = transition.value,
            tintAmount = tintAmount,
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
                    HeroWeatherHeader(condition = condition)

                    Spacer(modifier = Modifier.height(18.dp))

                    HourlyForecastCard(
                        selectedTab = forecastTab,
                        onSelectTab = { forecastTab = it },
                        items = hourlyItems
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    TenDayForecastCard(
                        selectedTab = forecastTab,
                        items = dailyItems
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MiniBentoCard(
                            title = "FEELS LIKE",
                            value = "${condition.feelsLikeC}°",
                            subtitle = "Wind makes it feel cooler",
                            modifier = Modifier.weight(1f)
                        )
                        MiniBentoCard(
                            title = "WIND",
                            value = "${hourlyItems.first().windMs} m/s",
                            subtitle = "Gusts up to ${hourlyItems.first().gustMs} m/s",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            overlayChrome = {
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
                            val next = (condition.ordinal + 1) % WeatherCondition.entries.size
                            condition = WeatherCondition.entries[next]
                        }
                    ) {
                        PixelTinyIcon(type = "map", modifier = Modifier.size(24.dp))
                    }

                    PixelLiquidGlassCircleButton(
                        size = 60.dp,
                        onClick = {
                            forecastTab = when (forecastTab) {
                                ForecastTab.CONDITIONS -> ForecastTab.PRECIPITATION
                                ForecastTab.PRECIPITATION -> ForecastTab.WIND
                                ForecastTab.WIND -> ForecastTab.CONDITIONS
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

                // Compact Shader & Font Lab drawer (zero-FBO card)
                AnimatedVisibility(
                    visible = showTuningDrawer,
                    enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
                    exit = fadeOut(tween(140)) + slideOutVertically { it / 2 },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 14.dp, end = 14.dp, bottom = navBarPad + 86.dp)
                ) {
                    ShaderTuningSheet(
                        condition = condition,
                        onSelectCondition = { condition = it },
                        typographyMode = typographyMode,
                        onSelectTypography = { typographyMode = it },
                        tintAmount = tintAmount,
                        onTintAmountChange = { tintAmount = it },
                        pixelSizePx = pixelSizePx,
                        onPixelSizeChange = { pixelSizePx = it },
                        onClose = { showTuningDrawer = false }
                    )
                }
            }
        )
    }
}

@Composable
private fun HeroWeatherHeader(condition: WeatherCondition) {
    val typo = PixelTheme.typography
    val shadow = Shadow(
        color = PixelWeatherPalette.TextShadow,
        offset = Offset(0f, 3f),
        blurRadius = 2f
    )
    // Wrapped in 1-tap high-DPI PixelQuantizedBox with slight vertical compression (matches iPhone & 32352.png)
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
                text = "MY LOCATION",
                style = typo.kicker.copy(shadow = shadow)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Los Angeles",
                style = typo.cityTitle.copy(shadow = shadow)
            )
            Text(
                text = "${condition.defaultTempC}°",
                style = typo.heroTemp.copy(shadow = shadow),
                modifier = Modifier.padding(start = 18.dp)
            )
            Text(
                text = condition.displayName,
                style = typo.heroCondition.copy(shadow = shadow)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "Feels Like: ${condition.feelsLikeC}°",
                style = typo.heroMeta.copy(shadow = shadow)
            )
            Text(
                text = "H:${condition.highC}°  L:${condition.lowC}°",
                style = typo.heroMeta.copy(shadow = shadow)
            )
        }
    }
}

@Composable
private fun HourlyForecastCard(
    selectedTab: ForecastTab,
    onSelectTab: (ForecastTab) -> Unit,
    items: List<HourlyForecastItem>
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
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                items.forEach { item ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f)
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
                                    text = "${item.tempC}°",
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
                                    text = "${item.windMs} m/s",
                                    style = typo.caption.copy(color = PixelWeatherPalette.TextPrimary),
                                    maxLines = 1
                                )
                                Text(
                                    text = "G:${item.gustMs}",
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
    items: List<DailyForecastItem>
) {
    val typo = PixelTheme.typography
    val minLow = items.minOf { it.lowC }
    val maxHigh = items.maxOf { it.highC }.coerceAtLeast(minLow + 1)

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
                        modifier = Modifier.width(66.dp)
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
                                text = "${day.lowC}°",
                                style = typo.metricValue.copy(color = PixelWeatherPalette.TextMuted),
                                modifier = Modifier.width(32.dp),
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
                                text = "${day.highC}°",
                                style = typo.metricValue,
                                modifier = Modifier.width(32.dp),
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
                                startFraction = 0.08f,
                                endFraction = (0.12f + day.intensityFraction * 0.85f).coerceIn(0.18f, 1f),
                                startColor = PixelWeatherPalette.TempBarStart,
                                endColor = PixelWeatherPalette.TempBarEnd,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(8.dp)
                            )
                        }
                        ForecastTab.WIND -> {
                            val startFrac = (day.windMinMs / 12f).coerceIn(0f, 0.85f)
                            val endFrac = (day.windMaxMs / 12f).coerceIn(startFrac + 0.12f, 1f)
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
                                text = "${day.windMinMs}–${day.windMaxMs} m/s",
                                style = typo.caption.copy(color = PixelWeatherPalette.TextPrimary),
                                modifier = Modifier.width(66.dp),
                                textAlign = TextAlign.End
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
private fun MiniBentoCard(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val typo = PixelTheme.typography
    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier.aspectRatio(1f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            Text(text = title, style = typo.cardHeader)
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = value, style = typo.metricValueLarge.copy(fontSize = 28.sp))
            Spacer(modifier = Modifier.weight(1f))
            Text(text = subtitle, style = typo.caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ShaderTuningSheet(
    condition: WeatherCondition,
    onSelectCondition: (WeatherCondition) -> Unit,
    typographyMode: TypographyMode,
    onSelectTypography: (TypographyMode) -> Unit,
    tintAmount: Float,
    onTintAmountChange: (Float) -> Unit,
    pixelSizePx: Float,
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
                Text(text = "SHADER & FONT LAB", style = typo.cardHeader)
                Text(
                    text = "DONE",
                    style = typo.cardHeader.copy(color = PixelWeatherPalette.RainBlue),
                    modifier = Modifier.clickable(onClick = onClose).padding(4.dp)
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = "Condition (Bayer dissolve transition)", style = typo.caption)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WeatherCondition.entries.forEach { item ->
                        val active = item == condition
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (active) Color(0xFF4CA8E0) else Color(0x40FFFFFF)
                                )
                                .clickable { onSelectCondition(item) }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = item.displayName,
                                style = typo.caption.copy(
                                    color = Color.White,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal
                                )
                            )
                        }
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
                        val active = mode == typographyMode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (active) Color(0xFF4CA8E0) else Color(0x36FFFFFF)
                                )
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

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(text = "iOS 27 Glass Transparency", style = typo.caption)
                    Text(text = "${(tintAmount * 100).roundToInt()}", style = typo.caption)
                }
                PixelTransparencySlider(
                    value = tintAmount,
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
                        val active = pixelSizePx == px
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (active) Color(0xFF4CA8E0) else Color(0x36FFFFFF))
                                .clickable { onPixelSizeChange(px) }
                                .padding(horizontal = 13.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "${px.toInt()}px",
                                style = typo.caption.copy(color = Color.White)
                            )
                        }
                    }
                }
            }
        }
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
