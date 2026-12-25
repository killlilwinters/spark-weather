package com.sunsetweather.app.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sunsetweather.core.designsystem.PixelTheme
import com.sunsetweather.core.designsystem.PixelTinyIcon
import com.sunsetweather.core.designsystem.PixelWeatherIcon
import com.sunsetweather.core.designsystem.PixelWeatherPalette
import com.sunsetweather.core.model.DetailDay
import com.sunsetweather.core.model.DetailMetric
import com.sunsetweather.core.shaders.ControlPanelGlass
import com.sunsetweather.core.shaders.PixelGlassControlPanel
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val HeadlineHeight = 78.dp

// Each holds a few dp of headroom for markers above its top gridline
private fun plotHeight(metric: DetailMetric) = when (metric) {
    // The toggle and its explanation follow, so this one is shorter
    DetailMetric.CONDITIONS -> 184.dp
    DetailMetric.PRECIPITATION -> 214.dp
    else -> 247.dp
}

private fun hasTopStrip(metric: DetailMetric) =
    metric != DetailMetric.PRECIPITATION && metric != DetailMetric.AIR_QUALITY

/** Metrics offered by the switcher, in menu order. */
internal val SwitchableMetrics = listOf(
    DetailMetric.CONDITIONS, DetailMetric.UV, DetailMetric.WIND, DetailMetric.PRECIPITATION,
    DetailMetric.HUMIDITY, DetailMetric.VISIBILITY, DetailMetric.PRESSURE, DetailMetric.AIR_QUALITY
)

internal val DetailMetric.title: String
    get() = when (this) {
        DetailMetric.CONDITIONS -> "Conditions"
        DetailMetric.UV -> "UV Index"
        DetailMetric.WIND -> "Wind"
        DetailMetric.PRECIPITATION -> "Precipitation"
        DetailMetric.HUMIDITY -> "Humidity"
        DetailMetric.VISIBILITY -> "Visibility"
        DetailMetric.PRESSURE -> "Pressure"
        DetailMetric.AIR_QUALITY -> "Air Quality"
        DetailMetric.AVERAGES -> "Averages"
        DetailMetric.SUN -> "Sunrise"
        DetailMetric.MOON -> "Moon"
    }

internal val DetailMetric.icon: String
    get() = when (this) {
        DetailMetric.CONDITIONS -> "cloud"
        DetailMetric.UV -> "uv"
        DetailMetric.WIND -> "wind"
        DetailMetric.PRECIPITATION -> "drop"
        DetailMetric.HUMIDITY -> "humidity"
        DetailMetric.VISIBILITY -> "visibility"
        DetailMetric.PRESSURE -> "pressure"
        DetailMetric.AIR_QUALITY -> "aqi"
        DetailMetric.AVERAGES -> "chart"
        DetailMetric.SUN -> "sunrise"
        DetailMetric.MOON -> "moon"
    }

