package com.bacon.launcher.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.View
import android.view.WindowManager
import com.bacon.launcher.Prefs

/** Draws behind the system bars; screens handle their own insets. */
fun Activity.enableEdgeToEdge() {
    val window = window
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        window.setDecorFitsSystemWindows(false)
    } else {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
    }
    @Suppress("DEPRECATION")
    window.statusBarColor = Color.TRANSPARENT
    @Suppress("DEPRECATION")
    window.navigationBarColor = Color.TRANSPARENT
}

/** Full display size in pixels (independent of window insets). */
fun screenSize(context: Context): Pair<Int, Int> {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            val wm = context.getSystemService(WindowManager::class.java)
            val bounds = wm?.currentWindowMetrics?.bounds
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        } catch (_: Throwable) {
            // Fall through to the legacy display metrics.
        }
    }
    val dm = DisplayMetrics()
    @Suppress("DEPRECATION")
    val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    @Suppress("DEPRECATION")
    wm?.defaultDisplay?.getRealMetrics(dm)
    val w = if (dm.widthPixels > 0) dm.widthPixels else context.resources.displayMetrics.widthPixels
    val h = if (dm.heightPixels > 0) dm.heightPixels else context.resources.displayMetrics.heightPixels
    return w to h
}

/** Density helpers used everywhere instead of XML dimensions. */
fun Context.dp(value: Float): Float = value * resources.displayMetrics.density

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()

fun Context.sp(value: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

fun View.dp(value: Float): Float = context.dp(value)

fun View.dp(value: Int): Int = context.dp(value)

fun Context.sans(weight: Int = Typeface.NORMAL): Typeface = when (weight) {
    Typeface.BOLD -> Typeface.create("sans-serif", Typeface.BOLD)
    Typeface.BOLD_ITALIC -> Typeface.create("sans-serif", Typeface.BOLD)
    else -> Typeface.create("sans-serif", weight)
}

fun Context.sansMedium(): Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

/** One UI uses a large, friendly time/date clock with a lighter weight. */
fun Context.sansLight(): Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)

fun roundedDrawable(color: Int, radiusPx: Float, strokePx: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = radiusPx
        setColor(color)
        if (strokePx > 0) setStroke(strokePx, strokeColor)
    }

fun topRoundedDrawable(color: Int, radiusPx: Float): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadii = floatArrayOf(radiusPx, radiusPx, radiusPx, radiusPx, 0f, 0f, 0f, 0f)
        setColor(color)
    }

fun ovalDrawable(color: Int, strokePx: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        if (strokePx > 0) setStroke(strokePx, strokeColor)
    }

fun rippleRounded(
    normal: Int,
    ripple: Int,
    radiusPx: Float,
    strokePx: Int = 0,
    strokeColor: Int = 0,
): RippleDrawable {
    val content = roundedDrawable(normal, radiusPx, strokePx, strokeColor)
    return RippleDrawable(ColorStateList.valueOf(ripple), content, null)
}

fun rippleOval(normal: Int, ripple: Int, strokePx: Int = 0, strokeColor: Int = 0): RippleDrawable {
    val content = ovalDrawable(normal, strokePx, strokeColor)
    return RippleDrawable(ColorStateList.valueOf(ripple), content, null)
}

/** Blends two ARGB colours; fraction 0 returns [a], 1 returns [b]. */
fun blendColors(a: Int, b: Int, fraction: Float): Int {
    val f = fraction.coerceIn(0f, 1f)
    val inv = 1f - f
    return Color.argb(
        (Color.alpha(a) * inv + Color.alpha(b) * f + 0.5f).toInt(),
        (Color.red(a) * inv + Color.red(b) * f + 0.5f).toInt(),
        (Color.green(a) * inv + Color.green(b) * f + 0.5f).toInt(),
        (Color.blue(a) * inv + Color.blue(b) * f + 0.5f).toInt(),
    )
}

fun withAlpha(color: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    return (color and 0x00FFFFFF) or (a shl 24)
}

