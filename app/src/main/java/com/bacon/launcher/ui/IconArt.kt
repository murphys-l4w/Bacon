package com.bacon.launcher.ui

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * All icons are pre-rendered once on a background thread into two small bitmaps:
 *  - a crisp One UI style squircle with the icon artwork clipped to it
 *  - the same icon with a soft baked-in drop shadow for fast Canvas/ImageView use
 *
 * Baking the shadow once keeps every frame free of blur filters and layers.
 */
object IconArt {
    const val ICON_PX = 176
    const val PAD_PX = 22
    const val SHADOW_PX = 220
    const val ICON_IN_SHADOW_FRACTION = ICON_PX.toFloat() / SHADOW_PX.toFloat()

    /** Downward offset of the baked drop shadow, in [SHADOW_PX] bitmap pixels. */
    private const val SHADOW_DROP_PX = 5f
    private const val SHADOW_BLUR_PX = 9f
    private const val SHADOW_COLOR = 0x470B1220

    private fun buildSquirclePath(size: Float, n: Float = 4.6f, out: Path = Path()): Path {
        out.rewind()
        val a = size / 2f
        val c = a
        val steps = 132
        for (i in 0..steps) {
            val theta = (i.toFloat() / steps) * (2.0 * PI)
            val ct = cos(theta)
            val st = sin(theta)
            val x = c + a * (if (ct >= 0) 1f else -1f) * abs(ct).toFloat().pow(2f / n)
            val y = c + a * (if (st >= 0) 1f else -1f) * abs(st).toFloat().pow(2f / n)
            if (i == 0) out.moveTo(x, y) else out.lineTo(x, y)
        }
        out.close()
        return out
    }

    fun squirclePath(size: Float): Path = buildSquirclePath(size)

