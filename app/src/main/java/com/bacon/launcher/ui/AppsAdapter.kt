package com.bacon.launcher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.RectF
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.bacon.launcher.model.AppEntry
import com.bacon.launcher.model.IconCache

/** One app cell in the frosted drawer: squircle icon with shadow and a single-line label. */
@SuppressLint("ViewConstructor")
class AppTileView(context: Context) : LinearLayout(context) {
    val iconView: ImageView
    private val labelView: TextView
    private val downScale = DecelerateInterpolator(1.8f)
    private val upScale = OvershootInterpolator(1.9f)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(2), dp(7), dp(2), dp(7))
        isClickable = true
        isFocusable = true
        isLongClickable = true

        iconView = ImageView(context).apply {
            layoutParams = LayoutParams(dp(64), dp(64))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            setPadding(0, 0, 0, 0)
        }
        labelView = TextView(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(1)
            }
            gravity = Gravity.CENTER_HORIZONTAL
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            typeface = context.sansMedium()
        }
        addView(iconView)
        addView(labelView)
    }

    fun bind(entry: AppEntry, icon: Bitmap, colors: DrawerColors) {
        contentDescription = entry.label
        labelView.text = entry.label
        labelView.setTextColor(colors.textPrimary)
        iconView.setImageBitmap(icon)
    }

    fun bindIcon(icon: Bitmap) {
        iconView.setImageBitmap(icon)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                iconView.animate().cancel()
                iconView.animate()
                    .scaleX(0.86f).scaleY(0.86f)
                    .setDuration(70)
                    .setInterpolator(downScale)
                    .start()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                iconView.animate().cancel()
                iconView.animate()
                    .scaleX(1f).scaleY(1f)
                    .setDuration(190)
                    .setInterpolator(upScale)
                    .start()
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDetachedFromWindow() {
        iconView.animate().cancel()
        super.onDetachedFromWindow()
    }
}

/** RecyclerView adapter with DiffUtil updates for search-as-you-type. */
class AppsAdapter(
    private val icons: IconCache,
    private val listener: Listener,
) : RecyclerView.Adapter<AppsAdapter.Holder>() {

    interface Listener {
        fun onAppClick(entry: AppEntry, iconRectInWindow: RectF)
        fun onAppLongClick(entry: AppEntry, anchorInWindow: RectF)
    }

    private var items: List<AppEntry> = emptyList()
    private var colors: DrawerColors = Palette.drawerColors(false)

    val size: Int get() = items.size

    fun submit(newItems: List<AppEntry>) {
        val old = items
        if (old == newItems) return
        items = newItems
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = old.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                old[oldItemPosition].key == newItems[newItemPosition].key
            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                old[oldItemPosition] == newItems[newItemPosition]
        }, true)
        diff.dispatchUpdatesTo(this)
    }

    fun setColors(colors: DrawerColors) {
        if (this.colors != colors) {
            this.colors = colors
            if (items.isNotEmpty()) notifyItemRangeChanged(0, items.size)
        }
    }

    fun iconUpdated(key: String) {
        val index = items.indexOfFirst { it.key == key }
        if (index >= 0) notifyItemChanged(index, PAYLOAD_ICON)
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val tile = AppTileView(parent.context)
        tile.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        return Holder(tile)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        bind(holder, position, full = true)
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isNotEmpty() && payloads.contains(PAYLOAD_ICON)) {
            bind(holder, position, full = false)
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    private fun bind(holder: Holder, position: Int, full: Boolean) {
        val entry = items[position]
        val icon = icons.iconFor(entry).withShadow
        if (!full) {
            holder.tile.bindIcon(icon)
            return
        }
        holder.tile.bind(entry, icon, colors)
        holder.tile.setOnClickListener {
            listener.onAppClick(entry, iconRectInWindow(holder.tile.iconView))
        }
        holder.tile.setOnLongClickListener {
            listener.onAppLongClick(entry, tileRectInWindow(holder.tile))
            true
        }
    }

    private fun iconRectInWindow(iconView: ImageView): RectF {
        val loc = IntArray(2)
        iconView.getLocationInWindow(loc)
        // The bitmap has 10% shadow padding on each side; the visible squircle is the inner 80%.
        val side = iconView.width.toFloat()
        // 64dp view shows a 64dp bitmap scaled to fit, with shadow baked around the icon.
        // icon view is square; visible icon fraction = 176/220.
        val visual = side * IconArt.ICON_IN_SHADOW_FRACTION
        val inset = (side - visual) / 2f
        return RectF(loc[0] + inset, loc[1] + inset, loc[0] + inset + visual, loc[1] + inset + visual)
    }

    private fun tileRectInWindow(tile: View): RectF {
        val loc = IntArray(2)
        tile.getLocationInWindow(loc)
        return RectF(loc[0].toFloat(), loc[1].toFloat(), loc[0] + tile.width.toFloat(), loc[1] + tile.height.toFloat())
    }

    class Holder(val tile: AppTileView) : RecyclerView.ViewHolder(tile)

    private companion object {
        const val PAYLOAD_ICON = "icon"
    }
}
