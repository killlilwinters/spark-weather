package com.sparkweather.app.detail

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sparkweather.app.R
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.shaders.LocalAccessibilityStyle

/** Grey blocks where the day strip, figure and chart will appear, breathing while loading. */
@Composable
internal fun LoadingSkeleton(message: String = stringResource(R.string.state_loading)) {
    val pulse = if (LocalAccessibilityStyle.current.reduceMotion) {
        null
    } else {
        rememberInfiniteTransition(label = "loading").animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(700, easing = LinearEasing), RepeatMode.Reverse),
            label = "pulse"
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .graphicsLayer { alpha = pulse?.value ?: 0.75f }
    ) {
        SkeletonBlock(Modifier.fillMaxWidth().height(54.dp))
        Spacer(Modifier.height(22.dp))
        SkeletonBlock(Modifier.width(130.dp).height(30.dp))
        Spacer(Modifier.height(8.dp))
        SkeletonBlock(Modifier.width(180.dp).height(14.dp))
        Spacer(Modifier.height(16.dp))
        SkeletonBlock(Modifier.fillMaxWidth().height(230.dp))
    }
    Text(
        text = message,
        style = PixelTheme.typography.caption.copy(color = DetailColors.Muted),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SkeletonBlock(modifier: Modifier) {
    Box(modifier.pixelBackground(DetailColors.Card, 10.dp))
}

/** Nothing could be loaded at all. */
@Composable
internal fun LoadFailed(message: String, reason: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = message, style = PixelTheme.typography.metricValueLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            text = reason,
            style = PixelTheme.typography.body.copy(color = DetailColors.Muted),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        PillButton(stringResource(R.string.action_try_again), onRetry)
    }
}

/** There is nothing to show, and asking again from here would not help. */
@Composable
internal fun NothingToShow(message: String) {
    Text(
        text = message,
        style = PixelTheme.typography.metricValueLarge,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 72.dp)
    )
}

/** The data on screen is old; says from when, and offers to fetch again. */
@Composable
internal fun StaleBanner(message: String, busy: Boolean, onRetry: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .pixelBackground(DetailColors.Card, 14.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message,
            style = PixelTheme.typography.caption.copy(color = PixelWeatherPalette.TextPrimary),
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(10.dp))
        PillButton(stringResource(if (busy) R.string.state_updating else R.string.action_retry)) { if (!busy) onRetry() }
    }
}

@Composable
private fun PillButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .pixelBackground(DetailColors.CardRaised, 16.dp)
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            style = PixelTheme.typography.caption.copy(color = PixelWeatherPalette.TextPrimary),
            maxLines = 1
        )
    }
}
