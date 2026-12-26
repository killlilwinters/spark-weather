package com.sparkweather.app.widget

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.util.SizeF
import android.widget.RemoteViews
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sparkweather.app.R
import com.sparkweather.app.detail.DetailCard
import com.sparkweather.app.detail.DetailColors
import com.sparkweather.app.detail.DetailHeaderHeight
import com.sparkweather.app.detail.Footnote
import com.sparkweather.app.detail.LabelledSlider
import com.sparkweather.app.detail.LocalPixelCell
import com.sparkweather.app.detail.RowRule
import com.sparkweather.app.detail.SectionTitle
import com.sparkweather.app.detail.SegmentedToggle
import com.sparkweather.app.detail.SheetText
import com.sparkweather.app.detail.SwitchRow
import com.sparkweather.app.detail.cornerInsets
import com.sparkweather.app.displayLocationName
import com.sparkweather.app.rememberAppStrings
import com.sparkweather.core.designsystem.PixelTinyIcon
import com.sparkweather.core.model.AppPreferences
import com.sparkweather.core.model.PixelScale
import com.sparkweather.core.model.SavedLocation
import com.sparkweather.core.shaders.PixelLiquidGlassCircleButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** What is chosen on the setup screen, until it is stored all at once. */
@Stable
internal class WidgetDraft(val kind: WidgetKind, location: SavedLocation, settings: WidgetSettings) {
    var location by mutableStateOf(location)
    var settings by mutableStateOf(settings)

    /** Picks a card of a tile, or adds a line to the details and takes it away again. */
    fun pick(metric: TileMetric) {
        val items = settings.items(kind)
        settings = settings.copy(
            items = if (kind == WidgetKind.TILE) listOf(metric) else if (metric in items) items - metric else items + metric
        )
    }

    companion object {
        /** Null is the drawing of version 1.2, which only the forecast widgets have. */
        fun looks(kind: WidgetKind): List<WidgetMaterial?> =
            if (kind == WidgetKind.FORECAST) listOf(null) + WidgetMaterial.entries else WidgetMaterial.entries
    }
}

/** The widget as it will be, over the wallpaper it will lie on, and below it everything there is to choose. */
@Composable
internal fun WidgetSetupScreen(
    widgetId: Int,
    draft: WidgetDraft,
    locations: List<SavedLocation>,
    prefs: AppPreferences,
    size: SizeF,
    onClose: () -> Unit,
    onDone: () -> Unit
) {
    Column(Modifier.fillMaxSize().statusBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        WidgetPreviewBox(widgetId, draft, prefs, size)
        SetupPanel(draft, locations, prefs, onClose, onDone, Modifier.weight(1f))
    }
}

@Composable
private fun WidgetPreviewBox(widgetId: Int, draft: WidgetDraft, prefs: AppPreferences, size: SizeF) {
    val context = LocalContext.current
    val screen = LocalConfiguration.current
    val scale = minOf(1f, (screen.screenWidthDp - 32f) / size.width, screen.screenHeightDp * MOST_OF_SCREEN / size.height)
    // Not the app's context, which is a moment late when its language was just changed
    val previewer = remember(prefs, size) { WidgetPreviewer(widgetId, context, prefs, draft.kind, size) }
    var views by remember { mutableStateOf<RemoteViews?>(null) }
    LaunchedEffect(previewer) {
        var film: Job? = null
        snapshotFlow { draft.location to draft.settings }.conflate().collect { (location, settings) ->
            film?.cancel()
            views = withContext(Dispatchers.Default) { previewer.still(location, settings) }
            film = launch(Dispatchers.Default) {
                // Not while something is still being changed: a film takes seconds
                delay(FILM_AFTER_MS)
                previewer.moving(location, settings) { isActive }?.let { withContext(Dispatchers.Main) { views = it } }
            }
        }
    }
    val spoken = stringResource(R.string.widget_setup_preview)
    Box(
        Modifier
            .padding(vertical = 18.dp)
            .size((size.width * scale).dp, (size.height * scale).dp)
            .clearAndSetSemantics { contentDescription = spoken },
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { host ->
                AppWidgetHostView(host).apply {
                    setAppWidget(widgetId, AppWidgetManager.getInstance(host).getAppWidgetInfo(widgetId))
                    setPadding(0, 0, 0, 0)
                }
            },
            update = { host -> views?.let(host::updateAppWidget) },
            modifier = Modifier
                .requiredSize(size.width.dp, size.height.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
        )
    }
}

