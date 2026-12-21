package com.bacon.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.bacon.launcher.model.WallpaperData
import kotlin.math.max

/**
 * Draws the static wallpaper full-bleed with a gentle parallax while pages scroll.
 * A single hardware-scaled bitmap draw per frame keeps this layer essentially free.
 */
class WallpaperView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private var bitmap: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private var parallaxFraction = 0f

    fun setWallpaper(data: WallpaperData?) {
        bitmap = data?.bitmap
        invalidate()
    }

    /** -1..1 across all home pages; positive means the user moved toward the right. */
    fun setParallax(fraction: Float) {
        val clamped = fraction.coerceIn(-1.2f, 1.2f)
        if (clamped != parallaxFraction) {
            parallaxFraction = clamped
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val bmp = bitmap
        val w = width.toFloat()
        val h = height.toFloat()
        if (bmp == null || w <= 0f || h <= 0f) {
            canvas.drawColor(0xFF0A101C.toInt())
            return
        }
        val scale = max(w / bmp.width, h / bmp.height) * 1.10f
        canvas.save()
        canvas.translate(w / 2f - parallaxFraction * w * 0.04f, h / 2f)
        canvas.scale(scale, scale)
        canvas.drawBitmap(bmp, -bmp.width / 2f, -bmp.height / 2f, paint)
        canvas.restore()
    }
}
