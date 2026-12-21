package com.bacon.launcher.ui

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Curated accent colours for apps people launch all day, plus automatic colour
 * extraction for everything else. The bloom animation uses these to paint its
 * gradient sheet so it always matches the app being opened.
 */
object ColorUtil {
    data class AccentPalette(
        val base: Int,
        val light: Int,
        val deep: Int,
        val glow: Int,
    )

    private val brandColors: Map<String, Int> = mapOf(
        // Samsung One UI apps
        "com.samsung.android.dialer" to 0xFF2FA36B.toInt(),
        "com.samsung.android.messaging" to 0xFF2F7DF6.toInt(),
        "com.sec.android.app.sbrowser" to 0xFF5B5CF0.toInt(),
        "com.sec.android.app.camera" to 0xFF4A5160.toInt(),
        "com.sec.android.gallery3d" to 0xFFE76A93.toInt(),
        "com.samsung.android.app.contacts" to 0xFF3F7DF5.toInt(),
        "com.samsung.android.dialer.contacts" to 0xFF3F7DF5.toInt(),
        "com.samsung.android.app.clockpack" to 0xFF2F6BFF.toInt(),
        "com.sec.android.app.clockpackage" to 0xFF2F6BFF.toInt(),
        "com.samsung.android.calendar" to 0xFF3D7BF5.toInt(),
        "com.sec.android.app.myfiles" to 0xFF3D7BFA.toInt(),
        "com.sec.android.app.popupcalculator" to 0xFF3677F2.toInt(),
        "com.samsung.android.app.notes" to 0xFFF0B43C.toInt(),
        "com.samsung.android.app.music" to 0xFFF0566A.toInt(),
        "com.samsung.android.app.reminder" to 0xFF3F7DF5.toInt(),
        "com.samsung.android.forest" to 0xFF35A37A.toInt(),
        "com.samsung.android.game.gamehome" to 0xFF6A5CFF.toInt(),
        "com.samsung.android.app.tips" to 0xFFF2A03D.toInt(),
        "com.samsung.android.smartswitchassistant" to 0xFF3D8BF5.toInt(),
        // Google apps
        "com.google.android.dialer" to 0xFF2FA36B.toInt(),
        "com.android.dialer" to 0xFF2FA36B.toInt(),
        "com.google.android.apps.messaging" to 0xFF2F7DF6.toInt(),
        "com.android.mms" to 0xFF2F7DF6.toInt(),
        "com.android.chrome" to 0xFF4285F4.toInt(),
        "com.google.android.GoogleCamera" to 0xFF3C8DF5.toInt(),
        "com.google.android.apps.photos" to 0xFFF25C4D.toInt(),
        "com.android.camera2" to 0xFF3C8DF5.toInt(),
        "com.google.android.gm" to 0xFFEA4335.toInt(),
        "com.google.android.youtube" to 0xFFFF0033.toInt(),
        "com.android.vending" to 0xFF00A173.toInt(),
        "com.google.android.apps.maps" to 0xFF34A853.toInt(),
        "com.google.android.apps.youtube.music" to 0xFFFF0033.toInt(),
        "com.google.android.apps.docs" to 0xFF1E8E5A.toInt(),
        "com.google.android.calendar" to 0xFF3D7BF5.toInt(),
        "com.google.android.deskclock" to 0xFF2F6BFF.toInt(),
        "com.google.android.calculator" to 0xFF3677F2.toInt(),
        "com.google.android.contacts" to 0xFF3F7DF5.toInt(),
        "com.google.android.apps.nbu.files" to 0xFF3D7BFA.toInt(),
        "com.google.android.apps.tachyon" to 0xFF00A173.toInt(),
        "com.google.android.apps.wellbeing" to 0xFF35A37A.toInt(),
        "com.google.android.apps.podcasts" to 0xFF7B5CF0.toInt(),
        "com.google.android.apps.recorder" to 0xFFEA5B5B.toInt(),
        "com.google.android.keep" to 0xFFF2B63D.toInt(),
        // Settings is neutral on purpose; the bloom adds its own vibrancy
        "com.android.settings" to 0xFF5E6B7E.toInt(),
        "com.samsung.android.settings" to 0xFF5E6B7E.toInt(),
        // Popular third-party apps
        "com.whatsapp" to 0xFF25D366.toInt(),
        "com.instagram.android" to 0xFFE1306C.toInt(),
        "com.facebook.katana" to 0xFF1877F2.toInt(),
        "com.facebook.orca" to 0xFF1877F2.toInt(),
        "com.zhiliaoapp.musically" to 0xFF22252A.toInt(),
        "com.ss.android.ugc.trill" to 0xFF22252A.toInt(),
        "com.snapchat.android" to 0xFFF7D426.toInt(),
        "com.netflix.mediaclient" to 0xFFE50914.toInt(),
        "org.telegram.messenger" to 0xFF2AABEE.toInt(),
        "com.discord" to 0xFF5865F2.toInt(),
        "com.spotify.music" to 0xFF1DB954.toInt(),
        "com.twitter.android" to 0xFF1D9BF0.toInt(),
        "com.x.android" to 0xFF1A1D21.toInt(),
        "com.reddit.frontpage" to 0xFFFF4500.toInt(),
        "com.amazon.mShop.android.shopping" to 0xFFFF9900.toInt(),
        "com.ubercab" to 0xFF1A1A1A.toInt(),
        "com.paypal.android.p2pmobile" to 0xFF003087.toInt(),
        "com.linkedin.android" to 0xFF0A66C2.toInt(),
        "com.canva.editor" to 0xFF00C4CC.toInt(),
        "com.microsoft.office.outlook" to 0xFF0F6CBD.toInt(),
        "com.microsoft.teams" to 0xFF6264A7.toInt(),
    )