@Composable
private fun SetupPanel(
    draft: WidgetDraft,
    locations: List<SavedLocation>,
    prefs: AppPreferences,
    onClose: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier
) {
    val layer = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    val cell = LocalPixelCell.current
    Box(
        modifier
            .fillMaxWidth()
            .onGloballyPositioned { origin = it.positionInRoot() }
            // Its own surface, so that the corners can be erased from it
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val insets = cornerInsets(PANEL_CORNER.toPx(), cell)
                onDrawWithContent {
                    drawRect(DetailColors.Sheet)
                    drawContent()
                    insets.forEachIndexed { row, inset ->
                        val corner = Size(inset, cell)
                        drawRect(Color.Black, Offset(0f, row * cell), corner, blendMode = BlendMode.Clear)
                        drawRect(Color.Black, Offset(this.size.width - inset, row * cell), corner, blendMode = BlendMode.Clear)
                    }
                }
            },
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            Modifier
                .fillMaxSize()
                // Kept as a layer for the buttons to refract
                .drawWithContent {
                    layer.record {
                        drawRect(DetailColors.Sheet)
                        this@drawWithContent.drawContent()
                    }
                    drawLayer(layer)
                }
                .verticalScroll(rememberScrollState())
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(Modifier.widthIn(max = MOST_WIDTH)) {
                Box(Modifier.fillMaxWidth().height(DetailHeaderHeight), contentAlignment = Alignment.Center) {
                    Text(text = stringResource(R.string.widget_setup_title), style = SheetText.heading)
                }
                LookOptions(draft, prefs)
                ItemOptions(draft)
                CityOptions(draft, locations)
            }
        }
        Box(Modifier.widthIn(max = MOST_WIDTH).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            PanelButton("close", stringResource(R.string.action_close), onClose, prefs, layer, origin, Modifier.align(Alignment.TopStart))
            PanelButton("check", stringResource(R.string.action_done), onDone, prefs, layer, origin, Modifier.align(Alignment.TopEnd))
        }
    }
}

@Composable
private fun PanelButton(
    icon: String,
    spoken: String,
    onClick: () -> Unit,
    prefs: AppPreferences,
    layer: GraphicsLayer,
    origin: Offset,
    modifier: Modifier
) = PixelLiquidGlassCircleButton(
    onClick = onClick,
    size = 48.dp,
    customBackdropLayer = layer,
    customBackdropRootOrigin = origin,
    pixelSizePxOverride = prefs.pixelSizePx,
    tintAmountOverride = prefs.tintAmount,
    modifier = modifier.semantics { contentDescription = spoken }
) {
    PixelTinyIcon(type = icon, modifier = Modifier.align(Alignment.Center).size(20.dp))
}

@Composable
private fun LookOptions(draft: WidgetDraft, prefs: AppPreferences) {
    val settings = draft.settings
    val looks = remember(draft.kind) { WidgetDraft.looks(draft.kind) }
    // What a widget without a choice looks like depends on its kind
    val shown = settings.look(draft.kind)?.material
    Spacer(Modifier.height(6.dp))
    SegmentedToggle(
        options = looks.map { stringResource(it.nameRes) },
        selected = looks.indexOf(shown),
        onSelect = { draft.settings = draft.settings.copy(material = looks[it]) }
    )
    Footnote(stringResource(shown.noteRes))
    if (shown == null) return

    Spacer(Modifier.height(16.dp))
    DetailCard(padding = 0.dp, margin = 12.dp) {
        if (shown != WidgetMaterial.SKY) {
            val percent = (settings.opacity * 100).roundToInt()
            Column(Modifier.padding(horizontal = 16.dp)) {
                LabelledSlider(
                    title = stringResource(R.string.settings_glass_opacity),
                    value = settings.opacity,
                    shown = stringResource(R.string.percent, percent),
                    spoken = stringResource(R.string.settings_percent_spoken, percent),
                    ends = stringResource(R.string.settings_opacity_clear) to stringResource(R.string.settings_opacity_frosted),
                    pixelSizePx = prefs.pixelSizePx,
                    // In steps as stored, or every hair's breadth would draw the preview anew
                    onChange = { draft.settings = draft.settings.copy(opacity = (it * 100).roundToInt() / 100f) },
                    onCommit = {}
                )
                if (prefs.reduceTransparency) Text(stringResource(R.string.settings_reduce_transparency_note), style = SheetText.note)
            }
        }
        if (draft.kind == WidgetKind.WAVES) {
            SwitchRow(
                title = stringResource(R.string.widget_setup_moving),
                caption = stringResource(R.string.widget_setup_moving_note),
                checked = !settings.isStill,
                onCheckedChange = { draft.settings = draft.settings.copy(isStill = !it) },
                pixelSizePx = prefs.pixelSizePx,
                tint = prefs.tintAmount
            )
        }
        SwitchRow(
            title = stringResource(R.string.widget_setup_app_pixels),
            caption = stringResource(R.string.widget_setup_app_pixels_note),
            checked = settings.pixelSizePx == null,
            onCheckedChange = { draft.settings = draft.settings.copy(pixelSizePx = if (it) null else PixelScale.clean(prefs.pixelSizePx)) },
            pixelSizePx = prefs.pixelSizePx,
            tint = prefs.tintAmount
        )
        settings.pixelSizePx?.let { own ->
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
                LabelledSlider(
                    title = stringResource(R.string.settings_pixel_size),
                    value = PixelScale.position(own),
                    shown = PixelScale.label(own),
                    spoken = stringResource(R.string.settings_pixel_scale_spoken, PixelScale.label(own).removeSuffix("x")),
                    ends = stringResource(R.string.settings_pixel_fine) to stringResource(R.string.settings_pixel_bold),
                    pixelSizePx = prefs.pixelSizePx,
                    onChange = { draft.settings = draft.settings.copy(pixelSizePx = PixelScale.atPosition(it)) },
                    onCommit = {}
                )
            }
        }
    }
}