fun withAlpha(color: Int, alpha: Int): Int =
    (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

/** Relative luma in 0..1 using sRGB weights; good enough for picking text colours. */
fun luminance(color: Int): Float =
    (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f

/** Colours for cards, settings and text surfaces, following the in-app theme. */
data class AppColors(
    val dark: Boolean,
    val background: Int,
    val surface: Int,
    val surfaceAlt: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val accent: Int,
    val accentPressed: Int,
    val onAccent: Int,
    val accentSoft: Int,
    val separator: Int,
    val segmentTrack: Int,
    val segmentThumb: Int,
    val switchThumbOn: Int,
    val switchThumbOff: Int,
    val switchTrackOn: Int,
    val switchTrackOff: Int,
    val ripple: Int,
    val danger: Int,
)

data class DrawerColors(
    val dark: Boolean,
    val scrim: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val pill: Int,
    val pillPressed: Int,
    val iconTint: Int,
    val ripple: Int,
    val selectedThumb: Int,
)

object Palette {
    const val ACCENT = 0xFF2F6BFF.toInt()
    const val ACCENT_DARK = 0xFF5B8CFF.toInt()

    fun systemDark(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
        return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    fun isDark(context: Context, themePref: Int): Boolean = when (themePref) {
        Prefs.THEME_LIGHT -> false
        Prefs.THEME_DARK -> true
        else -> systemDark(context)
    }

    fun appColors(dark: Boolean): AppColors = if (dark) {
        AppColors(
            dark = true,
            background = 0xFF0F1116.toInt(),
            surface = 0xFF1B1E25.toInt(),
            surfaceAlt = 0xFF262A33.toInt(),
            textPrimary = 0xFFF3F5F9.toInt(),
            textSecondary = 0xFF9AA3B2.toInt(),
            accent = ACCENT_DARK,
            accentPressed = 0xFF7AA3FF.toInt(),
            onAccent = 0xFF07122B.toInt(),
            accentSoft = 0xFF1E2C50.toInt(),
            separator = 0x22FFFFFF,
            segmentTrack = 0xFF2A2E37.toInt(),
            segmentThumb = 0xFF444A57.toInt(),
            switchThumbOn = 0xFFFFFFFF.toInt(),
            switchThumbOff = 0xFFB9C0CC.toInt(),
            switchTrackOn = ACCENT_DARK,
            switchTrackOff = 0xFF3A3F4A.toInt(),
            ripple = 0x40FFFFFF,
            danger = 0xFFFF6B6B.toInt(),
        )
    } else {
        AppColors(
            dark = false,
            background = 0xFFF2F4F8.toInt(),
            surface = 0xFFFFFFFF.toInt(),
            surfaceAlt = 0xFFF4F6FA.toInt(),
            textPrimary = 0xFF11151C.toInt(),
            textSecondary = 0xFF687386.toInt(),
            accent = ACCENT,
            accentPressed = 0xFF1F56D8.toInt(),
            onAccent = 0xFFFFFFFF.toInt(),
            accentSoft = 0xFFE8EFFF.toInt(),
            separator = 0x14000000,
            segmentTrack = 0xFFE8EBF1.toInt(),
            segmentThumb = 0xFFFFFFFF.toInt(),
            switchThumbOn = 0xFFFFFFFF.toInt(),
            switchThumbOff = 0xFFFFFFFF.toInt(),
            switchTrackOn = ACCENT,
            switchTrackOff = 0xFFC9CED8.toInt(),
            ripple = 0x24000000,
            danger = 0xFFD94848.toInt(),
        )
    }

    fun drawerColors(dark: Boolean): DrawerColors = if (dark) {
        DrawerColors(
            dark = true,
            scrim = 0xC20B0F17.toInt(),
            textPrimary = 0xFFF5F7FB.toInt(),
            textSecondary = 0xFFA4ADBC.toInt(),
            pill = 0x2BFFFFFF,
            pillPressed = 0x45FFFFFF,
            iconTint = 0xFFF5F7FB.toInt(),
            ripple = 0x38FFFFFF,
            selectedThumb = 0xFF444A57.toInt(),
        )
    } else {
        DrawerColors(
            dark = false,
            scrim = 0xB8F5F7FB.toInt(),
            textPrimary = 0xFF0F1A26.toInt(),
            textSecondary = 0xFF5E6878.toInt(),
            pill = 0xB8FFFFFF.toInt(),
            pillPressed = 0xE0FFFFFF.toInt(),
            iconTint = 0xFF1D2735.toInt(),
            ripple = 0x22000000,
            selectedThumb = 0xFFFFFFFF.toInt(),
        )
    }

    fun applyStatusBarIcons(window: android.view.Window, lightBackground: Boolean) {
        val controller = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) window.insetsController else null
        if (controller != null) {
            val mask = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            val appearance = if (lightBackground) mask else 0
            controller.setSystemBarsAppearance(appearance, mask)
        } else {
            @Suppress("DEPRECATION")
            var flags = window.decorView.systemUiVisibility
            flags = if (lightBackground) {
                flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            } else {
                flags and (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR).inv()
            }
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = flags
        }
    }
}
