package com.bacon.launcher

import android.content.Context

/** All user settings live in one private SharedPreferences file. No network, no accounts. */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("bacon_prefs", Context.MODE_PRIVATE)

    var launchStyle: Int
        get() = sp.getInt(K_LAUNCH_STYLE, LAUNCH_BLOOM)
        set(value) = sp.edit().putInt(K_LAUNCH_STYLE, value).apply()

    var speed: Int
        get() = sp.getInt(K_SPEED, SPEED_SMOOTH)
        set(value) = sp.edit().putInt(K_SPEED, value).apply()

    var haptics: Boolean
        get() = sp.getBoolean(K_HAPTICS, true)
        set(value) = sp.edit().putBoolean(K_HAPTICS, value).apply()

    var hud: Boolean
        get() = sp.getBoolean(K_HUD, false)
        set(value) = sp.edit().putBoolean(K_HUD, value).apply()

    var theme: Int
        get() = sp.getInt(K_THEME, THEME_SYSTEM)
        set(value) = sp.edit().putInt(K_THEME, value).apply()

    var labels: Boolean
        get() = sp.getBoolean(K_LABELS, true)
        set(value) = sp.edit().putBoolean(K_LABELS, value).apply()

    var wallpaperId: String
        get() = sp.getString(K_WALLPAPER, WALLPAPER_DEFAULT) ?: WALLPAPER_DEFAULT
        set(value) = sp.edit().putString(K_WALLPAPER, value).apply()

    var wallpaperVersion: Int
        get() = sp.getInt(K_WALLPAPER_VERSION, 0)
        set(value) = sp.edit().putInt(K_WALLPAPER_VERSION, value).apply()

    var onboardingDismissed: Boolean
        get() = sp.getBoolean(K_ONBOARDING, false)
        set(value) = sp.edit().putBoolean(K_ONBOARDING, value).apply()

    var layoutInitialized: Boolean
        get() = sp.getBoolean(K_LAYOUT_READY, false)
        set(value) = sp.edit().putBoolean(K_LAYOUT_READY, value).apply()

    /** Set by Settings when the user asks to reset the Home layout; consumed by HomeActivity. */
    var layoutResetRequested: Boolean
        get() = sp.getBoolean(K_RESET_LAYOUT, false)
        set(value) = sp.edit().putBoolean(K_RESET_LAYOUT, value).apply()

    var dockKeys: List<String>
        get() = decodeList(sp.getString(K_DOCK, "") ?: "")
        set(value) = sp.edit().putString(K_DOCK, encodeList(value)).apply()

    var homeKeys: List<String>
        get() = decodeList(sp.getString(K_HOME, "") ?: "")
        set(value) = sp.edit().putString(K_HOME, encodeList(value)).apply()

    fun setLayout(dock: List<String>, home: List<String>) {
        sp.edit()
            .putString(K_DOCK, encodeList(dock))
            .putString(K_HOME, encodeList(home))
            .putBoolean(K_LAYOUT_READY, true)
            .apply()
    }

    private fun encodeList(list: List<String>): String = list.joinToString("\n")

    private fun decodeList(raw: String): List<String> =
        if (raw.isEmpty()) emptyList() else raw.split('\n').filter { it.isNotEmpty() }

    companion object {
        const val LAUNCH_BLOOM = 0
        const val LAUNCH_CINEMATIC = 1
        const val LAUNCH_QUICK = 2

        const val SPEED_SNAPPY = 0
        const val SPEED_SMOOTH = 1
        const val SPEED_GENTLE = 2

        const val THEME_SYSTEM = 0
        const val THEME_LIGHT = 1
        const val THEME_DARK = 2

        const val WALLPAPER_DEFAULT = "mint_breeze"
        const val WALLPAPER_CUSTOM = "custom"

        val BUNDLED_WALLPAPERS = listOf(
            WallpaperOption("mint_breeze", "Mint Breeze"),
            WallpaperOption("sakura_mist", "Sakura Mist"),
            WallpaperOption("ocean_bloom", "Ocean Bloom"),
            WallpaperOption("ember_dusk", "Ember Dusk"),
            WallpaperOption("graphite_flow", "Graphite Flow"),
        )

        private const val K_LAUNCH_STYLE = "launch_style"
        private const val K_SPEED = "speed"
        private const val K_HAPTICS = "haptics"
        private const val K_HUD = "hud"
        private const val K_THEME = "theme"
        private const val K_LABELS = "labels"
        private const val K_WALLPAPER = "wallpaper_id"
        private const val K_WALLPAPER_VERSION = "wallpaper_version"
        private const val K_ONBOARDING = "onboarding_dismissed"
        private const val K_LAYOUT_READY = "layout_ready"
        private const val K_RESET_LAYOUT = "reset_layout_requested"
        private const val K_DOCK = "dock_keys"
        private const val K_HOME = "home_keys"
    }
}

data class WallpaperOption(val id: String, val name: String)