@Composable
private fun ItemOptions(draft: WidgetDraft) {
    val isSingle = draft.kind == WidgetKind.TILE
    if (!isSingle && draft.kind != WidgetKind.DETAILS) return
    val picked = draft.settings.items(draft.kind)
    SectionTitle(stringResource(if (isSingle) R.string.widget_setup_card else R.string.widget_setup_details))
    DetailCard(padding = 0.dp, margin = 12.dp, modifier = if (isSingle) Modifier.selectableGroup() else Modifier) {
        (if (isSingle) TileMetric.OfTiles else TileMetric.entries).forEachIndexed { i, metric ->
            if (i > 0) RowRule()
            val place = picked.indexOf(metric)
            ChoiceRow(
                isChosen = place >= 0,
                isSingle = isSingle,
                icon = metric.icon,
                name = stringResource(metric.nameRes),
                order = if (!isSingle && place >= 0) place + 1 else null
            ) { draft.pick(metric) }
        }
    }
    if (!isSingle) Footnote(stringResource(R.string.widget_setup_details_note))
}

@Composable
private fun CityOptions(draft: WidgetDraft, locations: List<SavedLocation>) {
    val strings = rememberAppStrings()
    SectionTitle(stringResource(R.string.widget_config_title))
    val hasIcons = locations.any { it.isCurrentLocation }
    DetailCard(padding = 0.dp, margin = 12.dp, modifier = Modifier.selectableGroup()) {
        locations.forEachIndexed { i, location ->
            if (i > 0) RowRule()
            ChoiceRow(
                isChosen = location.id == draft.location.id,
                isSingle = true,
                icon = if (location.isCurrentLocation) "nav" else null,
                hasIconColumn = hasIcons,
                name = strings.displayLocationName(location),
                note = if (location.isCurrentLocation) stringResource(R.string.my_location) else null
            ) { draft.location = location }
        }
    }
}

/** One of a list of choices: a check mark on the one that is chosen, or its place where several are. */
@Composable
private fun ChoiceRow(
    isChosen: Boolean,
    isSingle: Boolean,
    icon: String?,
    name: String,
    note: String? = null,
    order: Int? = null,
    hasIconColumn: Boolean = true,
    onChoose: () -> Unit
) {
    val choice = if (isSingle) {
        Modifier.selectable(isChosen, interactionSource = null, indication = null, role = Role.RadioButton, onClick = onChoose)
    } else {
        Modifier.toggleable(isChosen, interactionSource = null, indication = null, role = Role.Checkbox) { onChoose() }
    }
    Row(
        modifier = Modifier.fillMaxWidth().then(choice).heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (icon != null) PixelTinyIcon(type = icon, modifier = Modifier.size(20.dp)) else if (hasIconColumn) Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text(text = name, style = SheetText.row, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (note != null) Text(text = note, style = SheetText.note)
        }
        if (order != null) Text(text = "$order", style = SheetText.row.copy(color = DetailColors.Accent))
        if (isChosen) PixelTinyIcon(type = "check", tint = DetailColors.Accent, modifier = Modifier.size(20.dp)) else Spacer(Modifier.width(20.dp))
    }
}

private val WidgetMaterial?.nameRes: Int
    get() = when (this) {
        null -> R.string.widget_look_classic
        WidgetMaterial.SKY -> R.string.widget_look_sky
        WidgetMaterial.GLASS -> R.string.widget_look_glass
        WidgetMaterial.TINTED -> R.string.widget_look_tinted
    }

private val WidgetMaterial?.noteRes: Int
    get() = when (this) {
        null -> R.string.widget_look_classic_note
        WidgetMaterial.SKY -> R.string.widget_look_sky_note
        WidgetMaterial.GLASS -> R.string.widget_look_glass_note
        WidgetMaterial.TINTED -> R.string.widget_look_tinted_note
    }

/** A large widget is shown smaller, so that there is room for what can be chosen. */
private const val MOST_OF_SCREEN = 0.36f
private const val FILM_AFTER_MS = 600L
private val PANEL_CORNER = 28.dp
private val MOST_WIDTH = 560.dp
