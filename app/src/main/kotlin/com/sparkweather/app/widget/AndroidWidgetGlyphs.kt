package com.sparkweather.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import com.sparkweather.core.designsystem.R as DesignR

/** Letters as Android draws them, from the app's own fonts and the system's where those have none. */
internal class AndroidWidgetOutlines(context: Context) : WidgetOutlines {
    private val pixel = context.resources.getFont(DesignR.font.dotgothic16_regular)

    /** One paint for each face. Setting an axis of a variable font makes it anew, so it is done once. */
    private val paints = WidgetFace.entries.associateWith { face ->
        Paint().apply {
            isAntiAlias = true
            isLinearText = true
            hinting = Paint.HINTING_OFF
            when (face) {
                WidgetFace.PIXEL -> typeface = pixel
                else -> {
                    val font = Font.Builder(context.resources, DesignR.font.inter_var)
                        .setWeight(face.weight)
                        .setFontVariationSettings("'wght' ${face.weight}")
                        .build()
                    typeface = Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
                        // Without it Android would think the letters it draws are not bold enough
                        .setStyle(font.style)
                        .setSystemFallback("sans-serif")
                        .build()
                }
            }
        }
    }

    private val WidgetFace.weight: Int
        get() = when (this) {
            WidgetFace.LIGHT -> 350
            WidgetFace.SEMIBOLD -> 600
            else -> 400
        }

    @Synchronized
    override fun advance(text: String, face: WidgetFace, px: Float): Float =
        paints.getValue(face).apply { textSize = px }.measureText(text)

    @Synchronized
    override fun fill(text: String, face: WidgetFace, px: Float, x: Float): TextMask {
        val paint = paints.getValue(face)
        paint.textSize = px
        val baseline = ceil(px * 1.05f).toInt()
        val width = ceil(paint.measureText(text)).toInt().coerceAtLeast(1) + 4
        val height = baseline + ceil(px * 0.35f).toInt()
        // Filling the outline is exact, unlike hinted glyph rasterisation
        val path = Path()
        val nudge = if (face == WidgetFace.PIXEL) px * PIXEL_FONT_OFFSET else 0f
        paint.getTextPath(text, 0, text.length, x - nudge, baseline - nudge, path)
        val bitmap = createBitmap(width, height)
        Canvas(bitmap).drawPath(path, paint)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        bitmap.recycle()
        return TextMask(width, height, baseline, ByteArray(pixels.size) { (pixels[it] ushr 24).toByte() })
    }
}

/** Lossless WebP: it keeps the hard edges and is far smaller than the pixels. */
internal fun encode(pixels: IntArray, width: Int, height: Int): ByteArray {
    val bitmap = createBitmap(width, height)
    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    val out = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 75, out)
    bitmap.recycle()
    return out.toByteArray()
}
