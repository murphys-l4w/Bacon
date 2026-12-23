package com.bacon.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import com.bacon.launcher.model.AppEntry
import com.bacon.launcher.model.HomeLayout
import com.bacon.launcher.model.IconCache
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The Home screen: a hand-drawn One UI style canvas with a large clock, a 4×4
 * page grid, a frosted dock, velocity-aware spring paging and gesture handling
 * for opening the app drawer or an app.
 *
 * Everything is drawn with pre-rendered icon bitmaps and eight reused Paint
 * objects; scrolling only changes one float (the page offset), so frames stay
 * cheap even on mid-range phones.
 */
class HomeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    interface Listener {
        fun onLaunchApp(entry: AppEntry, iconRect: RectF)
        fun onLongPressIcon(entry: AppEntry, inDock: Boolean, anchor: RectF)
        fun onLongPressEmpty(x: Float, y: Float)
        fun onReorder(entry: AppEntry, fromDock: Boolean, toDock: Boolean, toIndex: Int)
        fun onSearchRequested()
        fun onDrawerDrag(progress: Float)
        fun onDrawerRelease(velocityY: Float)
        fun onPageScrolled(fraction: Float, pages: Int)
        fun onHaptic(type: Int)
    }

    var listener: Listener? = null
    var iconCache: IconCache? = null

    private var entriesByKey: Map<String, AppEntry> = emptyMap()
    private var allEntries: List<AppEntry> = emptyList()
    private var homeKeys: List<String> = emptyList()
    private var dockKeys: List<String> = emptyList()
    private var pages: List<List<AppEntry>> = listOf(emptyList())
    private var dockApps: List<AppEntry> = emptyList()
    private var loading = true
    private var labelsEnabled = true
    private var lightWallpaper = true

    val pageCount: Int get() = pages.size

    // Insets (pixels) from the edge-to-edge window.
    private var insetLeft = 0
    private var insetTop = 0
    private var insetRight = 0
    private var insetBottom = 0

    // Density-derived metrics.
    private var widgetTop = 0f
    private var widgetHeight = 0f
    private var widgetRadius = 0f
    private var widgetLeft = 0f
    private var widgetRight = 0f
    private var gridLeft = 0f
    private var gridTop = 0f
    private var cellW = 1f
    private var cellH = 1f
    private var iconSize = 56f
    private var dockIconSize = 52f
    private var labelGap = 5f
    private var dockLeft = 0f
    private var dockRight = 0f
    private var dockTop = 0f
    private var dockBottom = 0f
    private var dockH = 72f
    private var dockPadH = 8f
    private var indicatorY = 0f
    private var labelHeight = 16f
    private var contentHeight = 78f
    private var metricsReady = false

    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.sansLight()
        textAlign = Paint.Align.LEFT
    }
    private val datePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.sansMedium()
        textAlign = Paint.Align.LEFT
    }
    private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.sansMedium()
        textAlign = Paint.Align.CENTER
    }
    private val iconPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val cardFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val cardShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val calTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.sansMedium()
        textAlign = Paint.Align.LEFT
    }
    private val calWeekPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.sansMedium()
        textAlign = Paint.Align.CENTER
    }
    private val calNumPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.sans()
        textAlign = Paint.Align.CENTER
    }
    private val calTodayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dockFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dockShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dockStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val loadingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.sansMedium()
        textAlign = Paint.Align.CENTER
    }
    private val rectF = RectF()
    private val outerRectF = RectF()
    private val pillRect = RectF()
    private val cardRectF = RectF()
    private val dropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val searchRect = RectF()
    private val searchGlyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val searchTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = context.sansMedium()
        textAlign = Paint.Align.LEFT
    }

    private val timeFormat = SimpleDateFormat("H:mm", Locale.getDefault())
    private val dateFormat = SimpleDateFormat("EEE, d MMMM", Locale.getDefault())
    private val shortDateFormat = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
    private var timeText: String = ""
    private var dateText: String = ""
    private var shortDateText: String = ""

    // Mini month calendar, rebuilt once per minute (never inside onDraw).
    private val calCells = IntArray(42)
    private val calWeekLetters = CharArray(7)
    private var calMonthLabel = ""
    private var calTodaySlot = -1
    private var calRows = 5

    private val labelCache = HashMap<String, CharSequence>()

    // Motion.
    private val pageSpring = Spring(0f, 0f, stiffness = 380f, damping = 0.88f)
    private val pressSpring = Spring(1f, 1f, stiffness = 700f, damping = 0.55f)
    private var pageOffsetPx = 0f
    private var snapOriginPage = 0
    private var lastPageIndex = 0
    private var pageOffsetBeforeSizeChange = 0f
    private var lastParallaxSent = Float.NaN
    private var lastParallaxPages = -1

    private val choreographer = Choreographer.getInstance()
    private var frameScheduled = false
    private var lastFrameNanos = 0L
    private val frameCallback = Choreographer.FrameCallback { frameTimeNanos ->
        frameScheduled = false
        val dt = if (lastFrameNanos == 0L) 1f / 60f else ((frameTimeNanos - lastFrameNanos) / 1_000_000_000.0).toFloat()
        lastFrameNanos = frameTimeNanos
        var running = false
        val pageMoving = pageSpring.step(dt.coerceIn(0.001f, 0.05f), 0.5f, 4f)
        if (pageMoving) {
            pageOffsetPx = pageSpring.value
            dispatchParallax()
            running = true
        } else {
            val targetPx = pageSpring.target
            if (pageOffsetPx != targetPx) {
                pageOffsetPx = targetPx
                dispatchParallax()
            }
            val settledPage = (targetPx / width.coerceAtLeast(1)).roundToInt().coerceIn(0, pages.size - 1)
            if (settledPage != snapOriginPage && pages.size > 1) {
                snapOriginPage = settledPage
                if (settledPage != lastPageIndex) {
                    lastPageIndex = settledPage
                    listener?.onHaptic(Motion.HAPTIC_TICK)
                }
            }
        }
        val pressMoving = pressSpring.step(dt.coerceIn(0.001f, 0.05f), 0.002f, 0.03f)
        if (pressMoving) running = true
        if (running) {
            invalidate()
            ensureFrameLoop()
        } else {
            lastFrameNanos = 0L
        }
    }

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = false
        refreshClock()
        applyMetrics()
    }

    fun refreshClock() {
        val now = Date()
        timeText = timeFormat.format(now)
        dateText = dateFormat.format(now)
        shortDateText = shortDateFormat.format(now).uppercase(Locale.getDefault())
        buildCalendar()
        invalidate()
    }

    /** Fills the mini-calendar cells for the current month. Runs once a minute. */
    private fun buildCalendar() {
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH)
        val today = cal.get(Calendar.DAY_OF_MONTH)
        val firstDow = cal.firstDayOfWeek
        val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val probe = Calendar.getInstance().apply {
            clear()
            set(year, month, 1)
        }
        val leading = ((probe.get(Calendar.DAY_OF_WEEK) - firstDow) + 7) % 7
        val rows = ((leading + daysInMonth + 6) / 7).coerceIn(4, 6)
        calRows = rows
        calCells.fill(0)
        for (day in 1..daysInMonth) {
            calCells[leading + day - 1] = day
        }
        calTodaySlot = if (today == cal[Calendar.DAY_OF_MONTH]) leading + today - 1 else -1
        calMonthLabel = SimpleDateFormat("MMM", Locale.getDefault()).format(probe.time).uppercase(Locale.getDefault())
        val symbols = DateFormatSymbols.getInstance(Locale.getDefault())
        for (i in 0 until 7) {
            val dow = ((firstDow - 1 + i) % 7) + 1
            calWeekLetters[i] = symbols.shortWeekdays[dow].firstOrNull()?.uppercaseChar() ?: ' '
        }
    }

    fun setLoading(isLoading: Boolean) {
        if (loading != isLoading) {
            loading = isLoading
            invalidate()
        }
    }

    fun setLightWallpaper(light: Boolean) {
        if (lightWallpaper != light) {
            lightWallpaper = light
            invalidate()
        }
    }

    fun setLabels(enabled: Boolean) {
        if (labelsEnabled != enabled) {
            labelsEnabled = enabled
            metricsReady = false
            ensureMetrics()
            invalidate()
        }
    }

    fun setInsets(left: Int, top: Int, right: Int, bottom: Int) {
        if (left == insetLeft && top == insetTop && right == insetRight && bottom == insetBottom) return
        insetLeft = left; insetTop = top; insetRight = right; insetBottom = bottom
        metricsReady = false
        ensureMetrics()
        invalidate()
    }

    fun setData(
        entries: List<AppEntry>,
        homeKeys: List<String>,
        dockKeys: List<String>,
        lightWallpaper: Boolean,
        labels: Boolean,
        loading: Boolean,
    ) {
        this.allEntries = entries
        this.entriesByKey = entries.associateBy { it.key }
        this.homeKeys = homeKeys
        this.dockKeys = dockKeys
        this.lightWallpaper = lightWallpaper
        if (this.labelsEnabled != labels) {
            this.labelsEnabled = labels
            metricsReady = false
        }
        this.loading = loading
        rebuildPages(keepPage = true)
        metricsReady = false
        ensureMetrics()
        invalidate()
    }

    fun goToPage(page: Int, animate: Boolean) {
        if (width <= 0) return
        val target = page.coerceIn(0, pages.size - 1)
        val targetPx = target * width.toFloat()
        snapOriginPage = currentPageIndex()
        if (animate) {
            pageSpring.value = pageOffsetPx
            pageSpring.velocity = 0f
            pageSpring.target = targetPx
            ensureFrameLoop()
        } else {
            pageSpring.snap(targetPx)
            pageOffsetPx = targetPx
            lastPageIndex = target
            dispatchParallax()
            invalidate()
        }
    }

    private fun rebuildPages(keepPage: Boolean) {
        val previousPage = if (width > 0) currentPageIndex() else 0
        val list = homeKeys.mapNotNull { entriesByKey[it] }
        pages = if (list.isEmpty()) listOf(emptyList()) else list.chunked(16)
        dockApps = dockKeys.mapNotNull { entriesByKey[it] }.take(5)
        labelCache.clear()
        if (width > 0) {
            val target = if (keepPage) previousPage.coerceIn(0, pages.size - 1) else 0
            val targetPx = target * width.toFloat()
            pageSpring.snap(targetPx)
            pageOffsetPx = targetPx
            lastPageIndex = target
            snapOriginPage = target
            dispatchParallax()
        }
    }

    private fun ensureFrameLoop() {
        if (!frameScheduled) {
            frameScheduled = true
            choreographer.postFrameCallback(frameCallback)
        }
    }

    private fun dispatchParallax() {
        val p = pages.size
        val fraction = if (p <= 1 || width <= 0) 0f else (pageOffsetPx / (width.toFloat() * (p - 1))).coerceIn(-0.15f, 1.15f)
        if (fraction != lastParallaxSent || p != lastParallaxPages) {
            lastParallaxSent = fraction
            lastParallaxPages = p
            listener?.onPageScrolled(fraction, p)
        }
    }

    private fun applyMetrics() {
        val d = resources.displayMetrics.density
        val scaled = resources.displayMetrics.scaledDensity
        timePaint.textSize = 40f * scaled
        datePaint.textSize = 12.5f * scaled
        labelPaint.textSize = 11.5f * scaled
        loadingPaint.textSize = 14f * scaled
        calTitlePaint.textSize = 11f * scaled
        calWeekPaint.textSize = 8.5f * scaled
        calNumPaint.textSize = 9.5f * scaled
        searchTextPaint.textSize = 14f * scaled

        iconSize = 56f * d
        dockIconSize = 52f * d
        labelGap = 5f * d
        dockH = 72f * d
        dockPadH = 6f * d

        val sidePad = 16f * d
        widgetLeft = insetLeft + sidePad
        widgetRight = width.toFloat() - insetRight - sidePad
        widgetTop = insetTop + 14f * d
        widgetHeight = 112f * d
        widgetRadius = 26f * d

        val gridSidePad = 8f * d
        gridLeft = insetLeft + gridSidePad
        val right = width.toFloat() - insetRight - gridSidePad
        cellW = ((right - gridLeft) / 4f).coerceAtLeast(1f)

        val lfm = labelPaint.fontMetrics
        labelHeight = (-lfm.ascent + lfm.descent).coerceAtLeast(1f)
        contentHeight = iconSize + if (labelsEnabled) labelGap + labelHeight else 0f
        gridTop = widgetTop + widgetHeight + 22f * d

        val dockSide = 14f * d
        dockLeft = insetLeft + dockSide
        dockRight = (width.toFloat() - insetRight - dockSide).coerceAtLeast(dockLeft + 1f)
        dockBottom = height.toFloat() - insetBottom - 12f * d
        dockTop = dockBottom - dockH
        indicatorY = dockTop - 15f * d
        // Search pill between the grid and the page indicator, like One UI Home.
        val pillH = 46f * d
        val pillTop = indicatorY - 14f * d - pillH
        searchRect.set(insetLeft + 18f * d, pillTop, width.toFloat() - insetRight - 18f * d, pillTop + pillH)
        val gridBottom = pillTop - 14f * d
        cellH = ((gridBottom - gridTop) / 4f).coerceAtLeast(1f)
        labelCache.clear()
    }

    private fun ensureMetrics() {
        if (!metricsReady || cellW <= 1f) {
            applyMetrics()
            metricsReady = true
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val page = if (oldw > 0) ((pageOffsetPx + oldw * 0.5f) / oldw).toInt().coerceIn(0, pages.size - 1) else 0
        applyMetrics()
        metricsReady = true
        val targetPx = page * w.toFloat()
        pageSpring.snap(targetPx)
        pageOffsetPx = targetPx
        lastPageIndex = page
        snapOriginPage = page
        dispatchParallax()
    }

    private fun clampPageOffsetDuringDrag(raw: Float): Float {
        val maxOffset = (pages.size - 1) * width.toFloat()
        if (raw < 0f) return raw * 0.32f
        if (raw > maxOffset) return maxOffset + (raw - maxOffset) * 0.32f
        return raw
    }

    private fun currentPageIndex(): Int {
        if (width <= 0) return 0
        return (pageOffsetPx / width.toFloat()).roundToInt().coerceIn(0, pages.size - 1)
    }

    private fun cellLeft(col: Int): Float = gridLeft + col * cellW

    private fun cellTop(row: Int): Float = gridTop + row * cellH

    private fun iconTopInCell(): Float = (cellH - contentHeight) / 2f

    private fun iconRectInCell(col: Int, row: Int, out: RectF): RectF {
        val cx = cellLeft(col) + cellW / 2f
        val top = cellTop(row) + iconTopInCell()
        out.set(cx - iconSize / 2f, top, cx + iconSize / 2f, top + iconSize)
        return out
    }

    private fun dockSlotWidth(): Float {
        val usable = dockRight - dockLeft - dockPadH * 2f
        return usable / 5f
    }

    /** Keeps fewer than five dock icons centred inside the frosted pill. */
    private fun dockStartSlot(): Float = (HomeLayout.DOCK_SLOTS - dockApps.size) / 2f

    private fun dockSlotCenterX(index: Int): Float {
        val sw = dockSlotWidth()
        return dockLeft + dockPadH + (dockStartSlot() + index + 0.5f) * sw
    }

    private fun dockSlotRect(slot: Int, out: RectF): RectF {
        val sw = dockSlotWidth()
        val left = dockLeft + dockPadH + (dockStartSlot() + slot) * sw
        out.set(left, dockTop, left + sw, dockBottom)
        return out
    }

    private fun dockIconRect(slot: Int, out: RectF): RectF {
        dockSlotRect(slot, rectF)
        val cx = rectF.centerX()
        val cy = rectF.centerY()
        out.set(cx - dockIconSize / 2f, cy - dockIconSize / 2f, cx + dockIconSize / 2f, cy + dockIconSize / 2f)
        return out
    }

    // ---------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        ensureMetrics()
        val offset = pageOffsetPx
        val count = pages.size
        val w = width.toFloat()
        for (i in 0 until count) {
            val baseX = i * w - offset
            if (baseX <= -w - 1f || baseX >= w + 1f) continue
            canvas.save()
            canvas.translate(baseX, 0f)
            if (i == 0) {
                canvas.save()
                canvas.translate(-offset * 0.10f, 0f)
                drawWidgets(canvas)
                canvas.restore()
            }
            drawPageIcons(canvas, pages[i])
            canvas.restore()
        }
        drawDock(canvas)
        drawSearchPill(canvas)
        drawPageIndicator(canvas)
        drawDragOverlay(canvas)
        if (loading && allEntries.isEmpty()) {
            loadingPaint.color = if (lightWallpaper) 0xB3101B26.toInt() else 0xB3FFFFFF.toInt()
            val cx = w / 2f
            val cy = gridTop + (cellH * 2f)
            canvas.drawText(context.getString(com.bacon.launcher.R.string.apps_loading), cx, cy, loadingPaint)
        }
    }

    private fun drawWidgets(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val gap = 10f * d
        val half = (widgetRight - widgetLeft - gap) / 2f
        cardRectF.set(widgetLeft, widgetTop, widgetLeft + half, widgetTop + widgetHeight)
        drawGlassCard(canvas, cardRectF, d)
        drawTimeCard(canvas, cardRectF, d)
        cardRectF.set(widgetLeft + half + gap, widgetTop, widgetRight, widgetTop + widgetHeight)
        drawGlassCard(canvas, cardRectF, d)
        drawCalendarCard(canvas, cardRectF, d)
    }

    /** Translucent One UI style card: soft shadow, frosted fill, hairline highlight. */
    private fun drawGlassCard(canvas: Canvas, r: RectF, d: Float) {
        canvas.save()
        canvas.translate(0f, 4f * d)
        cardShadowPaint.color = if (lightWallpaper) 0x180A1420 else 0x42000000
        canvas.drawRoundRect(r, widgetRadius, widgetRadius, cardShadowPaint)
        canvas.restore()
        cardFillPaint.color = 0x70FFFFFF
        canvas.drawRoundRect(r, widgetRadius, widgetRadius, cardFillPaint)
        cardStrokePaint.strokeWidth = 1f * d
        cardStrokePaint.color = 0x9AFFFFFF.toInt()
        canvas.drawRoundRect(r, widgetRadius, widgetRadius, cardStrokePaint)
    }

    private fun drawTimeCard(canvas: Canvas, r: RectF, d: Float) {
        val pad = 16f * d
        datePaint.color = 0xA6111A24.toInt()
        canvas.drawText(shortDateText, r.left + pad, r.top + pad - datePaint.fontMetrics.ascent, datePaint)
        timePaint.color = 0xE6111A24.toInt()
        val tfm = timePaint.fontMetrics
        canvas.drawText(timeText, r.left + pad, r.bottom - pad - tfm.descent, timePaint)
    }

    private fun drawCalendarCard(canvas: Canvas, r: RectF, d: Float) {
        val pad = 12f * d
        calTitlePaint.color = 0xE6111A24.toInt()
        val titleFm = calTitlePaint.fontMetrics
        canvas.drawText(calMonthLabel, r.left + pad, r.top + pad - titleFm.ascent, calTitlePaint)

        val colW = (r.width() - pad * 2f) / 7f
        val weekTop = r.top + pad + (-titleFm.ascent + titleFm.descent) + 4f * d
        val weekFm = calWeekPaint.fontMetrics
        calWeekPaint.color = 0x8A111A24.toInt()
        for (i in 0 until 7) {
            canvas.drawText(
                calWeekLetters[i].toString(),
                r.left + pad + colW * (i + 0.5f),
                weekTop - weekFm.ascent,
                calWeekPaint,
            )
        }
        val gridTopY = weekTop + (-weekFm.ascent + weekFm.descent) + 2f * d
        val rowH = ((r.bottom - pad - gridTopY) / calRows).coerceAtLeast(1f)
        for (i in 0 until calRows * 7) {
            val day = calCells[i]
            if (day == 0) continue
            val cx = r.left + pad + colW * (i % 7 + 0.5f)
            val cy = gridTopY + rowH * (i / 7 + 0.5f)
            val isToday = i == calTodaySlot
            if (isToday) {
                calTodayPaint.color = 0xFF4C8DFF.toInt()
                val textW = calNumPaint.measureText(day.toString())
                val hh = rowH * 0.78f
                val ww = max(textW + 6f * d, hh)
                rectF.set(cx - ww / 2f, cy - hh / 2f, cx + ww / 2f, cy + hh / 2f)
                canvas.drawRoundRect(rectF, hh / 2f, hh / 2f, calTodayPaint)
            }
            calNumPaint.color = if (isToday) 0xFFFFFFFF.toInt() else 0xC7111A24.toInt()
            canvas.drawText(
                day.toString(),
                cx,
                cy - (calNumPaint.descent() + calNumPaint.ascent()) / 2f,
                calNumPaint,
            )
        }
    }

    private fun drawPageIcons(canvas: Canvas, apps: List<AppEntry>) {
        val icons = iconCache ?: return
        val labelColor = if (lightWallpaper) 0xEE0E1924.toInt() else 0xF2FFFFFF.toInt()
        labelPaint.color = labelColor
        val outerSide = iconSize / IconArt.ICON_IN_SHADOW_FRACTION
        val margin = (outerSide - iconSize) / 2f
        val d = resources.displayMetrics.density
        for (index in apps.indices) {
            val entry = apps[index]
            if (dragActive && entry.key == dragEntryKey) continue
            val col = index % 4
            val row = index / 4
            if (row >= 4) break
            iconRectInCell(col, row, rectF)
            val cx = rectF.centerX()
            val cy = rectF.centerY()
            val scale = if (entry.key == pressedKey) pressSpring.value else 1f
            val scaled = scale != 1f
            if (scaled) {
                canvas.save()
                canvas.scale(scale, scale, cx, cy)
            }
            val icon = icons.iconFor(entry)
            outerRectF.set(rectF.left - margin, rectF.top - margin, rectF.right + margin, rectF.bottom + margin)
            canvas.drawBitmap(icon.withShadow, null, outerRectF, iconPaint)
            if (scaled) canvas.restore()

            if (labelsEnabled) {
                val label = labelCache.getOrPut(entry.key) {
                    TextUtils.ellipsize(entry.label, labelPaint, cellW - 10f * d, TextUtils.TruncateAt.END)
                }
                if (label.isNotEmpty()) {
                    val baseline = rectF.bottom + labelGap - labelPaint.fontMetrics.ascent
                    canvas.drawText(label, 0, label.length, cx, baseline, labelPaint)
                }
            }
        }
    }

    private fun drawDock(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val radius = (dockBottom - dockTop) / 2f
        pillRect.set(dockLeft, dockTop, dockRight, dockBottom)
        // Soft shadow under the glass pill.
        dockShadowPaint.color = if (lightWallpaper) 0x1F0A1420 else 0x40000000
        rectF.set(pillRect.left, pillRect.top + 3f * d, pillRect.right, pillRect.bottom + 3f * d)
        canvas.drawRoundRect(rectF, radius, radius, dockShadowPaint)
        dockFillPaint.color = if (lightWallpaper) 0x5EFFFFFF else 0x26FFFFFF
        canvas.drawRoundRect(pillRect, radius, radius, dockFillPaint)
        dockStrokePaint.strokeWidth = 1f * d
        dockStrokePaint.color = if (lightWallpaper) 0x80FFFFFF.toInt() else 0x38FFFFFF
        canvas.drawRoundRect(pillRect, radius, radius, dockStrokePaint)

        val icons = iconCache ?: return
        val outerSide = dockIconSize / IconArt.ICON_IN_SHADOW_FRACTION
        val margin = (outerSide - dockIconSize) / 2f
        for (i in dockApps.indices) {
            val entry = dockApps[i]
            if (dragActive && entry.key == dragEntryKey) continue
            val ccx = dockSlotCenterX(i)
            val ccy = (dockTop + dockBottom) / 2f
            val scale = if (entry.key == pressedKey) pressSpring.value else 1f
            val scaled = scale != 1f
            if (scaled) {
                canvas.save()
                canvas.scale(scale, scale, ccx, ccy)
            }
            val half = dockIconSize / 2f
            outerRectF.set(ccx - half - margin, ccy - half - margin, ccx + half + margin, ccy + half + margin)
            canvas.drawBitmap(icons.iconFor(entry).withShadow, null, outerRectF, iconPaint)
            if (scaled) canvas.restore()
        }
    }

    private fun drawSearchPill(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val radius = searchRect.height() / 2f
        canvas.save()
        canvas.translate(0f, 3f * d)
        cardShadowPaint.color = if (lightWallpaper) 0x140A1420 else 0x38000000
        canvas.drawRoundRect(searchRect, radius, radius, cardShadowPaint)
        canvas.restore()
        cardFillPaint.color = 0x66FFFFFF
        canvas.drawRoundRect(searchRect, radius, radius, cardFillPaint)
        cardStrokePaint.strokeWidth = 1f * d
        cardStrokePaint.color = 0x80FFFFFF.toInt()
        canvas.drawRoundRect(searchRect, radius, radius, cardStrokePaint)

        val cx = searchRect.left + 23f * d
        val cy = searchRect.centerY()
        val r = 6f * d
        searchGlyphPaint.strokeWidth = 1.8f * d
        searchGlyphPaint.color = 0x99111A24.toInt()
        canvas.drawCircle(cx, cy, r, searchGlyphPaint)
        canvas.drawLine(cx + r * 0.70f, cy + r * 0.70f, cx + r * 1.55f, cy + r * 1.55f, searchGlyphPaint)

        searchTextPaint.color = 0x99111A24.toInt()
        val baseline = cy - (searchTextPaint.descent() + searchTextPaint.ascent()) / 2f
        canvas.drawText(
            context.getString(com.bacon.launcher.R.string.drawer_search_hint),
            cx + 17f * d,
            baseline,
            searchTextPaint,
        )
    }

    private fun drawPageIndicator(canvas: Canvas) {
        val count = pages.size
        if (count <= 1 || width <= 0) return
        val d = resources.displayMetrics.density
        val f = (pageOffsetPx / width.toFloat()).coerceIn(0f, (count - 1).toFloat())
        val color = if (lightWallpaper) 0xFF0E1924.toInt() else 0xFFFFFFFF.toInt()
        val centerX = width / 2f
        val spacing = 15f * d
        val startX = centerX - spacing * (count - 1) / 2f
        for (i in 0 until count) {
            val proximity = (1f - abs(f - i)).coerceIn(0f, 1f)
            val wDot = lerp(6f * d, 20f * d, proximity)
            val hDot = 6f * d
            val x = startX + i * spacing
            dotPaint.color = withAlpha(color, 0.38f + 0.60f * proximity)
            rectF.set(x - wDot / 2f, indicatorY - hDot / 2f, x + wDot / 2f, indicatorY + hDot / 2f)
            canvas.drawRoundRect(rectF, hDot / 2f, hDot / 2f, dotPaint)
        }
    }

    // ---------------------------------------------------------------------
    // Touch handling
    // ---------------------------------------------------------------------

    private var mode = MODE_NONE
    private var activePointer = -1
    private var downX = 0f
    private var downY = 0f
    private var pressedEntry: AppEntry? = null
    private var pressedInDock = false
    private var pressedKey: String? = null
    private var pressedSlot = -1
    private var pressedPage = 0
    private var pressedIndex = -1
    private var longPressFired = false
    private var dragStartOffset = 0f
    private var drawerProgress = 0f
    private var velocityTracker: VelocityTracker? = null

    // Long-press-to-drag editing: move = rearrange, release without moving = menu.
    private var dragArmed = false
    private var dragActive = false
    private var dragEntryKey: String? = null
    private var dragFromDock = false
    private var dragX = 0f
    private var dragY = 0f
    private var dropDock = false
    private var dropIndex = -1

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressRunnable = Runnable {
        if (mode == MODE_PRESS && pressedEntry != null && !longPressFired) {
            longPressFired = true
            // Arm a drag; if the finger never moves the menu opens on release instead.
            dragArmed = true
            dragEntryKey = pressedEntry?.key
            dragFromDock = pressedInDock
            dragX = downX
            dragY = downY
            pressedKey = null
            pressSpring.target = 1f
            ensureFrameLoop()
            invalidate()
            listener?.onHaptic(Motion.HAPTIC_LONG)
        } else if (mode == MODE_EMPTY && !longPressFired) {
            longPressFired = true
            listener?.onHaptic(Motion.HAPTIC_LONG)
            listener?.onLongPressEmpty(downX, downY)
        }
    }

    private fun iconAnchorRect(entry: AppEntry): RectF {
        val d = resources.displayMetrics.density
        if (pressedInDock) {
            for (i in dockApps.indices) {
                if (dockApps[i].key == entry.key) {
                    val r = dockIconRect(i, RectF())
                    r.inset(-10f * d, -10f * d)
                    return r
                }
            }
        }
        if (pressedPage in pages.indices) {
            val list = pages[pressedPage]
            for (i in list.indices) {
                if (list[i].key == entry.key) {
                    val col = i % 4
                    val row = i / 4
                    val r = RectF(cellLeft(col), cellTop(row), cellLeft(col) + cellW, cellTop(row) + cellH)
                    // Anchor around the icon plus label, comfortable for a popup menu.
                    r.inset(4f * d, 0f)
                    return r
                }
            }
        }
        return RectF(entry.key.hashCode().toFloat(), 0f, 0f, 0f)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (width <= 0 || height <= 0) return false
        ensureMetrics()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (velocityTracker == null) velocityTracker = VelocityTracker.obtain() else velocityTracker?.clear()
                velocityTracker?.addMovement(event)
                activePointer = event.getPointerId(event.actionIndex)
                downX = event.x
                downY = event.y
                longPressFired = false
                drawerProgress = 0f
                removeLongPress()
                val hit = findHit(event.x, event.y)
                if (hit != null) {
                    mode = MODE_PRESS
                    pressedEntry = hit.entry
                    pressedInDock = hit.inDock
                    pressedSlot = hit.slot
                    pressedKey = hit.entry.key
                    pressedPage = currentPageIndex()
                    pressedIndex = pressedIndexFor(hit.entry, pressedInDock)
                    pressSpring.target = 0.88f
                    ensureFrameLoop()
                    postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                } else if (searchRect.contains(event.x, event.y)) {
                    mode = MODE_SEARCH
                    pressedEntry = null
                    pressedKey = null
                } else {
                    mode = MODE_EMPTY
                    pressedEntry = null
                    pressedKey = null
                    postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val x = event.x
                val y = event.y
                when (mode) {
                    MODE_PRESS, MODE_EMPTY, MODE_SEARCH -> {
                        if (longPressFired) {
                            if (dragArmed) {
                                if (!dragActive &&
                                    hypot((x - downX).toDouble(), (y - downY).toDouble()) > touchSlop * 0.6
                                ) {
                                    dragActive = true
                                    pressedKey = null
                                    ensureFrameLoop()
                                }
                                if (dragActive) {
                                    dragX = x
                                    dragY = y
                                    computeDropTarget(x, y)
                                    invalidate()
                                }
                            }
                            return true
                        }
                        val dx = x - downX
                        val dy = y - downY
                        if (hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                            removeLongPress()
                            if (mode == MODE_PRESS) {
                                pressedKey = null
                                pressSpring.target = 1f
                                ensureFrameLoop()
                            }
                            if (abs(dy) > abs(dx) && dy < 0f) {
                                mode = MODE_DRAWER
                                drawerProgress = 0f
                                updateDrawerDrag(y)
                            } else if (abs(dx) >= abs(dy) && pages.size > 1) {
                                mode = MODE_PAGES
                                beginPageDrag()
                                updatePageDrag(x)
                            } else {
                                mode = MODE_IGNORE
                            }
                            invalidate()
                        }
                    }
                    MODE_PAGES -> updatePageDrag(x)
                    MODE_DRAWER -> updateDrawerDrag(y)
                    else -> Unit
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000)
                val vx = velocityTracker?.xVelocity ?: 0f
                val vy = velocityTracker?.yVelocity ?: 0f
                when (mode) {
                    MODE_PRESS -> {
                        val entry = pressedEntry
                        when {
                            dragActive && entry != null -> {
                                val toDock = dropDock
                                val toIndex = dropIndex.coerceAtLeast(0)
                                val fromDock = dragFromDock
                                clearDrag()
                                listener?.onHaptic(Motion.HAPTIC_TICK)
                                listener?.onReorder(entry, fromDock, toDock, toIndex)
                            }
                            dragArmed && entry != null -> {
                                val inDock = dragFromDock
                                val anchor = iconAnchorRect(entry)
                                clearDrag()
                                listener?.onLongPressIcon(entry, inDock, anchor)
                            }
                            !longPressFired && entry != null -> {
                                // Use the crisp icon bounds, not the popup anchor.
                                val launchRect = exactIconRect(entry)
                                pressedKey = null
                                pressSpring.target = 1f
                                ensureFrameLoop()
                                listener?.onHaptic(Motion.HAPTIC_KEY)
                                listener?.onLaunchApp(entry, launchRect)
                            }
                            else -> {
                                clearDrag()
                                pressedKey = null
                                pressSpring.target = 1f
                                ensureFrameLoop()
                            }
                        }
                    }
                    MODE_PAGES -> {
                        val maxOffset = (pages.size - 1) * width.toFloat()
                        val offsetVelocity = -vx
                        val predicted = (pageOffsetPx + offsetVelocity * 0.17f).coerceIn(0f, maxOffset)
                        val targetPage = (predicted / width.toFloat()).roundToInt().coerceIn(0, pages.size - 1)
                        snapToPage(targetPage, offsetVelocity)
                    }
                    MODE_DRAWER -> listener?.onDrawerRelease(vy)
                    MODE_SEARCH -> listener?.onSearchRequested()
                    else -> Unit
                }
                finishGesture()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (mode == MODE_PAGES) {
                    snapToPage(currentPageIndex(), 0f)
                } else if (mode == MODE_DRAWER) {
                    listener?.onDrawerRelease(0f)
                }
                clearDrag()
                finishGesture()
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // A second finger cancels the in-flight gesture cleanly.
                if (mode == MODE_PAGES) snapToPage(currentPageIndex(), 0f)
                if (mode == MODE_DRAWER) listener?.onDrawerRelease(0f)
                finishGesture()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun finishGesture() {
        removeLongPress()
        clearDrag()
        pressedKey = null
        pressedEntry = null
        pressedSlot = -1
        longPressFired = false
        mode = MODE_NONE
        activePointer = -1
        velocityTracker?.recycle()
        velocityTracker = null
        pressSpring.target = 1f
        ensureFrameLoop()
        invalidate()
    }

    private fun removeLongPress() {
        removeCallbacks(longPressRunnable)
    }

    private fun clearDrag() {
        dragArmed = false
        dragActive = false
        dragEntryKey = null
        dragFromDock = false
        dropDock = false
        dropIndex = -1
    }

    /** Maps the finger position to an insertion slot in the dock or on the current page. */
    private fun computeDropTarget(x: Float, y: Float) {
        if (y >= dockTop - 10f) {
            dropDock = true
            val sw = dockSlotWidth().coerceAtLeast(1f)
            val raw = (x - dockLeft - dockPadH) / sw - dockStartSlot()
            dropIndex = raw.roundToInt().coerceIn(0, dockApps.size)
        } else {
            dropDock = false
            val page = currentPageIndex()
            val count = pages.getOrNull(page)?.size ?: 0
            val col = ((x - gridLeft) / cellW).toInt().coerceIn(0, 3)
            val row = ((y - gridTop) / cellH).toInt().coerceIn(0, 3)
            dropIndex = (row * 4 + col).coerceIn(0, count)
        }
    }

    private fun drawDragOverlay(canvas: Canvas) {
        if (!dragActive) return
        val key = dragEntryKey ?: return
        val entry = entriesByKey[key] ?: return
        val icons = iconCache ?: return

        // Soft highlight on the slot the icon will land in.
        dropPaint.style = Paint.Style.FILL
        dropPaint.color = 0x2E4C8DFF
        if (dropDock) {
            val sw = dockSlotWidth()
            val slot = (dropIndex.coerceIn(0, (dockApps.size - 1).coerceAtLeast(0)) + dockStartSlot()).coerceIn(0f, 4f)
            val cx = dockLeft + dockPadH + (slot + 0.5f) * sw
            val cy = (dockTop + dockBottom) / 2f
            canvas.drawCircle(cx, cy, dockIconSize * 0.72f, dropPaint)
        } else {
            val page = pages.getOrNull(currentPageIndex())
            val count = page?.size ?: 0
            if (count > 0) {
                val idx = dropIndex.coerceIn(0, count - 1)
                iconRectInCell(idx % 4, idx / 4, rectF)
                canvas.drawCircle(rectF.centerX(), rectF.centerY(), iconSize * 0.78f, dropPaint)
            }
        }

        // The lifted icon follows the finger.
        val icon = icons.iconFor(entry)
        val size = iconSize * 1.04f
        val outer = size / IconArt.ICON_IN_SHADOW_FRACTION
        val margin = (outer - size) / 2f
        outerRectF.set(
            dragX - size / 2f - margin,
            dragY - size / 2f - margin,
            dragX + size / 2f + margin,
            dragY + size / 2f + margin,
        )
        canvas.drawBitmap(icon.withShadow, null, outerRectF, iconPaint)
    }

    private data class Hit(val entry: AppEntry, val inDock: Boolean, val slot: Int)

    private fun findHit(x: Float, y: Float): Hit? {
        // Dock slots first (they sit above the page grid).
        for (i in dockApps.indices) {
            dockSlotRect(i, rectF)
            // Forgiving hit area: top = dockTop - 8dp, bottom = dockBottom + 8dp.
            val pad = 8f * resources.displayMetrics.density
            if (x >= rectF.left && x <= rectF.right && y >= rectF.top - pad && y <= rectF.bottom + pad) {
                return Hit(dockApps[i], inDock = true, slot = i)
            }
        }
        val page = currentPageIndex()
        val list = pages.getOrNull(page) ?: return null
        if (y < gridTop - 4f || y > gridTop + cellH * 4f + 4f) return null
        val col = ((x - gridLeft) / cellW).toInt()
        val row = ((y - gridTop) / cellH).toInt()
        if (col !in 0..3 || row !in 0..3) return null
        val index = row * 4 + col
        if (index >= list.size) return null
        return Hit(list[index], inDock = false, slot = -1)
    }

    private fun pressedIndexFor(entry: AppEntry, inDock: Boolean): Int {
        if (inDock) return dockApps.indexOfFirst { it.key == entry.key }
        val list = pages.getOrNull(currentPageIndex()) ?: return -1
        return list.indexOfFirst { it.key == entry.key }
    }

    private fun exactIconRect(entry: AppEntry): RectF {
        if (pressedInDock) {
            val slot = dockApps.indexOfFirst { it.key == entry.key }
            if (slot >= 0) return dockIconRect(slot, RectF())
        }
        val page = currentPageIndex()
        val list = pages.getOrNull(page) ?: return RectF()
        val i = list.indexOfFirst { it.key == entry.key }
        if (i < 0) return RectF()
        return iconRectInCell(i % 4, i / 4, RectF())
    }

    private fun beginPageDrag() {
        snapOriginPage = currentPageIndex()
        pageSpring.value = pageOffsetPx
        pageSpring.target = pageOffsetPx
        pageSpring.velocity = 0f
        dragStartOffset = pageOffsetPx
    }

    private fun updatePageDrag(x: Float) {
        val raw = dragStartOffset - (x - downX)
        pageOffsetPx = clampPageOffsetDuringDrag(raw)
        dispatchParallax()
        invalidate()
    }

    private fun snapToPage(page: Int, offsetVelocity: Float) {
        val targetPx = page.coerceIn(0, pages.size - 1) * width.toFloat()
        snapOriginPage = currentPageIndex()
        pageSpring.value = pageOffsetPx
        pageSpring.target = targetPx
        pageSpring.velocity = offsetVelocity
        ensureFrameLoop()
    }

    private fun updateDrawerDrag(y: Float) {
        val raw = (-(y - downY) - touchSlop * 0.5f) / (height.toFloat() * 0.52f)
        drawerProgress = raw.coerceIn(0f, 1f)
        listener?.onDrawerDrag(drawerProgress)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private companion object {
        const val MODE_NONE = 0
        const val MODE_PRESS = 1
        const val MODE_EMPTY = 2
        const val MODE_PAGES = 3
        const val MODE_DRAWER = 4
        const val MODE_IGNORE = 5
        const val MODE_SEARCH = 6
    }
}
