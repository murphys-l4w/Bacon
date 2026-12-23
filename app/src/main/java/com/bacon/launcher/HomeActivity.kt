package com.bacon.launcher

import android.app.Activity
import android.app.role.RoleManager
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.bacon.launcher.model.AppEntry
import com.bacon.launcher.model.AppRepository
import com.bacon.launcher.model.HomeLayout
import com.bacon.launcher.model.IconCache
import com.bacon.launcher.model.WallpaperData
import com.bacon.launcher.model.WallpaperStore
import com.bacon.launcher.ui.AppColors
import com.bacon.launcher.ui.BloomView
import com.bacon.launcher.ui.DrawerRootView
import com.bacon.launcher.ui.HomeView
import com.bacon.launcher.ui.HudView
import com.bacon.launcher.ui.MenuPopup
import com.bacon.launcher.ui.Motion
import com.bacon.launcher.ui.OnboardingView
import com.bacon.launcher.ui.Palette
import com.bacon.launcher.ui.WallpaperView
import com.bacon.launcher.ui.dp
import com.bacon.launcher.ui.enableEdgeToEdge
import com.bacon.launcher.ui.screenSize
import java.util.concurrent.Executors

/**
 * The Home screen host. Owns the custom views, app repository, wallpaper,
 * onboarding and the launch controller. Everything visual is built in code so the
 * whole launcher is just a handful of lightweight custom views.
 */
class HomeActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var icons: IconCache
    private lateinit var repo: AppRepository
    private lateinit var root: FrameLayout
    private lateinit var wallpaperView: WallpaperView
    private lateinit var homeView: HomeView
    private lateinit var drawer: DrawerRootView
    private lateinit var hud: HudView
    private lateinit var onboarding: OnboardingView
    private lateinit var bloom: BloomView
    private lateinit var launchController: LaunchController

    private val mainHandler = Handler(Looper.getMainLooper())
    private val wallpaperExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "bacon-wallpaper").apply { isDaemon = true }
    }

    private var apps: List<AppEntry> = emptyList()
    private var entriesByKey: Map<String, AppEntry> = emptyMap()
    private var dockKeys: List<String> = emptyList()
    private var homeKeys: List<String> = emptyList()
    private var appsLoaded = false
    private var pendingReset = false

    private var wallpaper: WallpaperData? = null
    private var loadedWallpaperKey: String? = null
    private var wallpaperToken = 0

    private var drawerProgress = 0f
    private var onboardingVisible = false
    private var topInset = 0
    private var bottomInset = 0
    private var leftInset = 0
    private var rightInset = 0

    private var launcherApps: LauncherApps? = null
    private var backCallback: Any? = null

    private val clockTick = object : Runnable {
        override fun run() {
            homeView.refreshClock()
            scheduleClockTick()
        }
    }

    private val showOnboardingRunnable = Runnable {
        if (isFinishing || isDestroyed) return@Runnable
        if (isDefaultHome() || prefs.onboardingDismissed || onboardingVisible) return@Runnable
        showOnboarding()
    }

    private val reloadAppsRunnable = Runnable { loadApps() }

    private val packageCallback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = scheduleAppsReload()
        override fun onPackageAdded(packageName: String, user: UserHandle) = scheduleAppsReload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = scheduleAppsReload()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = scheduleAppsReload()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = scheduleAppsReload()
    }

    // ---------------------------------------------------------------------
    // Lifecycle
    // ---------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        icons = IconCache()
        enableEdgeToEdge()
        buildUi()
        launchController = LaunchController(this, root, bloom, icons, prefs)
        wireListeners()
        setupBack()
        setupLauncherCallbacks()
        repo = AppRepository(this, icons)
        loadApps()
        applySettings(resumed = false)
        updateSystemBars()
    }

    override fun onResume() {
        super.onResume()
        homeView.refreshClock()
        scheduleClockTick()
        applySettings(resumed = true)
        launchController.onHostResumed()
        handleDefaultHomeState()
    }

    override fun onPause() {
        mainHandler.removeCallbacks(clockTick)
        mainHandler.removeCallbacks(showOnboardingRunnable)
        launchController.onHostPaused()
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        wallpaperExecutor.shutdownNow()
        launchController.dispose()
        if (::repo.isInitialized) repo.dispose()
        launcherApps?.let { launcher ->
            try {
                launcher.unregisterCallback(packageCallback)
            } catch (_: Throwable) {
                // Nothing to do; the process is going away.
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (backCallback as? OnBackInvokedCallback)?.let {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
            }
        }
        super.onDestroy()
    }

    // ---------------------------------------------------------------------
    // UI construction
    // ---------------------------------------------------------------------

    private fun buildUi() {
        root = FrameLayout(this).apply {
            setBackgroundColor(0xFF0A101C.toInt())
        }

        wallpaperView = WallpaperView(this)
        root.addView(wallpaperView, matchParent())

        homeView = HomeView(this).apply {
            iconCache = icons
            setLightWallpaper(false)
            setData(emptyList(), emptyList(), emptyList(), false, prefs.labels, loading = true)
        }
        root.addView(homeView, matchParent())

        drawer = DrawerRootView(this, icons)
        root.addView(drawer, matchParent())

        hud = HudView(this).apply {
            applyColors(Palette.appColors(Palette.isDark(this@HomeActivity, prefs.theme)))
        }
        val hudParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END,
        ).apply {
            topMargin = dp(8)
            rightMargin = dp(10)
        }
        root.addView(hud, hudParams)

        onboarding = OnboardingView(this)
        root.addView(onboarding, matchParent())

        bloom = BloomView(this)
        root.addView(bloom, matchParent())

        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, insets ->
            val l: Int
            val t: Int
            val r: Int
            val b: Int
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                l = bars.left; t = bars.top; r = bars.right; b = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                l = insets.systemWindowInsetLeft
                @Suppress("DEPRECATION")
                t = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                r = insets.systemWindowInsetRight
                @Suppress("DEPRECATION")
                b = insets.systemWindowInsetBottom
            }
            applyInsets(l, t, r, b)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsets.CONSUMED
            } else {
                @Suppress("DEPRECATION")
                insets.consumeSystemWindowInsets()
            }
        }
        root.requestApplyInsets()
    }

    private fun matchParent(): FrameLayout.LayoutParams =
        FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)

    private fun applyInsets(l: Int, t: Int, r: Int, b: Int) {
        leftInset = l; topInset = t; rightInset = r; bottomInset = b
        homeView.setInsets(l, t, r, b)
        drawer.setInsets(l, t, r, b)
        onboarding.setBottomInset(b + dp(2))
        val lp = hud.layoutParams as FrameLayout.LayoutParams
        val newTop = t + dp(6)
        val newRight = r + dp(10)
        if (lp.topMargin != newTop || lp.rightMargin != newRight) {
            lp.topMargin = newTop
            lp.rightMargin = newRight
            hud.layoutParams = lp
        }
    }

    private fun wireListeners() {
        homeView.listener = object : HomeView.Listener {
            override fun onLaunchApp(entry: AppEntry, iconRect: RectF) {
                launchController.launch(entry, iconRect, null)
            }

            override fun onLongPressIcon(entry: AppEntry, inDock: Boolean, anchor: RectF) {
                showHomeIconMenu(entry, inDock, anchor)
            }

            override fun onLongPressEmpty(x: Float, y: Float) {
                showHomeEmptyMenu(x, y)
            }

            override fun onReorder(entry: AppEntry, fromDock: Boolean, toDock: Boolean, toIndex: Int) {
                reorder(entry, fromDock, toDock, toIndex)
            }

            override fun onSearchRequested() {
                drawer.open()
                drawer.postDelayed({ drawer.focusSearch() }, 220L)
            }

            override fun onDrawerDrag(progress: Float) {
                drawer.dragTo(progress)
            }

            override fun onDrawerRelease(velocityY: Float) {
                drawer.release(velocityY)
            }

            override fun onPageScrolled(fraction: Float, pages: Int) {
                wallpaperView.setParallax(if (pages > 1) fraction * 2f - 1f else 0f)
            }

            override fun onHaptic(type: Int) {
                Motion.haptic(homeView, prefs.haptics, type)
            }
        }

        drawer.listener = object : DrawerRootView.Listener {
            override fun onDrawerProgress(progress: Float) {
                drawerProgress = progress
                homeDimForDrawer(progress)
            }

            override fun onDrawerOpened() = Unit

            override fun onDrawerClosed() {
                drawerProgress = 0f
                homeDimForDrawer(0f)
            }

            override fun onLaunchRequested(entry: AppEntry, iconRectInWindow: RectF) {
                launchFromDrawer(entry, iconRectInWindow)
            }

            override fun onLongPressApp(entry: AppEntry, anchorInWindow: RectF) {
                showDrawerAppMenu(entry, anchorInWindow)
            }

            override fun onOpenSettings() {
                openSettings(null)
            }

            override fun onWebSearch(query: String) {
                openWebSearch(query)
            }
        }
    }

    private fun homeDimForDrawer(p: Float) {
        val clamped = p.coerceIn(0f, 1f)
        val scale = 1f - 0.055f * clamped
        homeView.scaleX = scale
        homeView.scaleY = scale
        homeView.alpha = 1f - 0.22f * clamped
    }

    // ---------------------------------------------------------------------
    // Back handling
    // ---------------------------------------------------------------------

    private fun setupBack() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback { handleBack() }
            backCallback = callback
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback,
            )
        }
    }

    private fun handleBack() {
        when {
            onboardingVisible -> dismissOnboarding()
            drawer.isVisibleForBack -> drawer.close()
            !isDefaultHome() -> {
                @Suppress("DEPRECATION")
                finish()
            }
            // Default Home: Back intentionally does nothing.
        }
    }

    @Deprecated("Used on API levels before predictive back callbacks exist.")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val handled = onboardingVisible || drawer.isVisibleForBack || !isDefaultHome()
            handleBack()
            if (handled) return
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    // ---------------------------------------------------------------------
    // Clock
    // ---------------------------------------------------------------------

    private fun scheduleClockTick() {
        mainHandler.removeCallbacks(clockTick)
        val now = System.currentTimeMillis()
        val delay = 60_000L - (now % 60_000L) + 40L
        mainHandler.postDelayed(clockTick, delay)
    }

    // ---------------------------------------------------------------------
    // Settings application
    // ---------------------------------------------------------------------

    private fun applySettings(resumed: Boolean) {
        homeView.setLabels(prefs.labels)
        hud.applyColors(Palette.appColors(Palette.isDark(this, prefs.theme)))
        hud.setHudEnabled(prefs.hud)

        val wantId = prefs.wallpaperId
        val key = "$wantId:${prefs.wallpaperVersion}"
        if (loadedWallpaperKey != key) {
            loadWallpaper(wantId, key)
        }

        if (resumed && prefs.layoutResetRequested) {
            prefs.layoutResetRequested = false
            if (appsLoaded) resetHomeLayout(showToast = false) else pendingReset = true
        }
    }

    private fun loadWallpaper(id: String, key: String) {
        val (w, h) = screenSize(this)
        val token = ++wallpaperToken
        val appContext = applicationContext
        wallpaperExecutor.execute {
            val data = WallpaperStore.load(appContext, id, w, h)
            mainHandler.post {
                if (token != wallpaperToken || isDestroyed || isFinishing) return@post
                loadedWallpaperKey = key
                if (data != null) applyWallpaperData(data)
            }
        }
    }

    private fun applyWallpaperData(data: WallpaperData) {
        val old = wallpaper
        wallpaper = data
        wallpaperView.setWallpaper(data)
        drawer.setFrost(data.frost)
        drawer.setColors(Palette.drawerColors(dark = !data.isLight))
        homeView.setLightWallpaper(data.isLight)
        refreshHomeData()
        updateSystemBars()
        if (old != null) {
            // Let any already-recorded frame finish on the render thread before recycling.
            mainHandler.postDelayed({
                try {
                    old.bitmap.recycle()
                    old.frost.recycle()
                } catch (_: Throwable) {
                    // Already recycled; nothing to do.
                }
            }, 900L)
        }
    }

    private fun updateSystemBars() {
        val lightBackground = !onboardingVisible && (wallpaper?.isLight ?: false)
        Palette.applyStatusBarIcons(window, lightBackground)
    }

    private fun popupColors(): AppColors = Palette.appColors(Palette.isDark(this, prefs.theme))

    // ---------------------------------------------------------------------
    // Apps & layout
    // ---------------------------------------------------------------------

    private fun setupLauncherCallbacks() {
        launcherApps = getSystemService(LauncherApps::class.java)
        try {
            launcherApps?.registerCallback(packageCallback, mainHandler)
        } catch (_: Throwable) {
            launcherApps = null
        }
    }

    private fun scheduleAppsReload() {
        mainHandler.removeCallbacks(reloadAppsRunnable)
        mainHandler.postDelayed(reloadAppsRunnable, 350L)
    }

    private fun loadApps() {
        if (!::repo.isInitialized) return
        repo.load(object : AppRepository.Listener {
            override fun onAppsLoaded(apps: List<AppEntry>) {
                this@HomeActivity.onAppsLoaded(apps)
            }

            override fun onIconReady(key: String) {
                homeView.invalidate()
                drawer.iconUpdated(key)
            }
        })
    }

    private fun onAppsLoaded(loaded: List<AppEntry>) {
        apps = loaded
        entriesByKey = loaded.associateBy { it.key }
        appsLoaded = true

        val storedDock = prefs.dockKeys
        val storedHome = prefs.homeKeys
        if (!prefs.layoutInitialized || pendingReset || prefs.layoutResetRequested) {
            pendingReset = false
            prefs.layoutResetRequested = false
            val (d, h) = HomeLayout.defaults(loaded)
            dockKeys = d
            homeKeys = h
            prefs.setLayout(d, h)
        } else {
            val (d, h) = HomeLayout.prune(storedDock, storedHome, loaded)
            dockKeys = d
            homeKeys = h
            if (d != storedDock || h != storedHome) prefs.setLayout(d, h)
        }
        refreshHomeData()
        drawer.setApps(loaded)
        if (loaded.isNotEmpty()) {
            repo.loadIcons(dockKeys + homeKeys)
        }
    }

    private fun refreshHomeData() {
        homeView.setData(
            entries = apps,
            homeKeys = homeKeys,
            dockKeys = dockKeys,
            lightWallpaper = wallpaper?.isLight ?: false,
            labels = prefs.labels,
            loading = !appsLoaded,
        )
    }

    private fun resetHomeLayout(showToast: Boolean) {
        if (apps.isEmpty()) {
            pendingReset = true
            return
        }
        val (d, h) = HomeLayout.defaults(apps)
        dockKeys = d
        homeKeys = h
        prefs.setLayout(d, h)
        refreshHomeData()
        repo.loadIcons(d + h)
        if (showToast) Toast.makeText(this, R.string.settings_reset_done, Toast.LENGTH_SHORT).show()
    }

    private fun addToHome(entry: AppEntry) {
        if (entry.key in homeKeys) return
        if (homeKeys.size >= HomeLayout.MAX_HOME) {
            Toast.makeText(this, R.string.toast_home_full, Toast.LENGTH_SHORT).show()
            return
        }
        homeKeys = homeKeys + entry.key
        prefs.setLayout(dockKeys, homeKeys)
        refreshHomeData()
        Toast.makeText(this, R.string.toast_pinned_home, Toast.LENGTH_SHORT).show()
    }

    private fun removeFromHome(entry: AppEntry) {
        if (entry.key !in homeKeys) return
        homeKeys = homeKeys.filter { it != entry.key }
        prefs.setLayout(dockKeys, homeKeys)
        refreshHomeData()
        Toast.makeText(this, R.string.toast_unpinned_home, Toast.LENGTH_SHORT).show()
    }

    /**
     * Drag-and-drop result from Home: move or swap [entry] into the dock / Home slot.
     * Keeps both lists capped, deduplicated and persisted.
     */
    private fun reorder(entry: AppEntry, fromDock: Boolean, toDock: Boolean, toIndex: Int) {
        var dock = dockKeys.toMutableList()
        var home = homeKeys.toMutableList()
        val src = if (fromDock) dock else home
        val from = src.indexOf(entry.key)
        if (from < 0) return
        src.removeAt(from)
        val dst = if (toDock) dock else home
        val idx = toIndex.coerceIn(0, dst.size)
        if (src !== dst && idx < dst.size) {
            // Swap with the app already in that slot so nothing gets lost.
            val displaced = dst.removeAt(idx)
            dst.add(idx, entry.key)
            src.add(from.coerceIn(0, src.size), displaced)
        } else {
            dst.add(idx, entry.key)
        }
        if (dock.size > HomeLayout.DOCK_SLOTS) {
            val overflow = dock.drop(HomeLayout.DOCK_SLOTS)
            dock = dock.take(HomeLayout.DOCK_SLOTS).toMutableList()
            home.addAll(overflow)
        }
        if (home.size > HomeLayout.MAX_HOME) {
            home = home.take(HomeLayout.MAX_HOME).toMutableList()
            Toast.makeText(this, R.string.toast_home_full, Toast.LENGTH_SHORT).show()
        }
        val seen = HashSet<String>()
        dock = dock.filter { seen.add(it) }.toMutableList()
        home = home.filter { seen.add(it) }.toMutableList()
        prefs.setLayout(dock, home)
        refreshHomeData()
        repo.loadIcons(dock + home)
    }

    private fun removeFromDock(entry: AppEntry) {
        if (entry.key !in dockKeys) return
        dockKeys = dockKeys.filter { it != entry.key }
        prefs.setLayout(dockKeys, homeKeys)
        refreshHomeData()
    }

    private fun openAppInfo(entry: AppEntry) {
        try {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", entry.packageName, null)),
            )
        } catch (_: Throwable) {
            // Some OEMs hide the app details screen; ignore quietly.
        }
    }

    // ---------------------------------------------------------------------
    // Menus
    // ---------------------------------------------------------------------

    private fun showHomeIconMenu(entry: AppEntry, inDock: Boolean, anchor: RectF) {
        val items = ArrayList<MenuPopup.Item>(2)
        items.add(MenuPopup.Item(getString(R.string.menu_app_info)) { openAppInfo(entry) })
        if (inDock) {
            items.add(MenuPopup.Item(getString(R.string.menu_remove_dock)) { removeFromDock(entry) })
        } else {
            items.add(MenuPopup.Item(getString(R.string.menu_remove_home)) { removeFromHome(entry) })
        }
        MenuPopup.show(root, popupColors(), items, anchor, topInset, bottomInset, preferBelow = !inDock)
    }

    private fun showHomeEmptyMenu(x: Float, y: Float) {
        val anchor = RectF(x - 2f, y - 2f, x + 2f, y + 2f)
        val items = listOf(
            MenuPopup.Item(getString(R.string.menu_wallpaper)) { openSettings(SettingsActivity.SECTION_WALLPAPER) },
            MenuPopup.Item(getString(R.string.menu_settings)) { openSettings(null) },
            MenuPopup.Item(getString(R.string.menu_reset_home)) { resetHomeLayout(showToast = true) },
        )
        MenuPopup.show(root, popupColors(), items, anchor, topInset, bottomInset, preferBelow = true)
    }

    private fun showDrawerAppMenu(entry: AppEntry, anchor: RectF) {
        val pinned = entry.key in homeKeys
        val items = ArrayList<MenuPopup.Item>(2)
        items.add(MenuPopup.Item(getString(R.string.menu_app_info)) { openAppInfo(entry) })
        if (pinned) {
            items.add(MenuPopup.Item(getString(R.string.menu_remove_home)) { removeFromHome(entry) })
        } else {
            items.add(MenuPopup.Item(getString(R.string.menu_add_home)) { addToHome(entry) })
        }
        MenuPopup.show(root, popupColors(), items, anchor, topInset, bottomInset, preferBelow = true)
    }

    // ---------------------------------------------------------------------
    // Launching apps & drawers
    // ---------------------------------------------------------------------

    private fun launchFromDrawer(entry: AppEntry, iconRectInWindow: RectF) {
        launchController.launch(entry, iconRectInWindow) {
            // Runs once the bloom sheet has covered the drawer: clear it before the app arrives.
            drawer.closeImmediately()
        }
    }

    private fun openWebSearch(query: String) {
        // Leave Home clean behind the search app: without this the drawer (and the
        // query still typed into it) would be sitting there when the user comes back.
        if (drawer.isVisibleForBack) drawer.closeImmediately()
        val encoded = Uri.encode(query)
        try {
            startActivity(
                Intent(Intent.ACTION_WEB_SEARCH)
                    .putExtra(SearchManager.QUERY, query)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        } catch (_: ActivityNotFoundException) {
            // Fall through to a plain browser intent.
        } catch (_: Throwable) {
            // Fall through.
        }
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$encoded"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.toast_no_browser, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSettings(section: String?) {
        if (drawer.isVisibleForBack) drawer.closeImmediately()
        val intent = Intent(this, SettingsActivity::class.java)
        if (section != null) intent.putExtra(SettingsActivity.EXTRA_SECTION, section)
        startActivity(intent)
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.settings_enter, R.anim.home_exit)
    }

    // ---------------------------------------------------------------------
    // Onboarding & default Home role
    // ---------------------------------------------------------------------

    private fun isDefaultHome(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val rm = getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    return rm.isRoleHeld(RoleManager.ROLE_HOME)
                }
            } catch (_: Throwable) {
                // Fall through to the intent check.
            }
        }
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            resolved?.activityInfo?.packageName == packageName
        } catch (_: Throwable) {
            false
        }
    }

    private fun handleDefaultHomeState() {
        if (isDefaultHome()) {
            if (!prefs.onboardingDismissed) prefs.onboardingDismissed = true
            mainHandler.removeCallbacks(showOnboardingRunnable)
            if (onboardingVisible) {
                onboardingVisible = false
                onboarding.hide()
                updateSystemBars()
            }
        } else if (!prefs.onboardingDismissed && !onboardingVisible) {
            mainHandler.removeCallbacks(showOnboardingRunnable)
            mainHandler.postDelayed(showOnboardingRunnable, 420L)
        }
    }

    private fun showOnboarding() {
        onboardingVisible = true
        updateSystemBars()
        onboarding.show(object : OnboardingView.Listener {
            override fun onSetDefault() {
                requestDefaultHome()
            }

            override fun onDismiss() {
                dismissOnboarding()
            }
        }, Palette.appColors(Palette.isDark(this, prefs.theme)))
    }

    private fun dismissOnboarding() {
        prefs.onboardingDismissed = true
        if (!onboardingVisible) return
        onboardingVisible = false
        onboarding.hide()
        updateSystemBars()
    }

    private fun requestDefaultHome() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val rm = getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_HOME_ROLE)
                    return
                }
            } catch (_: Throwable) {
                // Fall through to the Home settings screen.
            }
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Settings.ACTION_HOME_SETTINGS), REQ_HOME_SETTINGS)
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.toast_role_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Platform result callback; Activity Result APIs would add a heavy dependency.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_HOME_ROLE, REQ_HOME_SETTINGS -> {
                if (isDefaultHome()) {
                    prefs.onboardingDismissed = true
                    if (onboardingVisible) {
                        onboardingVisible = false
                        onboarding.hide()
                        updateSystemBars()
                    }
                    Toast.makeText(this, R.string.onboarding_default_done, Toast.LENGTH_SHORT).show()
                } else if (requestCode == REQ_HOME_ROLE) {
                    Toast.makeText(this, R.string.toast_role_unavailable, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private companion object {
        const val REQ_HOME_ROLE = 1001
        const val REQ_HOME_SETTINGS = 1002
    }
}