    private val fallbackColors: IntArray = intArrayOf(
        0xFF4C8DFF.toInt(), 0xFF2FB8A6.toInt(), 0xFFF27A4B.toInt(), 0xFF8A63F4.toInt(),
        0xFFE85D8E.toInt(), 0xFF3BA5E8.toInt(), 0xFF52B96B.toInt(), 0xFFF2B33D.toInt(),
        0xFFE0565B.toInt(), 0xFF5C7CFA.toInt(), 0xFF39A9C9.toInt(), 0xFFC56CDB.toInt(),
    )

    fun brandFor(packageName: String): Int? = brandColors[packageName]

    fun fallbackAccent(key: String): Int {
        var hash = 17
        for (ch in key) hash = hash * 31 + ch.code
        return fallbackColors[(hash and 0x7FFFFFFF) % fallbackColors.size]
    }

    /** Turns one accent into a vivid, usable three-stop bloom gradient. */
    fun palette(base: Int): AccentPalette {
        val hsv = FloatArray(3)
        Color.colorToHSV(base, hsv)
        val h = hsv[0]
        var s = hsv[1]
        var v = hsv[2]
        // Keep very dark or very grey accents lively enough to make a pretty sheet.
        if (s < 0.28f) s = 0.42f
        if (v < 0.32f) v = 0.42f
        val tuned = Color.HSVToColor(floatArrayOf(h, s, v))
        val light = Color.HSVToColor(
            floatArrayOf(
                (h + 352f) % 360f,
                (s * 0.86f).coerceAtLeast(0.24f),
                min(1f, v + (1f - v) * 0.42f + 0.10f),
            ),
        )
        val deep = Color.HSVToColor(
            floatArrayOf((h + 9f) % 360f, min(1f, s * 1.08f + 0.05f), max(0.16f, v * 0.62f)),
        )
        val glow = Color.HSVToColor(floatArrayOf((h + 348f) % 360f, (s * 0.58f).coerceAtLeast(0.14f), 1f))
        return AccentPalette(base = tuned, light = light, deep = deep, glow = glow)
    }

    /**
     * Picks the most characteristic saturated colour from an icon bitmap. Runs on
     * the background icon-loading thread; no allocations inside the sample loop.
     */
    fun extractAccent(bitmap: Bitmap): Int? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val step = max(2, min(w, h) / 30)
        val bins = 24
        val weight = FloatArray(bins)
        val sumR = FloatArray(bins)
        val sumG = FloatArray(bins)
        val sumB = FloatArray(bins)
        var y = step / 2
        while (y < h) {
            var x = step / 2
            while (x < w) {
                val pixel = bitmap.getPixel(x, y)
                val alpha = (pixel ushr 24) and 0xFF
                if (alpha > 200) {
                    val r = (pixel ushr 16) and 0xFF
                    val g = (pixel ushr 8) and 0xFF
                    val b = pixel and 0xFF
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val delta = maxC - minC
                    val vv = maxC / 255f
                    if (delta > 22 && vv > 0.18f && vv < 0.97f) {
                        val sat = delta.toFloat() / maxC
                        var hue: Float
                        if (maxC == r) {
                            hue = ((g - b).toFloat() / delta) % 6f
                        } else if (maxC == g) {
                            hue = (b - r).toFloat() / delta + 2f
                        } else {
                            hue = (r - g).toFloat() / delta + 4f
                        }
                        hue *= 60f
                        if (hue < 0f) hue += 360f
                        val bin = ((hue / 15f).toInt()) % bins
                        val score = sat.pow(1.35f) * (1f - abs(vv - 0.6f) * 0.9f)
                        weight[bin] += score
                        sumR[bin] += r * score
                        sumG[bin] += g * score
                        sumB[bin] += b * score
                    }
                }
                x += step
            }
            y += step
        }
        var best = -1
        var bestWeight = 0f
        for (i in 0 until bins) {
            // Slightly prefer the neighbouring votes so similar hues reinforce.
            val combined = weight[i] + 0.35f * weight[(i + 1) % bins] + 0.35f * weight[(i + bins - 1) % bins]
            if (combined > bestWeight) {
                bestWeight = combined
                best = i
            }
        }
        if (best < 0 || weight[best] <= 0.01f || bestWeight < 0.25f) return null
        return Color.rgb(
            (sumR[best] / weight[best] + 0.5f).toInt().coerceIn(0, 255),
            (sumG[best] / weight[best] + 0.5f).toInt().coerceIn(0, 255),
            (sumB[best] / weight[best] + 0.5f).toInt().coerceIn(0, 255),
        )
    }

    /** Full accent pipeline for an app: curated brand colour, else icon extraction. */
    fun accentFor(key: String, packageName: String, icon: Bitmap?): AccentPalette {
        val brand = brandFor(packageName)
        if (brand != null) return palette(brand)
        val extracted = icon?.let { extractAccent(it) }
        return palette(extracted ?: fallbackAccent(key))
    }
}