/** Day strip, the paged figure and chart, then the sections for the settled day. */
@Composable
internal fun HourlyScreen(
    ctx: SheetContext,
    metric: DetailMetric,
    initialDayOffset: Int,
    windMap: @Composable () -> Unit,
    onMetric: (DetailMetric) -> Unit
) {
    val days = ctx.data.days
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(
        initialPage = days.indexOfFirst { it.dayOffset == initialDayOffset }
            .takeIf { it >= 0 } ?: days.indexOfFirst { it.dayOffset == 0 }.coerceAtLeast(0)
    ) { days.size }
    val scrub = remember { ScrubState() }
    var feelsLike by remember { mutableStateOf(false) }
    // The page, kept as a layer for the glass switcher over it to refract
    val pageLayer = rememberGraphicsLayer()
    var pageOrigin by remember { mutableStateOf(Offset.Zero) }

    DayStrip(days, pager.currentPage) { scope.launch { pager.animateScrollToPage(it) } }
    Text(
        text = fullDate(days.getOrNull(pager.currentPage)?.date ?: ""),
        style = SheetText.date.copy(color = PixelWeatherPalette.TextPrimary),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
    )
    PixelDivider()

    Box(Modifier.fillMaxWidth()) {
        HorizontalPager(
            state = pager,
            modifier = Modifier
                .fillMaxWidth()
                .height(HeadlineHeight + chartHeight(plotHeight(metric), hasTopStrip(metric)))
                .onGloballyPositioned { pageOrigin = it.positionInRoot() }
                .drawWithContent {
                    pageLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(pageLayer)
                },
            beyondViewportPageCount = 1,
            key = { days.getOrNull(it)?.date ?: it },
            verticalAlignment = Alignment.Top
        ) { page ->
            val day = days.getOrNull(page) ?: return@HorizontalPager
            DayPage(ctx, metric, day, feelsLike, scrub)
        }
        MetricSwitcher(
            metric = metric,
            backdrop = pageLayer,
            backdropOrigin = { pageOrigin },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 16.dp, end = SheetMargin)
                .visibleWhen { !scrub.isActive },
            menus = ctx.menus,
            onMetric = onMetric
        )
    }

    if (metric == DetailMetric.CONDITIONS) {
        SegmentedToggle(listOf("Actual", "Feels Like"), if (feelsLike) 1 else 0, { feelsLike = it == 1 })
        Footnote(
            if (feelsLike) "What it feels like, once wind, humidity and sun are counted. Grey: actual."
            else "The air temperature itself."
        )
    }

    val day = days.getOrNull(pager.settledPage) ?: return
    when (metric) {
        DetailMetric.CONDITIONS -> ConditionsSections(ctx, day)
        DetailMetric.UV -> UvSections(ctx, day)
        DetailMetric.WIND -> WindSections(ctx, day, windMap)
        DetailMetric.PRECIPITATION -> PrecipitationSections(ctx, day)
        DetailMetric.HUMIDITY -> HumiditySections(ctx, day)
        DetailMetric.VISIBILITY -> VisibilitySections(ctx, day)
        DetailMetric.PRESSURE -> PressureSections(ctx, day)
        DetailMetric.AIR_QUALITY -> AirQualitySections(ctx, day)
        DetailMetric.AVERAGES, DetailMetric.SUN, DetailMetric.MOON -> Unit
    }
}

private fun SheetContext.page(metric: DetailMetric, day: DetailDay, feelsLike: Boolean): HourlyPage =
    when (metric) {
        DetailMetric.UV -> uvPage(day)
        DetailMetric.WIND -> windPage(day)
        DetailMetric.PRECIPITATION -> precipitationPage(day)
        DetailMetric.HUMIDITY -> humidityPage(day)
        DetailMetric.VISIBILITY -> visibilityPage(day)
        DetailMetric.PRESSURE -> pressurePage(day)
        DetailMetric.AIR_QUALITY -> airQualityPage(day)
        else -> conditionsPage(day, feelsLike)
    }

@Composable
private fun DayPage(
    ctx: SheetContext,
    metric: DetailMetric,
    day: DetailDay,
    feelsLike: Boolean,
    scrub: ScrubState
) {
    val page = remember(ctx.data, ctx.units, ctx.nowSec, ctx.is24Hour, metric, day.date, feelsLike) {
        ctx.page(metric, day, feelsLike)
    }
    Column(Modifier.fillMaxSize()) {
        HeadlineBlock(page, scrub)
        Box(Modifier.fillMaxWidth().padding(horizontal = SheetMargin), contentAlignment = Alignment.Center) {
            PixelChart(
                spec = page.chart,
                scrub = scrub,
                plotHeight = plotHeight(metric),
                description = "Wind speed line with gusts above it. Arrows point the way the wind blows."
                    .takeIf { metric == DetailMetric.WIND }
            )
            if (page.emptyMessage != null) {
                Text(
                    text = page.emptyMessage,
                    style = PixelTheme.typography.body.copy(color = DetailColors.Muted),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp)
                )
            }
        }
    }
}

