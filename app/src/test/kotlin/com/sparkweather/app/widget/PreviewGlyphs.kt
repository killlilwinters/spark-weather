package com.sparkweather.app.widget

import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.font.FontRenderContext
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.File
import kotlin.math.ceil

/**
 * The fonts of the app drawn by the JVM. `WIDGET_PREVIEW_FONTS` may name a folder with
 * `inter_350.ttf`, `inter_400.ttf` and `inter_600.ttf`, cut from the variable font, whose weights
 * the JVM cannot set itself; without them every weight is the regular one.
 */
internal object PreviewOutlines : WidgetOutlines {
    private val res = listOf(File("../core/designsystem/src/main/res/font"), File("core/designsystem/src/main/res/font")).first { it.isDirectory }
    private val cut = System.getenv("WIDGET_PREVIEW_FONTS")?.let(::File)

    private fun inter(weight: Int): Font =
        Font.createFont(Font.TRUETYPE_FONT, cut?.resolve("inter_$weight.ttf")?.takeIf { it.isFile } ?: res.resolve("inter_var.ttf"))

    private val fonts = mapOf(
        WidgetFace.PIXEL to Font.createFont(Font.TRUETYPE_FONT, res.resolve("dotgothic16_regular.ttf")),
        WidgetFace.LIGHT to inter(350),
        WidgetFace.REGULAR to inter(400),
        WidgetFace.SEMIBOLD to inter(600)
    )

    private val context = FontRenderContext(AffineTransform(), true, true)

    override fun advance(text: String, face: WidgetFace, px: Float): Float =
        if (text.isEmpty()) 0f else fonts.getValue(face).deriveFont(px).getStringBounds(text, context).width.toFloat()

    override fun fill(text: String, face: WidgetFace, px: Float, x: Float): TextMask {
        val outline = fonts.getValue(face).deriveFont(px).createGlyphVector(context, text)
        val baseline = ceil(px * 1.05f).toInt()
        val width = ceil(outline.logicalBounds.width).toInt().coerceAtLeast(1) + 4
        val height = baseline + ceil(px * 0.35f).toInt()
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            color = Color.WHITE
            val nudge = if (face == WidgetFace.PIXEL) px * PIXEL_FONT_OFFSET else 0f
            fill(outline.getOutline(x - nudge, baseline - nudge))
            dispose()
        }
        return TextMask(width, height, baseline, ByteArray(width * height) { (image.getRGB(it % width, it / width) ushr 24).toByte() })
    }
}
