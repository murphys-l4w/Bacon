package com.bacon.launcher.ui

import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

/** Small One UI style rounded popup menu used for icon and wallpaper long-press actions. */
object MenuPopup {
    data class Item(val label: String, val action: () -> Unit)

    fun show(
        root: View,
        colors: AppColors,
        items: List<Item>,
        anchor: RectF,
        topInset: Int,
        bottomInset: Int,
        preferBelow: Boolean = true,
    ) {
        if (items.isEmpty()) return
        val context = root.context
        val widthPx = context.dp(236)
        val margin = context.dp(8)
        val gap = context.dp(6)
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(6), context.dp(6), context.dp(6), context.dp(6))
            background = roundedDrawable(colors.surface, context.dp(22).toFloat(), context.dp(1) / 2, colors.separator)
        }
        val popup = PopupWindow(
            content,
            widthPx,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            true,
        ).apply {
            isOutsideTouchable = true
            isFocusable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = context.dp(12).toFloat()
            isClippingEnabled = true
        }
        for (item in items) {
            val row = TextView(context).apply {
                text = item.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = context.sansMedium()
                setTextColor(colors.textPrimary)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(context.dp(16), context.dp(13), context.dp(16), context.dp(13))
                background = rippleRounded(Color.TRANSPARENT, colors.ripple, context.dp(16).toFloat())
                isClickable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            row.setOnClickListener {
                popup.dismiss()
                item.action()
            }
            content.addView(row)
        }
        val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        content.measure(widthSpec, heightSpec)
        val popupH = content.measuredHeight
        val popupW = content.measuredWidth

        val screenW = root.width
        val screenH = root.height
        val topLimit = topInset + margin
        val bottomLimit = screenH - bottomInset - margin
        var px = (anchor.centerX() - popupW / 2f).toInt()
        px = px.coerceIn(margin, (screenW - popupW - margin).coerceAtLeast(margin))
        var py: Int
        val below = (anchor.bottom + gap).toInt()
        val above = (anchor.top - gap - popupH).toInt()
        if (preferBelow) {
            py = if (below + popupH <= bottomLimit) below else above
        } else {
            py = if (above >= topLimit) above else below
        }
        py = py.coerceIn(topLimit, (bottomLimit - popupH).coerceAtLeast(topLimit))
        popup.showAtLocation(root, Gravity.TOP or Gravity.START, px, py)
    }
}