/** The large figure. While scrubbing it follows the finger and its characters roll. */
@Composable
private fun HeadlineBlock(page: HourlyPage, scrub: ScrubState) {
    val index = scrub.index
    val shown = if (index >= 0) page.scrubbed(index) else page.headline
    Box(Modifier.fillMaxWidth().height(HeadlineHeight).padding(start = 20.dp, end = 20.dp, top = 10.dp)) {
        Column(
            modifier = Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0))
                layout(constraints.maxWidth, placeable.height) {
                    val x = if (scrub.isActive) {
                        val plot = constraints.maxWidth - ChartAxisWidth.toPx()
                        (scrub.fraction * plot - placeable.width / 2f).roundToInt()
                            .coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0))
                    } else {
                        0
                    }
                    placeable.place(x, 0)
                }
            }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (index >= 0) {
                    RollingText(withSmallUnit(shown.value), HeadlineStyle, Modifier.alignByBaseline())
                } else {
                    Text(
                        withSmallUnit(shown.value),
                        style = HeadlineStyle,
                        maxLines = 1,
                        modifier = Modifier.alignByBaseline()
                    )
                }
                if (!shown.secondary.isNullOrEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        shown.secondary,
                        style = if (shown.secondaryIsLevel) {
                            HeadlineStyle.copy(fontSize = 22.sp)
                        } else {
                            HeadlineStyle.copy(color = DetailColors.Muted)
                        },
                        maxLines = 1,
                        modifier = Modifier.alignByBaseline()
                    )
                }
                if (shown.icon != null) {
                    Spacer(Modifier.width(8.dp))
                    PixelWeatherIcon(kind = shown.icon, modifier = Modifier.size(28.dp))
                }
            }
            Text(shown.caption, style = SheetText.subtitle, maxLines = 1)
        }
    }
}

/** Glass pill that names the metric and opens the list of the others. */
@Composable
private fun MetricSwitcher(
    metric: DetailMetric,
    backdrop: GraphicsLayer,
    backdropOrigin: () -> Offset,
    modifier: Modifier,
    menus: MenuHost,
    onMetric: (DetailMetric) -> Unit
) {
    val tintAmount = LocalGlassTint.current
    val style = remember(tintAmount) { switcherGlass(tintAmount) }
    val label: @Composable () -> Unit = {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelTinyIcon(type = metric.icon, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            PixelTinyIcon(type = "chevron_down", tint = DetailColors.Muted, modifier = Modifier.size(12.dp))
        }
    }
    val trigger = rememberMenuTrigger(menus, TriggerGlass(18.dp, style.tint, tintAmount, style.maxLuma), { label() }) {
        val items = SwitchableMetrics.map {
            MenuItem(
                label = it.title,
                subtitle = "Actual · Feels Like".takeIf { _ -> it == DetailMetric.CONDITIONS },
                icon = it.icon
            )
        }
        MenuSpec(items, SwitchableMetrics.indexOf(metric)) { onMetric(SwitchableMetrics[it]) }
    }
    PixelGlassControlPanel(
        cornerRadius = 18.dp,
        backdropLayer = backdrop,
        backdropOrigin = backdropOrigin,
        backdropFill = DetailColors.Sheet,
        pixelSizePx = LocalPixelCell.current,
        tintAmount = tintAmount,
        style = style,
        modifier = modifier.turnsIntoMenu(trigger).opensMenu(trigger)
    ) {
        Box(
            Modifier
                .clickable(interactionSource = null, indication = null, role = Role.Button) { trigger.open() }
                .semantics { contentDescription = "Showing ${metric.title}, choose another" }
        ) { label() }
    }
}

/** Lifted a little off the dark sheet, or only its rim would show. */
private fun switcherGlass(tintAmount: Float) = ControlPanelGlass(
    isFrosted = false,
    tint = Color(0xFF5A6675).copy(alpha = 0.14f + 0.32f * tintAmount),
    maxLuma = 0.58f,
    foldStrength = 0.30f,
    glow = 1f
)
