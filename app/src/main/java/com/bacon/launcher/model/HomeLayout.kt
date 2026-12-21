package com.bacon.launcher.model

/** Grid constants and the friendly first-run layout (Samsung apps first, then Google, then others). */
object HomeLayout {
    const val COLUMNS = 4
    const val ROWS = 4
    const val PAGE_SIZE = COLUMNS * ROWS
    const val MAX_PAGES = 2
    const val MAX_HOME = PAGE_SIZE * MAX_PAGES
    const val DOCK_SLOTS = 5

    private val DOCK_PACKAGES = listOf(
        // Phone
        "com.samsung.android.dialer", "com.google.android.dialer", "com.android.dialer",
        // Messages
        "com.samsung.android.messaging", "com.google.android.apps.messaging", "com.android.mms",
        // Browser
        "com.sec.android.app.sbrowser", "com.android.chrome",
        // Camera
        "com.sec.android.app.camera", "com.google.android.GoogleCamera", "com.android.camera2",
        // Gallery / Photos
        "com.sec.android.gallery3d", "com.google.android.apps.photos",
        // Settings as a fallback
        "com.samsung.android.settings", "com.android.settings",
    )

    private val HOME_PACKAGES = listOf(
        "com.samsung.android.settings", "com.android.settings",
        "com.sec.android.app.clockpackage", "com.samsung.android.app.clockpack", "com.google.android.deskclock",
        "com.samsung.android.calendar", "com.google.android.calendar",
        "com.sec.android.app.popupcalculator", "com.google.android.calculator",
        "com.sec.android.app.myfiles", "com.google.android.apps.nbu.files",
        "com.android.vending",
        "com.google.android.youtube",
        "com.google.android.gm",
        "com.google.android.apps.maps",
        "com.samsung.android.app.contacts", "com.google.android.contacts",
        "com.samsung.android.app.music", "com.google.android.apps.youtube.music",
        "com.samsung.android.app.notes", "com.google.android.keep",
        "com.samsung.android.app.reminder",
        "com.google.android.apps.photos", "com.sec.android.gallery3d",
        "com.google.android.apps.tachyon",
        "com.google.android.apps.wellbeing", "com.samsung.android.forest",
        "com.google.android.apps.recorder",
        "com.google.android.apps.podcasts",
        "com.sec.android.app.sbrowser", "com.android.chrome",
        "com.samsung.android.app.tips",
    )

    /** Keys for the dock (up to 5) and first Home page (up to 16). */
    fun defaults(entries: List<AppEntry>): Pair<List<String>, List<String>> {
        val byPackage = LinkedHashMap<String, AppEntry>()
        for (entry in entries) {
            if (!byPackage.containsKey(entry.packageName)) byPackage[entry.packageName] = entry
        }
        val chosen = HashSet<String>()
        val dock = ArrayList<String>(DOCK_SLOTS)
        for (pkg in DOCK_PACKAGES) {
            if (dock.size >= DOCK_SLOTS) break
            val entry = byPackage[pkg] ?: continue
            if (chosen.add(entry.key)) dock.add(entry.key)
        }
        // Fill any empty dock slots with the first remaining apps so the dock never looks broken.
        for (entry in entries) {
            if (dock.size >= DOCK_SLOTS) break
            if (chosen.add(entry.key)) dock.add(entry.key)
        }
        val home = ArrayList<String>(PAGE_SIZE)
        for (pkg in HOME_PACKAGES) {
            if (home.size >= PAGE_SIZE) break
            val entry = byPackage[pkg] ?: continue
            if (chosen.add(entry.key)) home.add(entry.key)
        }
        for (entry in entries) {
            if (home.size >= PAGE_SIZE) break
            if (chosen.add(entry.key)) home.add(entry.key)
        }
        return dock to home
    }

    /**
     * Drops keys whose apps are gone, removes duplicates and enforces capacity.
     * Dock and Home are independent surfaces, so the same app may sit in both.
     */
    fun prune(dock: List<String>, home: List<String>, entries: List<AppEntry>): Pair<List<String>, List<String>> {
        val valid = entries.mapTo(HashSet()) { it.key }
        val seenDock = HashSet<String>()
        val cleanDock = dock.filter { it in valid && seenDock.add(it) }.take(DOCK_SLOTS)
        val seenHome = HashSet<String>()
        val cleanHome = home.filter { it in valid && seenHome.add(it) }.take(MAX_HOME)
        return cleanDock to cleanHome
    }
}
