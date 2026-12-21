package com.bacon.launcher.model

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import com.bacon.launcher.ui.ColorUtil
import com.bacon.launcher.ui.IconArt
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory icon cache. Real icons are rendered once on a background thread and
 * swapped in over lightweight letter placeholders, so the Home screen is usable
 * immediately even on a busy phone.
 */
class IconCache {
    data class Icon(
        val icon: Bitmap,
        val withShadow: Bitmap,
        val palette: ColorUtil.AccentPalette,
        val real: Boolean,
    )

    private val real = ConcurrentHashMap<String, Icon>()
    private val placeholders = ConcurrentHashMap<String, Icon>()

    fun getReal(key: String): Icon? = real[key]

    fun iconFor(entry: AppEntry): Icon {
        real[entry.key]?.let { return it }
        placeholders[entry.key]?.let { return it }
        val created = makePlaceholder(entry)
        placeholders[entry.key] = created
        return created
    }

    /** Called on a background thread after rendering an app's icon drawable. */
    fun makeIcon(drawable: Drawable, entry: AppEntry): Icon {
        val icon = IconArt.renderIcon(drawable)
        val palette = ColorUtil.accentFor(entry.key, entry.packageName, icon)
        val withShadow = IconArt.withShadow(icon)
        return Icon(icon = icon, withShadow = withShadow, palette = palette, real = true)
    }

    fun putReal(key: String, icon: Icon) {
        real[key] = icon
        placeholders.remove(key)
    }

    fun retainOnly(keys: Set<String>) {
        real.keys.retainAll(keys)
        placeholders.keys.retainAll(keys)
    }

    fun clear() {
        real.clear()
        placeholders.clear()
    }

    private fun makePlaceholder(entry: AppEntry): Icon {
        val icon = IconArt.placeholder(entry.label, entry.key)
        val palette = ColorUtil.palette(ColorUtil.fallbackAccent(entry.key))
        return Icon(icon = icon, withShadow = IconArt.withShadow(icon), palette = palette, real = false)
    }
}
