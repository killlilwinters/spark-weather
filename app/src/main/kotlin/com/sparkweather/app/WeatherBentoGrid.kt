package com.sparkweather.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sparkweather.app.detail.UnitFormat
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.AirQualityInfo
import com.sparkweather.core.model.AstronomyInfo
import com.sparkweather.core.model.ClimateNormals
import com.sparkweather.core.model.CurrentWeatherMetrics
import com.sparkweather.core.model.DailyForecastItem
import com.sparkweather.core.model.DetailMetric
import com.sparkweather.core.model.SunEvent
import com.sparkweather.core.model.WindUnit
import com.sparkweather.core.shaders.PinnedCardColumn
import com.sparkweather.core.shaders.PixelLiquidGlassCard
import java.util.Locale

@Composable
internal fun WeatherBentoGrid(
    metrics: CurrentWeatherMetrics,
    astronomy: AstronomyInfo,
    airQuality: AirQualityInfo?,
    daily: List<DailyForecastItem>,
    sunEvents: List<SunEvent>,
    timezoneId: String,
    windUnit: WindUnit,
    units: UnitFormat,
    normals: ClimateNormals?,
    todayHighC: Float?,
    normalsLoading: Boolean,
    onAveragesShown: () -> Unit,
    averagesKey: Any,
    isSouthernHemisphere: Boolean = false,
    /** How many of the rows are there yet, see [PageAssembly]. */
    rows: Int = CityPagePart.METRIC_ROWS,
    onOpenDetail: (DetailMetric) -> Unit = {}
) {
    fun Modifier.opens(metric: DetailMetric) = quietClickable { onOpenDetail(metric) }

    Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
        if (airQuality != null && rows > 0) {
            AirQualityBentoCard(
                aqi = airQuality,
                units = units,
                modifier = Modifier.opens(DetailMetric.AIR_QUALITY)
            )
        }

        // Same order and shapes as iOS: everything below air quality is a square
        if (rows > 1) BentoRow {
            FeelsLikeBentoCard(
                metrics = metrics,
                units = units,
                modifier = Modifier.weight(1f).opens(DetailMetric.CONDITIONS)
            )
            WindBentoCard(
                metrics = metrics,
                windUnit = windUnit,
                modifier = Modifier.weight(1f).opens(DetailMetric.WIND)
            )
        }
        if (rows > 2) BentoRow {
            MoonPhaseBentoCard(
                astronomy = astronomy,
                timezoneId = timezoneId,
                isSouthernHemisphere = isSouthernHemisphere,
                modifier = Modifier.weight(1f).opens(DetailMetric.MOON)
            )
            SunPathBentoCard(
                astronomy = astronomy,
                events = sunEvents,
                timezoneId = timezoneId,
                modifier = Modifier.weight(1f).opens(DetailMetric.SUN)
            )
        }
        if (rows > 3) BentoRow {
            UvIndexBentoCard(metrics = metrics, modifier = Modifier.weight(1f).opens(DetailMetric.UV))
            AveragesBentoCard(
                normals = normals,
                todayHighC = todayHighC,
                units = units,
                loading = normalsLoading,
                onShown = onAveragesShown,
                refreshKey = averagesKey,
                modifier = Modifier.weight(1f).opens(DetailMetric.AVERAGES)
            )
        }
        if (rows > 4) BentoRow {
            PrecipitationBentoCard(
                todayMm = daily.getOrNull(0)?.amountMm,
                tomorrowMm = daily.getOrNull(1)?.amountMm,
                units = units,
                modifier = Modifier.weight(1f).opens(DetailMetric.PRECIPITATION)
            )
            VisibilityBentoCard(metrics = metrics, units = units, modifier = Modifier.weight(1f).opens(DetailMetric.VISIBILITY))
        }
        if (rows > 5) BentoRow {
            HumidityBentoCard(
                metrics = metrics,
                units = units,
                modifier = Modifier.weight(1f).opens(DetailMetric.HUMIDITY)
            )
            PressureBentoCard(metrics = metrics, units = units, modifier = Modifier.weight(1f).opens(DetailMetric.PRESSURE))
        }
    }
}

@Composable
private fun BentoRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CardGap),
        content = content
    )
}

/** Clickable without a ripple, which would cut across the pixel-art glass. */
internal fun Modifier.quietClickable(onClick: () -> Unit): Modifier =
    clickable(interactionSource = null, indication = null, onClick = onClick)

@Composable
internal fun BentoHeader(iconType: String, title: String) {
    val style = PixelTheme.typography.cardHeader
    BoxWithConstraints {
        val room = maxWidth - 20.dp
        Row(verticalAlignment = Alignment.CenterVertically) {
            PixelTinyIcon(type = iconType, tint = PixelWeatherPalette.TextFaint, modifier = Modifier.size(14.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = title,
                style = style.fittedTo(title, room),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.semantics { heading() }
            )
        }
    }
}

@Composable
private fun AirQualityBentoCard(aqi: AirQualityInfo, units: UnitFormat, modifier: Modifier = Modifier) {
    val typo = PixelTheme.typography
    val category = stringResource(aqiCategoryRes(aqi.europeanAqi, hazardousTop = true))
    val detail = stringResource(
        when {
            aqi.europeanAqi <= 20 -> R.string.card_aqi_detail_good
            aqi.europeanAqi <= 40 -> R.string.card_aqi_detail_fair
            aqi.europeanAqi <= 60 -> R.string.card_aqi_detail_moderate
            else -> R.string.card_aqi_detail_poor
        }
    )

    PixelLiquidGlassCard(
        cornerRadius = 30.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        PinnedCardColumn(
            header = { BentoHeader(iconType = "aqi", title = stringResource(R.string.card_air_quality_title)) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${aqi.europeanAqi} · $category",
                style = typo.metricValueLarge.copy(fontSize = 24.sp)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = detail, style = MetricText.note)
            Spacer(modifier = Modifier.height(12.dp))
            SpectrumBar(fraction = aqi.europeanAqi / 100f, colors = AqiGradientColors)
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(
                        R.string.card_aqi_particles,
                        units.decimals(aqi.pm25, 1),
                        units.decimals(aqi.pm10, 1),
                        units.ugM3Label
                    ),
                    style = typo.caption.copy(color = PixelWeatherPalette.TextSecondary)
                )
                Text(
                    text = stringResource(R.string.card_aqi_us, aqi.usAqi),
                    style = typo.caption.copy(color = PixelWeatherPalette.TextMuted)
                )
            }
        }
    }
}

internal val AqiGradientColors = listOf(
    Color(0xFF4CE07A),
    Color(0xFFFFE055),
    Color(0xFFFF9640),
    Color(0xFFE84A5F),
    Color(0xFF9A55E8)
)