    /** Renders a launcher icon drawable into our squircle mask. */
    fun renderIcon(drawable: Drawable): Bitmap {
        val out = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val path = squirclePath(ICON_PX.toFloat())
        canvas.save()
        canvas.clipPath(path)
        if (drawable is AdaptiveIconDrawable) {
            drawable.setBounds(0, 0, ICON_PX, ICON_PX)
            drawable.draw(canvas)
        } else {
            // Legacy icons get a light tile and a small inset, like One UI's icon treatment.
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF3F5F9.toInt() }
            canvas.drawRect(0f, 0f, ICON_PX.toFloat(), ICON_PX.toFloat(), bg)
            val inset = (ICON_PX * 0.11f).roundToInt()
            val size = ICON_PX - inset * 2
            canvas.save()
            canvas.translate(inset.toFloat(), inset.toFloat())
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
            canvas.restore()
        }
        // Delicate inner edge highlight gives the squircle a little depth.
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = 0x24FFFFFF
        }
        canvas.drawPath(path, edge)
        canvas.restore()
        return out
    }

    fun withShadow(icon: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(SHADOW_PX, SHADOW_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // Soft drop shadow shaped like the icon's own silhouette. Using the squircle path
        // instead made the shadow poke out around icons whose plate is round, which reads
        // as a misaligned shadow. extractAlpha + BlurMaskFilter is the allocation-light
        // software-canvas way to blur the real alpha channel.
        val alpha = icon.extractAlpha()
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SHADOW_COLOR
            maskFilter = BlurMaskFilter(SHADOW_BLUR_PX, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawBitmap(alpha, PAD_PX.toFloat(), PAD_PX + SHADOW_DROP_PX, shadow)
        alpha.recycle()
        canvas.drawBitmap(icon, PAD_PX.toFloat(), PAD_PX.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** Temporary icon shown while the real one is still loading. */
    fun placeholder(label: String, seedKey: String): Bitmap {
        val palette = ColorUtil.palette(ColorUtil.fallbackAccent(seedKey))
        val out = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val path = squirclePath(ICON_PX.toFloat())
        canvas.save()
        canvas.clipPath(path)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, ICON_PX.toFloat(), ICON_PX.toFloat(),
                palette.light, palette.deep, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, ICON_PX.toFloat(), ICON_PX.toFloat(), bg)
        val letter = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "•"
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = ICON_PX * 0.46f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        val baseline = ICON_PX / 2f - (text.descent() + text.ascent()) / 2f
        canvas.drawText(letter, ICON_PX / 2f, baseline, text)
        canvas.restore()
        return out
    }
}

/** Low-cost "frosted glass" backdrop: downscale, blur the tiny bitmap, stretch on draw. */
object BlurUtil {
    fun frost(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        if (targetWidth <= 0 || targetHeight <= 0) {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        }
        val w = 96
        val h = max(1, (w.toFloat() * targetHeight / targetWidth).roundToInt())
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(small)
        val srcRect = centerCropRect(source.width, source.height, w, h)
        val dst = Rect(0, 0, w, h)
        canvas.drawBitmap(source, srcRect, dst, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        var current = pixels
        repeat(3) {
            current = boxBlur(current, w, h, 4)
        }
        val blurred = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        blurred.setPixels(current, 0, w, 0, 0, w, h)
        small.recycle()
        return blurred
    }

    fun averageLuminance(bitmap: Bitmap): Float {
        val w = bitmap.width
        val h = bitmap.height
        if (w == 0 || h == 0) return 0f
        val stepX = max(1, w / 24)
        val stepY = max(1, h / 24)
        var sum = 0f
        var count = 0
        var y = stepY / 2
        while (y < h) {
            var x = stepX / 2
            while (x < w) {
                val p = bitmap.getPixel(x, y)
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                sum += (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                count++
                x += stepX
            }
            y += stepY
        }
        return if (count == 0) 0f else sum / count
    }

    fun centerCropRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
        val srcAspect = srcW.toFloat() / srcH
        val dstAspect = dstW.toFloat() / dstH
        return if (srcAspect > dstAspect) {
            val cw = (srcH * dstAspect).roundToInt().coerceAtLeast(1)
            val left = (srcW - cw) / 2
            Rect(left, 0, left + cw, srcH)
        } else {
            val ch = (srcW / dstAspect).roundToInt().coerceAtLeast(1)
            val top = (srcH - ch) / 2
            Rect(0, top, srcW, top + ch)
        }
    }

    /** Center-crop a bitmap into an exact pixel size; used for full wallpapers. */
    fun centerCrop(source: Bitmap, targetW: Int, targetH: Int): Bitmap {
        if (targetW <= 0 || targetH <= 0) return source
        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val src = centerCropRect(source.width, source.height, targetW, targetH)
        canvas.drawBitmap(source, src, Rect(0, 0, targetW, targetH), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }

    private fun boxBlur(input: IntArray, w: Int, h: Int, r: Int): IntArray {
        val temp = IntArray(w * h)
        val out = IntArray(w * h)
        val window = r * 2 + 1
        // Horizontal
        for (y in 0 until h) {
            val row = y * w
            var sumA = 0; var sumR = 0; var sumG = 0; var sumB = 0
            for (i in -r..r) {
                val p = input[row + i.coerceIn(0, w - 1)]
                sumA += (p ushr 24) and 0xFF; sumR += (p ushr 16) and 0xFF
                sumG += (p ushr 8) and 0xFF; sumB += p and 0xFF
            }
            for (x in 0 until w) {
                temp[row + x] = ((sumA / window) shl 24) or ((sumR / window) shl 16) or ((sumG / window) shl 8) or (sumB / window)
                val outIdx = (x - r).coerceIn(0, w - 1)
                val inIdx = (x + r + 1).coerceIn(0, w - 1)
                val po = input[row + outIdx]
                val pi = input[row + inIdx]
                sumA += ((pi ushr 24) and 0xFF) - ((po ushr 24) and 0xFF)
                sumR += ((pi ushr 16) and 0xFF) - ((po ushr 16) and 0xFF)
                sumG += ((pi ushr 8) and 0xFF) - ((po ushr 8) and 0xFF)
                sumB += (pi and 0xFF) - (po and 0xFF)
            }
        }
        // Vertical
        for (x in 0 until w) {
            var sumA = 0; var sumR = 0; var sumG = 0; var sumB = 0
            for (i in -r..r) {
                val p = temp[i.coerceIn(0, h - 1) * w + x]
                sumA += (p ushr 24) and 0xFF; sumR += (p ushr 16) and 0xFF
                sumG += (p ushr 8) and 0xFF; sumB += p and 0xFF
            }
            for (y in 0 until h) {
                out[y * w + x] = ((sumA / window) shl 24) or ((sumR / window) shl 16) or ((sumG / window) shl 8) or (sumB / window)
                val outIdx = (y - r).coerceIn(0, h - 1)
                val inIdx = (y + r + 1).coerceIn(0, h - 1)
                val po = temp[outIdx * w + x]
                val pi = temp[inIdx * w + x]
                sumA += ((pi ushr 24) and 0xFF) - ((po ushr 24) and 0xFF)
                sumR += ((pi ushr 16) and 0xFF) - ((po ushr 16) and 0xFF)
                sumG += ((pi ushr 8) and 0xFF) - ((po ushr 8) and 0xFF)
                sumB += (pi and 0xFF) - (po and 0xFF)
            }
        }
        return out
    }
}
