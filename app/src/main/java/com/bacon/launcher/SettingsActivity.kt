package com.bacon.launcher

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Color as AndroidColor
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.bacon.launcher.model.WallpaperStore
import com.bacon.launcher.ui.AppColors
import com.bacon.launcher.ui.Motion
import com.bacon.launcher.ui.Palette
import com.bacon.launcher.ui.SegmentedControlView
import com.bacon.launcher.ui.ToggleView
import com.bacon.launcher.ui.dp
import com.bacon.launcher.ui.enableEdgeToEdge
import com.bacon.launcher.ui.ovalDrawable
import com.bacon.launcher.ui.rippleOval
import com.bacon.launcher.ui.rippleRounded
import com.bacon.launcher.ui.roundedDrawable
import com.bacon.launcher.ui.sans
import com.bacon.launcher.ui.sansMedium
import com.bacon.launcher.ui.screenSize
import java.util.concurrent.Executors

/**
 * One UI style settings: grouped rounded cards on a soft background, with
 * hand-drawn segmented controls and switches. Changes apply to Home when you
 * return; theme and wallpaper changes rebuild only what is needed.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var colors: AppColors

    private lateinit var root: LinearLayout
    private lateinit var header: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout

    private lateinit var defaultStatus: TextView
    private lateinit var defaultActionGroup: LinearLayout

    private var launchSegment: SegmentedControlView? = null
    private lateinit var launchDesc: TextView
    private lateinit var overlayRow: LinearLayout
    private lateinit var overlayTitle: TextView
    private lateinit var overlaySummary: TextView

    private lateinit var reducedNote: TextView
    private var hapticsToggle: ToggleView? = null
    private var hudToggle: ToggleView? = null
    private var labelsToggle: ToggleView? = null
    private var themeSegment: SegmentedControlView? = null
    private var speedSegment: SegmentedControlView? = null

    private lateinit var wallpaperSection: LinearLayout
    private lateinit var wallpaperStrip: LinearLayout

    private val mainHandler = Handler(Looper.getMainLooper())
    private val previewExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "bacon-preview").apply { isDaemon = true }
    }
    private val previews = HashMap<String, Bitmap>()
    private val previewTargets = HashMap<String, MutableList<ImageView>>()
    private val previewLoading = HashSet<String>()

    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0
    private var built = false

    private var pendingSection: String? = null
    private var backCallback: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        if (prefs.wallpaperId == Prefs.WALLPAPER_CUSTOM && !WallpaperStore.hasCustomWallpaper(this)) {
            prefs.wallpaperId = Prefs.WALLPAPER_DEFAULT
        }
        colors = Palette.appColors(Palette.isDark(this, prefs.theme))
        enableEdgeToEdge()
        window.setBackgroundDrawable(ColorDrawable(colors.background))
        pendingSection = intent?.getStringExtra(EXTRA_SECTION)
        buildUi()
        setupBack()
    }

    override fun onResume() {
        super.onResume()
        updateDefaultHomeUi()
        updateLaunchUi()
        updateReducedMotionUi()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        previewExecutor.shutdownNow()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (backCallback as? OnBackInvokedCallback)?.let {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it)
            }
        }
        super.onDestroy()
    }

    // ---------------------------------------------------------------------
    // Back & transitions
    // ---------------------------------------------------------------------

    private fun setupBack() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback { finishWithTransition() }
            backCallback = callback
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                callback,
            )
        }
    }

    @Deprecated("Used on API levels before predictive back callbacks exist.")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            finishWithTransition()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun finishWithTransition() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(R.anim.home_enter, R.anim.settings_exit)
    }

    // ---------------------------------------------------------------------
    // Structure
    // ---------------------------------------------------------------------

    private fun buildUi() {
        val previousScroll = if (built && ::scroll.isInitialized) scroll.scrollY else 0
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colors.background)
        }

        header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val backButton = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setImageResource(R.drawable.ic_back)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setColorFilter(colors.textPrimary)
            background = rippleOval(AndroidColor.TRANSPARENT, colors.ripple)
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.navigate_up)
            setOnClickListener { finishWithTransition() }
        }
        val title = TextView(this).apply {
            text = getString(R.string.settings_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            typeface = sansMedium()
            setTextColor(colors.textPrimary)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(4)
                rightMargin = dp(16)
            }
        }
        header.addView(backButton)
        header.addView(title)
        root.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)))

        scroll = ScrollView(this).apply {
            id = SCROLL_VIEW_ID
            isFillViewport = true
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            isVerticalScrollBarEnabled = false
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(28))
        }
        scroll.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Sections are rebuilt on every theme change, so drop stale references first.
        launchSegment = null
        hapticsToggle = null
        hudToggle = null
        labelsToggle = null
        themeSegment = null
        speedSegment = null

        buildDefaultHomeSection()
        buildMotionSections()
        buildStyleSection()
        buildWallpaperSection()
        buildHomeLayoutSection()
        buildAboutSection()

        // A little breathing room at the bottom of the scroll content.
        content.addView(View(this), LinearLayout.LayoutParams(1, dp(8)))

        setContentView(root)
        applyInsets(insetLeft, insetTop, insetRight, insetBottom, requestInsets = true)
        built = true
        Palette.applyStatusBarIcons(window, !colors.dark)
        root.post {
            if (!::wallpaperStrip.isInitialized) return@post
            when {
                pendingSection == SECTION_WALLPAPER -> {
                    pendingSection = null
                    scrollToWallpaper()
                }
                previousScroll > 0 -> scroll.scrollTo(0, previousScroll)
            }
        }
    }

    private fun applyInsets(l: Int, t: Int, r: Int, b: Int, requestInsets: Boolean) {
        insetLeft = l; insetTop = t; insetRight = r; insetBottom = b
        if (!::root.isInitialized) return
        val headerParams = header.layoutParams
        headerParams.height = dp(56) + t
        header.layoutParams = headerParams
        header.setPadding(l + dp(6), t, r + dp(8), 0)
        content.setPadding(l + dp(16), dp(2), r + dp(16), b + dp(28))
        if (requestInsets) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                val il: Int
                val it: Int
                val ir: Int
                val ib: Int
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    il = bars.left; it = bars.top; ir = bars.right; ib = bars.bottom
                } else {
                    @Suppress("DEPRECATION")
                    il = insets.systemWindowInsetLeft
                    @Suppress("DEPRECATION")
                    it = insets.systemWindowInsetTop
                    @Suppress("DEPRECATION")
                    ir = insets.systemWindowInsetRight
                    @Suppress("DEPRECATION")
                    ib = insets.systemWindowInsetBottom
                }
                applyInsets(il, it, ir, ib, requestInsets = false)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowInsets.CONSUMED
                } else {
                    @Suppress("DEPRECATION")
                    insets.consumeSystemWindowInsets()
                }
            }
            root.requestApplyInsets()
        }
    }

    private fun scrollToWallpaper() {
        if (!::wallpaperSection.isInitialized) return
        root.post {
            val sectionLoc = IntArray(2)
            val scrollLoc = IntArray(2)
            wallpaperSection.getLocationInWindow(sectionLoc)
            scroll.getLocationInWindow(scrollLoc)
            val target = (sectionLoc[1] - scrollLoc[1] - dp(10)).coerceAtLeast(0)
            scroll.smoothScrollTo(0, target)
        }
    }

    // ---------------------------------------------------------------------
    // Building blocks
    // ---------------------------------------------------------------------

    private fun addSectionTitle(res: Int, parent: LinearLayout = content) {
        val tv = TextView(this).apply {
            text = getString(res)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = sansMedium()
            setTextColor(colors.accent)
            includeFontPadding = false
        }
        parent.addView(tv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = if (parent.childCount == 0) dp(10) else dp(22)
            bottomMargin = dp(8)
            leftMargin = dp(6)
        })
    }

    private fun addCard(parent: LinearLayout = content): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(colors.surface, dp(26).toFloat())
            clipToOutline = true
        }
        parent.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(0)
            bottomMargin = dp(10)
        })
        return card
    }

    private fun addDivider(card: LinearLayout): View {
        val divider = View(this).apply { setBackgroundColor(colors.separator) }
        card.addView(divider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
            leftMargin = dp(18)
            rightMargin = dp(18)
        })
        return divider
    }

    private fun makeTitle(text: String, small: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (small) 14.5f else 15.5f)
            typeface = sansMedium()
            setTextColor(colors.textPrimary)
            includeFontPadding = false
        }

    private fun makeSummary(text: CharSequence): TextView =
        TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = sans()
            setTextColor(colors.textSecondary)
            setLineSpacing(dp(1.5f), 1.12f)
            includeFontPadding = false
        }

    /**
     * Standard card row: title, optional summary, optional trailing view.
     * Returns the row for callers that need to toggle visibility.
     */
    private fun addRow(
        card: LinearLayout,
        title: String,
        summary: CharSequence? = null,
        trailing: View? = null,
        titleColor: Int = colors.textPrimary,
        titleViewOut: ((TextView) -> Unit)? = null,
        summaryViewOut: ((TextView) -> Unit)? = null,
        onClick: (() -> Unit)? = null,
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(58)
            setPadding(dp(18), dp(11), dp(16), dp(11))
            if (onClick != null) {
                isClickable = true
                isFocusable = true
                background = rippleRounded(AndroidColor.TRANSPARENT, colors.ripple, dp(24).toFloat())
                setOnClickListener { onClick() }
            }
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleView = makeTitle(title)
        titleView.setTextColor(titleColor)
        texts.addView(titleView)
        titleViewOut?.invoke(titleView)
        if (summary != null) {
            val summaryView = makeSummary(summary)
            texts.addView(summaryView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(3)
            })
            summaryViewOut?.invoke(summaryView)
        }
        row.addView(texts)
        if (trailing != null) {
            row.addView(trailing, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(12)
            })
        }
        card.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return row
    }

    private fun chevronView(): ImageView = ImageView(this).apply {
        setImageResource(R.drawable.ic_chevron_right)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setColorFilter(colors.textSecondary)
        layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun addSwitchRow(
        card: LinearLayout,
        titleRes: Int,
        summaryRes: Int,
        checked: Boolean,
        onChange: (Boolean) -> Unit,
    ): ToggleView {
        val toggle = ToggleView(this).apply {
            applyColors(colors)
            setChecked(checked, animate = false)
            contentDescription = getString(titleRes)
        }
        addRow(card, getString(titleRes), getString(summaryRes), trailing = toggle)
        toggle.listener = object : ToggleView.Listener {
            override fun onCheckedChanged(view: ToggleView, isChecked: Boolean) {
                Motion.haptic(view, prefs.haptics, Motion.HAPTIC_KEY)
                onChange(isChecked)
            }
        }
        return toggle
    }

    private fun addSegmentBlock(
        card: LinearLayout,
        titleRes: Int,
        items: List<String>,
        selected: Int,
        onSelected: (Int) -> Unit,
    ): SegmentedControlView {
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        block.addView(makeTitle(getString(titleRes)))
        val seg = SegmentedControlView(this).apply {
            applyColors(colors)
            setItems(items, selected)
        }
        seg.listener = object : SegmentedControlView.Listener {
            override fun onSelected(index: Int) {
                Motion.haptic(seg, prefs.haptics, Motion.HAPTIC_KEY)
                onSelected(index)
            }
        }
        block.addView(seg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })
        card.addView(block, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return seg
    }

    // ---------------------------------------------------------------------
    // Sections
    // ---------------------------------------------------------------------

    private fun buildDefaultHomeSection() {
        addSectionTitle(R.string.settings_default_heading)
        val card = addCard()
        defaultStatus = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = sans()
            setLineSpacing(dp(2f), 1.14f)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            includeFontPadding = false
        }
        card.addView(defaultStatus, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        defaultActionGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val divider = View(this).apply { setBackgroundColor(colors.separator) }
        defaultActionGroup.addView(divider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
            leftMargin = dp(18)
            rightMargin = dp(18)
        })
        addRow(
            card = defaultActionGroup,
            title = getString(R.string.settings_set_default),
            trailing = chevronView(),
            titleColor = colors.accent,
            onClick = { requestDefaultHome() },
        )
        card.addView(defaultActionGroup, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun buildMotionSections() {
        addSectionTitle(R.string.settings_section_motion)

        // Card 1: opening animation
        val launchCard = addCard()
        val block = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        block.addView(makeTitle(getString(R.string.settings_launch_style_title)))
        val styleItems = listOf(
            getString(R.string.settings_launch_style_short_bloom),
            getString(R.string.settings_launch_style_short_cinematic),
            getString(R.string.settings_launch_style_short_quick),
        )
        val seg = SegmentedControlView(this).apply {
            applyColors(colors)
            setItems(styleItems, prefs.launchStyle.coerceIn(0, 2))
        }
        seg.listener = object : SegmentedControlView.Listener {
            override fun onSelected(index: Int) {
                Motion.haptic(seg, prefs.haptics, Motion.HAPTIC_KEY)
                if (prefs.launchStyle != index) {
                    prefs.launchStyle = index
                    updateLaunchUi()
                }
            }
        }
        launchSegment = seg
        block.addView(seg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        launchDesc = makeSummary("")
        block.addView(launchDesc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(11)
        })

        overlayRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(11), dp(10), dp(11))
            background = rippleRounded(colors.accentSoft, colors.ripple, dp(16).toFloat())
            isClickable = true
            isFocusable = true
            setOnClickListener { openOverlaySettings() }
        }
        val overlayTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        overlayTitle = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = sansMedium()
            setTextColor(colors.accent)
            includeFontPadding = false
        }
        overlaySummary = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = sans()
            setTextColor(colors.textSecondary)
            setLineSpacing(dp(1.5f), 1.1f)
            includeFontPadding = false
        }
        overlayTexts.addView(overlayTitle)
        overlayTexts.addView(overlaySummary, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(2)
        })
        overlayRow.addView(overlayTexts)
        val overlayChevron = chevronView().apply {
            setColorFilter(colors.accent)
            layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { leftMargin = dp(6) }
        }
        overlayRow.addView(overlayChevron)
        block.addView(overlayRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })
        launchCard.addView(block, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Card 2: speed, feedback, HUD
        val feedbackCard = addCard()
        speedSegment = addSegmentBlock(
            card = feedbackCard,
            titleRes = R.string.settings_speed_title,
            items = listOf(
                getString(R.string.settings_speed_snappy),
                getString(R.string.settings_speed_smooth),
                getString(R.string.settings_speed_gentle),
            ),
            selected = prefs.speed.coerceIn(0, 2),
            onSelected = { index ->
                if (prefs.speed != index) prefs.speed = index
            },
        )

        reducedNote = makeSummary("")
        val noteWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), 0, dp(20), dp(12))
        }
        noteWrap.addView(reducedNote, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        feedbackCard.addView(noteWrap)

        addDivider(feedbackCard)
        hapticsToggle = addSwitchRow(
            card = feedbackCard,
            titleRes = R.string.settings_haptics,
            summaryRes = R.string.settings_haptics_desc,
            checked = prefs.haptics,
            onChange = { prefs.haptics = it },
        )
        addDivider(feedbackCard)
        hudToggle = addSwitchRow(
            card = feedbackCard,
            titleRes = R.string.settings_hud,
            summaryRes = R.string.settings_hud_desc,
            checked = prefs.hud,
            onChange = { prefs.hud = it },
        )
    }

    private fun buildStyleSection() {
        addSectionTitle(R.string.settings_section_style)
        val card = addCard()
        themeSegment = addSegmentBlock(
            card = card,
            titleRes = R.string.settings_theme,
            items = listOf(
                getString(R.string.settings_theme_system),
                getString(R.string.settings_theme_light),
                getString(R.string.settings_theme_dark),
            ),
            selected = prefs.theme.coerceIn(0, 2),
            onSelected = { index ->
                if (prefs.theme != index) {
                    prefs.theme = index
                    rebuildForTheme()
                }
            },
        )
        addDivider(card)
        labelsToggle = addSwitchRow(
            card = card,
            titleRes = R.string.settings_labels,
            summaryRes = R.string.settings_labels_desc,
            checked = prefs.labels,
            onChange = { prefs.labels = it },
        )
    }

    private fun rebuildForTheme() {
        colors = Palette.appColors(Palette.isDark(this, prefs.theme))
        window.setBackgroundDrawable(ColorDrawable(colors.background))
        buildUi()
    }

    private fun buildWallpaperSection() {
        wallpaperSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(wallpaperSection, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addSectionTitle(R.string.settings_section_wallpaper, wallpaperSection)
        val card = addCard(wallpaperSection)
        val desc = makeSummary(getString(R.string.settings_wallpaper_desc))
        desc.setPadding(dp(18), dp(14), dp(18), dp(6))
        card.addView(desc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val hsv = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setPadding(dp(14), dp(6), dp(14), dp(10))
        }
        wallpaperStrip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        hsv.addView(wallpaperStrip, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        card.addView(hsv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        rebuildWallpaperTiles()
    }

    private fun buildHomeLayoutSection() {
        addSectionTitle(R.string.settings_section_home)
        val card = addCard()
        val desc = makeSummary(getString(R.string.settings_home_desc))
        desc.setPadding(dp(18), dp(14), dp(18), dp(8))
        card.addView(desc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        addDivider(card)
        addRow(
            card = card,
            title = getString(R.string.settings_reset_home),
            trailing = chevronView(),
            titleColor = colors.accent,
            onClick = {
                prefs.layoutResetRequested = true
                Toast.makeText(this, R.string.settings_reset_done, Toast.LENGTH_SHORT).show()
            },
        )
    }

    private fun buildAboutSection() {
        addSectionTitle(R.string.settings_section_about)
        val card = addCard()
        val body = TextView(this).apply {
            text = getString(R.string.settings_about_body, BuildConfig.VERSION_NAME)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = sans()
            setTextColor(colors.textSecondary)
            setLineSpacing(dp(2.5f), 1.16f)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            includeFontPadding = false
        }
        card.addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    // ---------------------------------------------------------------------
    // Dynamic UI state
    // ---------------------------------------------------------------------

    private fun isDefaultHome(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val rm = getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    return rm.isRoleHeld(RoleManager.ROLE_HOME)
                }
            } catch (_: Throwable) {
                // Fall through.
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

    private fun canDrawOverlays(): Boolean = try {
        Settings.canDrawOverlays(this)
    } catch (_: Throwable) {
        false
    }

    private fun updateDefaultHomeUi() {
        if (!::defaultStatus.isInitialized) return
        val isDefault = isDefaultHome()
        defaultStatus.text = getString(if (isDefault) R.string.settings_default_body_on else R.string.settings_default_body_off)
        defaultStatus.setTextColor(if (isDefault) colors.accent else colors.textSecondary)
        defaultActionGroup.visibility = if (isDefault) View.GONE else View.VISIBLE
    }

    private fun updateLaunchUi() {
        if (!::launchDesc.isInitialized) return
        val style = prefs.launchStyle
        launchDesc.text = getString(
            when (style) {
                Prefs.LAUNCH_CINEMATIC -> R.string.settings_launch_cinematic_desc
                Prefs.LAUNCH_QUICK -> R.string.settings_launch_zoom_desc
                else -> R.string.settings_launch_bloom_desc
            },
        )
        if (style == Prefs.LAUNCH_CINEMATIC) {
            val granted = canDrawOverlays()
            overlayRow.visibility = View.VISIBLE
            overlayTitle.text = getString(if (granted) R.string.settings_launch_overlay_granted else R.string.settings_launch_overlay_grant)
            overlaySummary.text = getString(if (granted) R.string.settings_overlay_summary_granted else R.string.settings_overlay_summary)
        } else {
            overlayRow.visibility = View.GONE
        }
    }

    private fun updateReducedMotionUi() {
        if (!::reducedNote.isInitialized) return
        val reduced = Motion.scales(this).reduced
        reducedNote.text = getString(if (reduced) R.string.settings_system_scale_off else R.string.settings_system_scale)
        reducedNote.setTextColor(if (reduced) colors.accent else colors.textSecondary)
    }

    // ---------------------------------------------------------------------
    // Wallpaper strip
    // ---------------------------------------------------------------------

    private fun rebuildWallpaperTiles() {
        if (!::wallpaperStrip.isInitialized) return
        wallpaperStrip.removeAllViews()
        previewTargets.clear()
        val current = prefs.wallpaperId
        if (WallpaperStore.hasCustomWallpaper(this)) {
            addWallpaperTile(Prefs.WALLPAPER_CUSTOM, getString(R.string.settings_wallpaper_custom), current == Prefs.WALLPAPER_CUSTOM)
        }
        for (option in Prefs.BUNDLED_WALLPAPERS) {
            addWallpaperTile(option.id, option.name, current == option.id)
        }
        addGalleryTile()
    }

    private fun addWallpaperTile(id: String, name: String, selected: Boolean) {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(dp(84), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(12)
            }
            isClickable = true
            isFocusable = true
            background = rippleRounded(AndroidColor.TRANSPARENT, colors.ripple, dp(20).toFloat())
            contentDescription = name
            setOnClickListener { selectWallpaper(id) }
        }

        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(142))
        }
        val imageWrap = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            clipToOutline = true
            background = roundedDrawable(colors.surfaceAlt, dp(18).toFloat())
        }
        val image = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        previews[id]?.let { image.setImageBitmap(it) }
        previewTargets.getOrPut(id) { ArrayList() }.add(image)
        imageWrap.addView(image)
        frame.addView(imageWrap)

        if (selected) {
            val ring = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
                background = roundedDrawable(AndroidColor.TRANSPARENT, dp(18).toFloat(), dp(3), colors.accent)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            frame.addView(ring)
            val badge = TextView(this).apply {
                text = "✓"
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = sans(Typeface.BOLD)
                setTextColor(colors.onAccent)
                background = ovalDrawable(colors.accent)
                layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply {
                    topMargin = dp(6)
                    rightMargin = dp(6)
                }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            frame.addView(badge)
        }
        tile.addView(frame)

        val label = TextView(this).apply {
            text = name
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = if (selected) sansMedium() else sans()
            setTextColor(if (selected) colors.accent else colors.textSecondary)
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        tile.addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(7)
        })
        wallpaperStrip.addView(tile)

        if (previews[id] == null) loadPreviewAsync(id)
    }

    private fun addGalleryTile() {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(dp(84), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                rightMargin = dp(4)
            }
            isClickable = true
            isFocusable = true
            contentDescription = getString(R.string.settings_wallpaper_pick)
            setOnClickListener { pickFromGallery() }
        }
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(142))
            clipToOutline = true
            background = rippleRounded(colors.surfaceAlt, colors.ripple, dp(18).toFloat())
        }
        val plus = TextView(this).apply {
            text = "+"
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 34f)
            typeface = sans(Typeface.NORMAL)
            setTextColor(colors.accent)
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        frame.addView(plus)
        tile.addView(frame)
        val label = TextView(this).apply {
            text = getString(R.string.settings_wallpaper_gallery)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = sansMedium()
            setTextColor(colors.textSecondary)
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
        }
        tile.addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(7)
        })
        wallpaperStrip.addView(tile)
    }

    private fun loadPreviewAsync(id: String) {
        if (!previewLoading.add(id)) return
        // Match the tile's aspect ratio; a little sharper than the on-screen size.
        val targetH = dp(360).coerceAtLeast(1)
        val targetW = (targetH.toFloat() * 84f / 142f).toInt().coerceAtLeast(1)
        val appContext = applicationContext
        previewExecutor.execute {
            val bmp = try {
                WallpaperStore.loadPreview(appContext, id, targetW, targetH)
            } catch (_: Throwable) {
                null
            }
            mainHandler.post {
                previewLoading.remove(id)
                if (bmp != null) {
                    previews[id] = bmp
                    if (!isDestroyed) {
                        previewTargets[id]?.forEach { it.setImageBitmap(bmp) }
                    }
                }
            }
        }
    }

    private fun selectWallpaper(id: String) {
        if (prefs.wallpaperId == id) return
        prefs.wallpaperId = id
        prefs.wallpaperVersion += 1
        Motion.haptic(wallpaperStrip, prefs.haptics, Motion.HAPTIC_KEY)
        rebuildWallpaperTiles()
        Toast.makeText(this, R.string.settings_wallpaper_applied, Toast.LENGTH_SHORT).show()
    }

    private fun pickFromGallery() {
        val openDocument = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(openDocument, REQ_PICK_IMAGE)
            return
        } catch (_: Throwable) {
            // Fall through to the simpler picker intent.
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), REQ_PICK_IMAGE)
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.settings_wallpaper_pick_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handlePickedImage(uri: Uri) {
        Toast.makeText(this, R.string.settings_wallpaper_loading, Toast.LENGTH_SHORT).show()
        val (w, h) = screenSize(this)
        val appContext = applicationContext
        previewExecutor.execute {
            val ok = WallpaperStore.saveCustom(appContext, uri, w, h)
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (ok) {
                    previews.remove(Prefs.WALLPAPER_CUSTOM)
                    prefs.wallpaperId = Prefs.WALLPAPER_CUSTOM
                    prefs.wallpaperVersion += 1
                    rebuildWallpaperTiles()
                    Toast.makeText(this, R.string.settings_wallpaper_applied, Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, R.string.settings_wallpaper_pick_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Role & permissions
    // ---------------------------------------------------------------------

    private fun requestDefaultHome() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val rm = getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_HOME_ROLE)
                    return
                }
            } catch (_: Throwable) {
                // Fall through.
            }
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(Settings.ACTION_HOME_SETTINGS), REQ_HOME_SETTINGS)
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.toast_role_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    private fun openOverlaySettings() {
        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_OVERLAY)
        } catch (_: Throwable) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION), REQ_OVERLAY)
            } catch (_: Throwable) {
                Toast.makeText(this, R.string.toast_role_unavailable, Toast.LENGTH_LONG).show()
            }
        }
    }

    @Deprecated("Platform result callback; Activity Result APIs would add a heavy dependency.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_PICK_IMAGE -> {
                if (resultCode == RESULT_OK) {
                    data?.data?.let { handlePickedImage(it) }
                }
            }
            REQ_HOME_ROLE, REQ_HOME_SETTINGS -> {
                if (isDefaultHome()) {
                    Toast.makeText(this, R.string.onboarding_default_done, Toast.LENGTH_SHORT).show()
                } else if (requestCode == REQ_HOME_ROLE) {
                    Toast.makeText(this, R.string.toast_role_unavailable, Toast.LENGTH_LONG).show()
                }
                updateDefaultHomeUi()
            }
            REQ_OVERLAY -> updateLaunchUi()
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
        const val SECTION_WALLPAPER = "wallpaper"

        private const val REQ_HOME_ROLE = 2001
        private const val REQ_HOME_SETTINGS = 2002
        private const val REQ_OVERLAY = 2003
        private const val REQ_PICK_IMAGE = 2004
        private const val SCROLL_VIEW_ID = 0x4261636F // "Baco" – stable id so ScrollView restores its own position.
    }
}
