package com.bacon.launcher.model

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import com.bacon.launcher.Prefs
import com.bacon.launcher.ui.BlurUtil
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

data class WallpaperData(
    val id: String,
    val bitmap: Bitmap,
    val frost: Bitmap,
    val isLight: Boolean,
)

/**
 * Loads bundled fluid wallpapers (tiny WebP assets) and user-picked gallery photos.
 * All heavy work runs off the main thread; a low-resolution blurred copy powers the
 * frosted app drawer without any live blur cost while scrolling.
 */
object WallpaperStore {
    private const val ASSET_DIR = "wallpapers"
    private const val CUSTOM_FILE = "custom_wallpaper.jpg"
    private const val MAX_DECODE_EDGE = 3200

    fun customFile(context: Context): File = File(context.filesDir, CUSTOM_FILE)

    fun hasCustomWallpaper(context: Context): Boolean = customFile(context).let { it.exists() && it.length() > 0 }

    /**
     * Blocking. Returns the wallpaper sized to the screen, a frosted 96px-wide copy,
     * and whether the wallpaper is light (so Home can switch to dark text).
     */
    fun load(context: Context, id: String, targetW: Int, targetH: Int): WallpaperData? {
        val safeId = if (id == Prefs.WALLPAPER_CUSTOM && !hasCustomWallpaper(context)) Prefs.WALLPAPER_DEFAULT else id
        val raw: Bitmap? = try {
            if (safeId == Prefs.WALLPAPER_CUSTOM) {
                BitmapFactory.decodeFile(customFile(context).absolutePath)
            } else {
                context.assets.open("$ASSET_DIR/$safeId.webp").use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }
        } catch (_: Throwable) {
            null
        }
        if (raw == null) {
            return if (safeId != Prefs.WALLPAPER_DEFAULT) load(context, Prefs.WALLPAPER_DEFAULT, targetW, targetH) else null
        }
        val fitted = BlurUtil.centerCrop(raw, targetW, targetH)
        if (fitted !== raw) raw.recycle()
        val frost = BlurUtil.frost(fitted, targetW, targetH)
        val isLight = BlurUtil.averageLuminance(frost) > 0.60f
        return WallpaperData(id = safeId, bitmap = fitted, frost = frost, isLight = isLight)
    }

    /** Blocking. Decodes a gallery image, crops it to the screen and stores a JPEG copy. */
    fun saveCustom(context: Context, uri: Uri, targetW: Int, targetH: Int): Boolean {
        val source = try {
            decodeScaled(context, uri)
        } catch (_: Throwable) {
            null
        } ?: return false
        val cropped = try {
            BlurUtil.centerCrop(source, targetW, targetH)
        } catch (_: Throwable) {
            null
        }
        if (cropped == null) {
            source.recycle()
            return false
        }
        if (cropped !== source) source.recycle()
        return try {
            val tmp = File(context.filesDir, "$CUSTOM_FILE.tmp")
            FileOutputStream(tmp).use { out ->
                cropped.compress(Bitmap.CompressFormat.JPEG, 91, out)
            }
            cropped.recycle()
            val dst = customFile(context)
            if (dst.exists()) dst.delete()
            tmp.renameTo(dst) && dst.length() > 0
        } catch (_: Throwable) {
            false
        }
    }

    /** Blocking. Small preview bitmap for Settings' wallpaper strip. */
    fun loadPreview(context: Context, id: String, width: Int, height: Int): Bitmap? {
        val raw: Bitmap? = try {
            if (id == Prefs.WALLPAPER_CUSTOM) {
                if (!hasCustomWallpaper(context)) return null
                decodeFileScaled(customFile(context), max(width, height) * 2)
            } else {
                context.assets.open("$ASSET_DIR/$id.webp").use { stream -> BitmapFactory.decodeStream(stream) }
            }
        } catch (_: Throwable) {
            null
        }
        if (raw == null) return null
        val out = BlurUtil.centerCrop(raw, width, height)
        if (out !== raw) raw.recycle()
        return out
    }

    private fun decodeScaled(context: Context, uri: Uri): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val w = info.size.width
                val h = info.size.height
                val edge = max(w, h)
                if (edge > MAX_DECODE_EDGE && edge > 0) {
                    val s = MAX_DECODE_EDGE.toFloat() / edge
                    decoder.setTargetSize(max(1, (w * s).roundToInt()), max(1, (h * s).roundToInt()))
                }
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            var sample = 1
            val edge = max(bounds.outWidth, bounds.outHeight)
            if (edge > 0) {
                while (edge / sample > MAX_DECODE_EDGE) sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }
    }

    private fun decodeFileScaled(file: File, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > maxEdge) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)
    }
}
