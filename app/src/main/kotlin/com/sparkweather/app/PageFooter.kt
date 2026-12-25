package com.sparkweather.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.sparkweather.core.designsystem.PixelTheme
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.designsystem.PixelWeatherPalette
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.shaders.LocalAccessibilityStyle
import com.sparkweather.core.shaders.PixelLiquidGlassCard
import java.util.Locale
import kotlin.math.roundToInt

internal const val ISSUES_URL = "https://github.com/killlilwinters/spark-weather/issues"

/** Height over width of the iOS card, 330 x 1060 px: 64% as tall as the square cards above it. */
private const val ISSUE_CARD_ASPECT = 330f / 1060f

/** The wide card that closes the grid. Grows past its iOS proportions only for large text. */
@Composable
internal fun ReportIssueCard(modifier: Modifier = Modifier) {
    val typo = PixelTheme.typography
    val context = LocalContext.current
    PixelLiquidGlassCard(
        cornerRadius = 28.dp,
        modifier = modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val height = (constraints.maxWidth * ISSUE_CARD_ASPECT).roundToInt()
                val placeable = measurable.measure(constraints.copy(minHeight = height))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .semantics(mergeDescendants = true) { role = Role.Button }
            .quietClickable { context.openLink(Uri.parse("$ISSUES_URL/new")) }
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 16.dp, top = 15.dp, bottom = 13.dp)) {
            Box(modifier = Modifier.padding(top = 2.dp)) {
                PixelTinyIcon(type = "bubble", tint = Color(0x59FFFFFF), modifier = Modifier.size(36.4.dp))
                PixelTinyIcon(type = "bubble_mark", tint = Color.White, modifier = Modifier.size(36.4.dp))
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = stringResource(R.string.footer_report_issue_title), style = typo.metricValue)
                Text(
                    text = stringResource(R.string.footer_report_issue_body),
                    style = typo.body
                )
            }
        }
    }
}

@Composable
internal fun OpenInMapsRow(location: SavedLocation, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        HorizontalDivider(color = Color(0x4DFFFFFF), thickness = 1.dp)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .semantics(mergeDescendants = true) { role = Role.Button }
                .quietClickable { context.openInMaps(location.latitude, location.longitude, location.name) }
        ) {
            Text(
                text = stringResource(R.string.footer_open_in_maps),
                style = PixelTheme.typography.body.copy(color = PixelWeatherPalette.TextPrimary),
                modifier = Modifier.weight(1f)
            )
            PixelTinyIcon(
                type = "open_out",
                tint = PixelWeatherPalette.TextSecondary,
                modifier = Modifier.size(15.dp)
            )
        }
        HorizontalDivider(color = Color(0x4DFFFFFF), thickness = 1.dp)
    }
}

/** Google Maps if installed, else any other maps app, else Google Maps on the web. */
private fun Context.openInMaps(latitude: Double, longitude: Double, name: String) {
    val point = String.format(Locale.US, "%.5f,%.5f", latitude, longitude)
    val pin = Uri.parse("geo:$point?q=$point(${Uri.encode(name)})")
    val opened = runCatching {
        startActivity(Intent(Intent.ACTION_VIEW, pin).setPackage("com.google.android.apps.maps"))
    }.isSuccess || runCatching { startActivity(Intent(Intent.ACTION_VIEW, pin)) }.isSuccess
    if (!opened) openLink(Uri.parse("https://www.google.com/maps/search/?api=1&query=$point"))
}

internal fun Context.openLink(uri: Uri) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
}

/** Where the data comes from, with links, and above it a [note] when there is something to say about its age. */
@Composable
internal fun DataCredits(note: String? = null, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val typo = PixelTheme.typography
    val style = typo.caption.copy(
        color = if (LocalAccessibilityStyle.current.increaseContrast) PixelWeatherPalette.TextMuted else Color(0x99DDE7F2),
        textAlign = TextAlign.Center
    )
    val prefix = stringResource(R.string.footer_credits_prefix)
    val middle = stringResource(R.string.footer_credits_middle)
    val text = remember(context, prefix, middle) {
        val underlined = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
        fun AnnotatedString.Builder.link(name: String, url: String) =
            withLink(LinkAnnotation.Url(url, underlined) { context.openLink(Uri.parse(url)) }) { append(name) }
        buildAnnotatedString {
            append(prefix)
            link("Open-Meteo", "https://open-meteo.com/")
            append(middle)
            link("SunCalc", "https://github.com/shred/commons-suncalc")
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier.fillMaxWidth()) {
        if (note != null) Text(text = note, style = style)
        Text(text = text, style = style)
    }
}
