package com.sparkweather.app.widget

import com.sparkweather.core.model.PixelScale
import java.util.Locale

/** How a widget is drawn. */
internal data class WidgetLook(
    val material: WidgetMaterial = WidgetMaterial.SKY,
    /** Of the glass, see [WidgetGround]. The sky is always closed. */
    val opacity: Float = WidgetSettings.DEFAULT_OPACITY,
    /** Null follows the Pixel Size of the app. */
    val pixelSizePx: Float? = null
) {
    fun cell(appPixelSizePx: Float): Int = PixelScale.clean(pixelSizePx ?: appPixelSizePx).toInt()
}

/**
 * What the user chose for one placed widget, besides its city. Whatever was never chosen is null, and
 * for the forecast widgets no [material] means the drawing of version 1.2 ([WidgetRenderer]): a widget
 * that is on somebody's home screen never changes its looks by itself.
 */
internal data class WidgetSettings(
    val material: WidgetMaterial? = null,
    val opacity: Float = DEFAULT_OPACITY,
    val pixelSizePx: Float? = null,
    /** The lines of a details widget or the one card of a tile, in the order they were picked. */
    val items: List<TileMetric>? = null,
    /** The sea stands still. */
    val isStill: Boolean = false
) {
    /** Null for the drawing of version 1.2, which has no looks to choose from. */
    fun look(kind: WidgetKind): WidgetLook? {
        val shown = material ?: if (kind == WidgetKind.FORECAST) return null else WidgetMaterial.SKY
        return WidgetLook(shown, opacity, pixelSizePx)
    }

    fun items(kind: WidgetKind): List<TileMetric> = when (kind) {
        WidgetKind.DETAILS -> items ?: TileMetric.Usual
        WidgetKind.TILE -> listOf(items?.firstOrNull() ?: DEFAULT_TILE)
        else -> emptyList()
    }

    fun encode(): String = buildList {
        material?.let { add("look=$it") }
        if (opacity != DEFAULT_OPACITY) add(String.format(Locale.ROOT, "opacity=%.2f", opacity))
        pixelSizePx?.let { add("pixels=$it") }
        items?.let { add("items=" + it.joinToString(",")) }
        if (isStill) add("still=1")
    }.joinToString(" ")

    companion object {
        const val DEFAULT_OPACITY = 0.2f
        val DEFAULT_TILE = TileMetric.UV

        /** Null, as every widget of version 1.2 has stored, and anything unknown read as never chosen. */
        fun decode(stored: String?): WidgetSettings {
            val parts = stored.orEmpty().split(' ').mapNotNull { part ->
                part.indexOf('=').takeIf { it > 0 }?.let { part.substring(0, it) to part.substring(it + 1) }
            }.toMap()
            return WidgetSettings(
                material = WidgetMaterial.entries.firstOrNull { it.name == parts["look"] },
                opacity = parts["opacity"]?.toFloatOrNull()?.takeIf { it in 0f..1f } ?: DEFAULT_OPACITY,
                pixelSizePx = parts["pixels"]?.toFloatOrNull()?.takeIf { it.isFinite() }?.let(PixelScale::clean),
                items = parts["items"]?.split(',')
                    ?.mapNotNull { name -> TileMetric.entries.firstOrNull { it.name == name } }?.distinct(),
                isStill = parts["still"] == "1"
            )
        }
    }
}
