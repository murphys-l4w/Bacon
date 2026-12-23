package com.bacon.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bacon.launcher.R
import com.bacon.launcher.model.AppEntry
import com.bacon.launcher.model.IconCache
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * The One UI style app drawer: a frosted-glass sheet (pre-blurred wallpaper) that
 * springs up from the bottom, dims/recedes Home behind it, and offers search,
 * alphabetised apps and a shortcut to Launcher settings.
 */
class DrawerRootView(
    context: Context,
    private val icons: IconCache,
) : FrameLayout(context) {

    interface Listener {
        fun onDrawerProgress(progress: Float)
        fun onDrawerOpened()
        fun onDrawerClosed()
        fun onLaunchRequested(entry: AppEntry, iconRectInWindow: RectF)
        fun onLongPressApp(entry: AppEntry, anchorInWindow: RectF)
        fun onOpenSettings()
        fun onWebSearch(query: String)
    }

    var listener: Listener? = null

    private val footer: LinearLayout
    private val searchPill: FrameLayout
    private val searchIcon: ImageView
    private val searchInput: EditText
    private val clearButton: TextView
    private val settingsButton: ImageView
    private val recycler: RecyclerView
    private val emptyView: TextView
    private val content: LinearLayout
    private val adapter: AppsAdapter

    private var allApps: List<AppEntry> = emptyList()
    private var filtered: List<AppEntry> = emptyList()
    private var colors: DrawerColors = Palette.drawerColors(false)

    private var frost: Bitmap? = null
    private val frostPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val dstRect = RectF()

    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0

    // Motion
    private val spring = Spring(0f, 0f, stiffness = 320f, damping = 0.90f)
    private var progress = 0f
    private var target = 0f
    private var animating = false
    private var frameScheduled = false
    private var lastFrameNanos = 0L
    private var lastReportedProgress = -1f
    private var dragActive = false
    private var suppressFilter = false

    private val choreographer = Choreographer.getInstance()
    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos -> doFrame(frameTimeNanos) }

    // Downward swipe-to-close
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var trackingDown = false
    private var dragging = false
    private var downX = 0f
    private var downY = 0f
    private var dragOriginY = 0f
    private var dragStartProgress = 1f
    private var velocityTracker: VelocityTracker? = null

    init {
        setWillNotDraw(false)
        // INVISIBLE (not GONE) so FrameLayout keeps it measured and full-height for spring math.
        visibility = View.INVISIBLE
        clipChildren = true

        content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }

        // One UI 9 style: the search field lives in a pill at the bottom of the drawer.
        footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(56))
        }

        searchPill = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
        }
        searchIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_search)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.START or Gravity.CENTER_VERTICAL).apply {
                leftMargin = dp(16)
            }
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        searchInput = EditText(context).apply {
            layoutParams = FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setPadding(dp(46), 0, dp(44), 0)
            background = null
            hint = context.getString(R.string.drawer_search_hint)
            setSingleLine(true)
            maxLines = 1
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = context.sans()
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setSelectAllOnFocus(false)
        }
        clearButton = TextView(context).apply {
            layoutParams = FrameLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL)
            gravity = Gravity.CENTER
            text = "✕"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = context.sansMedium()
            visibility = View.GONE
            isClickable = true
            isFocusable = true
            contentDescription = "Clear search"
            setOnClickListener { searchInput.setText("") }
        }
        searchPill.addView(searchIcon)
        searchPill.addView(searchInput)
        searchPill.addView(clearButton)

        settingsButton = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { leftMargin = dp(8) }
            setImageResource(R.drawable.ic_settings)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(R.string.menu_settings)
            setOnClickListener { listener?.onOpenSettings() }
        }
        footer.addView(searchPill)
        footer.addView(settingsButton)

        adapter = AppsAdapter(icons, object : AppsAdapter.Listener {
            override fun onAppClick(entry: AppEntry, iconRectInWindow: RectF) {
                listener?.onLaunchRequested(entry, iconRectInWindow)
            }

            override fun onAppLongClick(entry: AppEntry, anchorInWindow: RectF) {
                listener?.onLongPressApp(entry, anchorInWindow)
            }
        })

        recycler = RecyclerView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            layoutManager = GridLayoutManager(context, 4)
            adapter = this@DrawerRootView.adapter
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(8))
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            itemAnimator = null
            isVerticalScrollBarEnabled = false
            setHasFixedSize(false)
        }
        content.addView(recycler)

        emptyView = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(80))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = context.sans()
            visibility = View.GONE
        }
        content.addView(emptyView)
        content.addView(footer)

        addView(content)

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (suppressFilter) return
                clearButton.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                applyFilter()
            }
        })
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                val query = searchInput.text.toString().trim()
                if (query.isNotEmpty() && filtered.isEmpty()) {
                    listener?.onWebSearch(query)
                }
                hideKeyboard()
                searchInput.clearFocus()
                true
            } else {
                false
            }
        }
        searchInput.setOnClickListener {
            // A tap on the pill focuses the field and brings the keyboard up.
            searchInput.requestFocus()
            showKeyboard()
        }

        applyColors()
        applyFilter()
    }

    fun setFrost(bitmap: Bitmap?) {
        frost = bitmap
        invalidate()
    }

    fun setColors(newColors: DrawerColors) {
        if (colors != newColors) {
            colors = newColors
            applyColors()
            invalidate()
        }
    }

    fun setInsets(left: Int, top: Int, right: Int, bottom: Int) {
        insetLeft = left; insetTop = top; insetRight = right; insetBottom = bottom
        content.setPadding(left + dp(10), top + dp(10), right + dp(10), bottom + dp(10))
        recycler.setPadding(0, dp(8), 0, dp(8))
        emptyView.setPadding(dp(28), dp(28), dp(28), dp(24))
    }

    fun setApps(apps: List<AppEntry>) {
        allApps = apps
        applyFilter()
    }

    fun iconUpdated(key: String) {
        adapter.iconUpdated(key)
    }

    private fun applyColors() {
        searchPill.background = rippleRounded(colors.pill, colors.ripple, dp(24).toFloat())
        settingsButton.background = rippleOval(colors.pill, colors.ripple)
        clearButton.background = rippleOval(0x00000000, colors.ripple)
        searchIcon.setColorFilter(colors.iconTint)
        settingsButton.setColorFilter(colors.iconTint)
        searchInput.setTextColor(colors.textPrimary)
        searchInput.setHintTextColor(colors.textSecondary)
        clearButton.setTextColor(colors.textSecondary)
        emptyView.setTextColor(colors.textSecondary)
        adapter.setColors(colors)
    }

    private fun applyFilter() {
        val query = searchInput.text?.toString()?.trim()?.lowercase(Locale.getDefault()).orEmpty()
        filtered = if (query.isEmpty()) {
            allApps
        } else {
            allApps.filter { it.label.lowercase(Locale.getDefault()).contains(query) }
        }
        adapter.submit(filtered)
        val empty = filtered.isEmpty()
        recycler.visibility = if (empty) View.GONE else View.VISIBLE
        emptyView.visibility = if (empty) View.VISIBLE else View.GONE
        if (empty) {
            emptyView.text = if (query.isEmpty()) {
                context.getString(R.string.no_apps_title)
            } else {
                context.getString(R.string.no_apps_title) + "\n\n" + context.getString(R.string.no_apps_body)
            }
        }
    }

    private fun clearSearch() {
        if (searchInput.text.isNullOrEmpty()) {
            applyFilter()
        } else {
            suppressFilter = false
            searchInput.setText("")
            applyFilter()
        }
        clearButton.visibility = View.GONE
    }

    // ---------------------------------------------------------------------
    // Backdrop
    // ---------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w > 0 && h > 0) {
            val bmp = frost
            if (bmp != null) {
                val src = BlurUtil.centerCropRect(bmp.width, bmp.height, w, h)
                dstRect.set(0f, 0f, w.toFloat(), h.toFloat())
                canvas.drawBitmap(bmp, src, dstRect, frostPaint)
            } else {
                canvas.drawColor(if (colors.dark) 0xFF10141C.toInt() else 0xFFE9EDF4.toInt())
            }
            canvas.drawColor(colors.scrim)
        }
        super.onDraw(canvas)
    }

    // ---------------------------------------------------------------------
    // Open / close / drag motion
    // ---------------------------------------------------------------------

    fun open() {
        if (visibility != View.VISIBLE) {
            visibility = View.VISIBLE
            translationY = height.toFloat()
            alpha = 0f
        }
        if (animating && target == 1f) return
        dragActive = false
        spring.value = progress
        spring.target = 1f
        spring.velocity = 0f
        target = 1f
        animating = true
        lastFrameNanos = 0L
        ensureLoop()
    }

    /** Focuses the search field and shows the keyboard (used by the Home search pill). */
    fun focusSearch() {
        if (visibility != View.VISIBLE) return
        searchInput.requestFocus()
        showKeyboard()
    }

    fun close() {
        if (visibility != View.VISIBLE) return
        hideKeyboard()
        searchInput.clearFocus()
        if (animating && target == 0f) return
        dragActive = false
        spring.value = progress
        spring.target = 0f
        spring.velocity = 0f
        target = 0f
        animating = true
        lastFrameNanos = 0L
        ensureLoop()
    }

    /** Closes without animation; used after an app launch or a Home-button press. */
    fun closeImmediately() {
        stopLoop()
        dragActive = false
        animating = false
        spring.snap(0f)
        progress = 0f
        target = 0f
        hideKeyboard()
        searchInput.clearFocus()
        clearSearch()
        applyProgress(0f)
        visibility = View.INVISIBLE
        translationY = height.toFloat()
        alpha = 0f
        listener?.onDrawerClosed()
    }

    /** Called from HomeView while the user swipes up from the Home screen. */
    fun dragTo(newProgress: Float) {
        stopLoop()
        dragActive = true
        if (visibility != View.VISIBLE) visibility = View.VISIBLE
        progress = newProgress.coerceIn(0f, 1f)
        spring.value = progress
        spring.target = progress
        spring.velocity = 0f
        target = progress
        applyProgress(progress)
    }

    /** Called when the swipe-up gesture on Home ends. */
    fun release(velocityY: Float) {
        dragActive = false
        val h = height.coerceAtLeast(1).toFloat()
        val shouldOpen = when {
            velocityY < -850f -> true
            velocityY > 900f -> false
            else -> progress > 0.28f
        }
        target = if (shouldOpen) 1f else 0f
        spring.value = progress
        spring.target = target
        spring.velocity = (-velocityY / h).coerceIn(-12f, 12f)
        animating = true
        lastFrameNanos = 0L
        ensureLoop()
    }

    fun handleBack(): Boolean {
        if (visibility != View.VISIBLE) return false
        close()
        return true
    }

    val isVisibleForBack: Boolean get() = visibility == View.VISIBLE

    private fun doFrame(frameTimeNanos: Long) {
        frameScheduled = false
        if (!animating) return
        val dt = if (lastFrameNanos == 0L) 1f / 60f else ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat()
        lastFrameNanos = frameTimeNanos
        val moving = spring.step(dt.coerceIn(0.001f, 0.05f), 0.0012f, 0.02f)
        progress = spring.value.coerceIn(0f, 1f)
        applyProgress(progress)
        if (moving) {
            ensureLoop()
        } else {
            animating = false
            lastFrameNanos = 0L
            progress = target.coerceIn(0f, 1f)
            spring.snap(progress)
            applyProgress(progress)
            if (target <= 0f) {
                finishClosed()
            } else {
                listener?.onDrawerOpened()
            }
        }
    }

    private fun applyProgress(p: Float) {
        val clamped = p.coerceIn(0f, 1f)
        translationY = (1f - clamped) * height
        alpha = smoothStep(0f, 0.72f, clamped)
        if (abs(clamped - lastReportedProgress) > 0.0004f) {
            lastReportedProgress = clamped
            listener?.onDrawerProgress(clamped)
        }
    }

    private fun finishClosed() {
        visibility = View.INVISIBLE
        translationY = height.toFloat()
        alpha = 0f
        hideKeyboard()
        searchInput.clearFocus()
        clearSearch()
        listener?.onDrawerClosed()
    }

    private fun ensureLoop() {
        if (!frameScheduled) {
            frameScheduled = true
            choreographer.postFrameCallback(frameCallback)
        }
    }

    private fun stopLoop() {
        if (frameScheduled) {
            choreographer.removeFrameCallback(frameCallback)
            frameScheduled = false
        }
        lastFrameNanos = 0L
    }

    private fun hideKeyboard() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
        } catch (_: Throwable) {
            // Keyboard service can be transiently unavailable; nothing to do.
        }
    }

    private fun showKeyboard() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT)
        } catch (_: Throwable) {
            // Ignore; the field remains focused and editable.
        }
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDetachedFromWindow()
    }

    // ---------------------------------------------------------------------
    // Swipe-down-to-close gesture (works from the header or when the grid is at the top)
    // ---------------------------------------------------------------------

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (visibility != View.VISIBLE || dragActive) return super.onInterceptTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                trackingDown = true
                dragging = false
                downX = ev.x
                downY = ev.y
                VelocityTracker.obtain().let { vt ->
                    velocityTracker?.recycle()
                    velocityTracker = vt
                    vt.addMovement(ev)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(ev)
                if (trackingDown && !dragging) {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    if (dy > touchSlop && abs(dy) > abs(dx) && !recycler.canScrollVertically(-1)) {
                        startDragFromIntercept(ev)
                        return true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                trackingDown = false
                velocityTracker?.addMovement(ev)
            }
        }
        return super.onInterceptTouchEvent(ev)
    }

    private fun startDragFromIntercept(ev: MotionEvent) {
        dragging = true
        trackingDown = false
        stopLoop()
        animating = false
        dragActive = true
        dragStartProgress = progress
        dragOriginY = ev.y
        if (parent != null) parent.requestDisallowInterceptTouchEvent(true)
        // Apply the movement that crossed the slop so the sheet follows immediately.
        updateDrag(ev.y)
    }

    private fun updateDrag(y: Float) {
        val h = height.coerceAtLeast(1).toFloat()
        val p = (dragStartProgress - (y - dragOriginY) / h).coerceIn(0f, 1f)
        progress = p
        spring.value = p
        spring.target = p
        applyProgress(p)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!dragging) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                updateDrag(event.y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000)
                val vy = velocityTracker?.yVelocity ?: 0f
                dragging = false
                dragActive = false
                if (parent != null) parent.requestDisallowInterceptTouchEvent(false)
                val shouldClose = vy > 900f || (vy > -500f && progress < 0.72f)
                val h = height.coerceAtLeast(1).toFloat()
                target = if (shouldClose) 0f else 1f
                spring.value = progress
                spring.target = target
                spring.velocity = (-vy / h).coerceIn(-12f, 12f)
                animating = true
                lastFrameNanos = 0L
                ensureLoop()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                dragActive = false
                if (parent != null) parent.requestDisallowInterceptTouchEvent(false)
                target = 1f
                spring.value = progress
                spring.target = 1f
                spring.velocity = 0f
                animating = true
                lastFrameNanos = 0L
                ensureLoop()
                return true
            }
        }
        return true
    }
}
