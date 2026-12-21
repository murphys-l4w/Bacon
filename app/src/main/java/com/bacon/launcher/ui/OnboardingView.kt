package com.bacon.launcher.ui

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.bacon.launcher.R

/**
 * First-run bottom sheet asking to become the default Home app. Hand-built with
 * standard widgets so Bacon stays free of AppCompat/Material dependencies.
 */
class OnboardingView(context: Context) : FrameLayout(context) {
    interface Listener {
        fun onSetDefault()
        fun onDismiss()
    }

    var listener: Listener? = null
    private val card: LinearLayout
    private val primaryButton: TextView
    private val secondaryButton: TextView
    private var colors: AppColors = Palette.appColors(false)
    private var bottomInset = 0
    private val titleView: TextView
    private val descriptionView: TextView
    private val bodyView: LinearLayout

    init {
        visibility = View.GONE
        isClickable = true
        setBackgroundColor(0x99060A12.toInt())
        clipChildren = false
        setOnClickListener {
            listener?.onDismiss()
            hide()
        }

        card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            isClickable = true
            setOnClickListener { }
            clipToOutline = true
        }
        addView(card)

        // Drag handle
        val handle = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(context.dp(38), context.dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = context.dp(10)
            }
            background = ovalDrawable(0x33000000)
        }
        card.addView(handle)

        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            setPadding(context.dp(24), context.dp(16), context.dp(24), context.dp(4))
        }
        card.addView(body)

        // Brand tile
        val logo = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(context.dp(64), context.dp(64)).apply {
                bottomMargin = context.dp(16)
            }
            setImageResource(R.drawable.ic_launcher_foreground)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(context.dp(11), context.dp(11), context.dp(11), context.dp(11))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF58E0C5.toInt(), 0xFF3AA9EC.toInt(), 0xFF3157E8.toInt()),
            ).apply { cornerRadius = context.dp(18).toFloat() }
        }
        body.addView(logo)

        val title = TextView(context).apply {
            text = context.getString(R.string.onboarding_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 25f)
            typeface = context.sansMedium()
            setLineSpacing(0f, 1.05f)
        }
        body.addView(title)

        val description = TextView(context).apply {
            text = context.getString(R.string.onboarding_body)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = context.sans()
            setLineSpacing(context.dp(2).toFloat(), 1.15f)
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = context.dp(8)
            }
        }
        body.addView(description)

        val points = listOf(R.string.onboarding_point_1, R.string.onboarding_point_2, R.string.onboarding_point_3)
        for (res in points) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = context.dp(9)
                }
            }
            val dot = TextView(context).apply {
                text = "●"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 7f)
                setPadding(0, context.dp(5), context.dp(10), 0)
                setTextColor(Palette.ACCENT)
            }
            row.addView(dot)
            val point = TextView(context).apply {
                text = context.getString(res)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = context.sans()
                layoutParams = LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(point)
            body.addView(row)
        }

        val buttonWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            setPadding(context.dp(20), context.dp(16), context.dp(20), context.dp(12))
        }
        card.addView(buttonWrap)

        primaryButton = TextView(context).apply {
            text = context.getString(R.string.onboarding_primary)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = context.sansMedium()
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, context.dp(52))
            isClickable = true
            isFocusable = true
            setOnClickListener { listener?.onSetDefault() }
        }
        buttonWrap.addView(primaryButton)

        secondaryButton = TextView(context).apply {
            text = context.getString(R.string.onboarding_later)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = context.sansMedium()
            layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, context.dp(46)).apply {
                topMargin = context.dp(6)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                listener?.onDismiss()
                hide()
            }
        }
        buttonWrap.addView(secondaryButton)

        // Keep references that need theme updates.
        this.titleView = title
        this.descriptionView = description
        this.bodyView = body
        applyColors(Palette.appColors(Palette.systemDark(context)))
        applyBottomPadding()
    }

    fun setBottomInset(bottom: Int) {
        if (bottom == bottomInset) return
        bottomInset = bottom
        applyBottomPadding()
    }

    private fun applyBottomPadding() {
        card.setPadding(0, 0, 0, context.dp(12) + bottomInset)
    }

    fun applyColors(colors: AppColors) {
        this.colors = colors
        card.background = topRoundedDrawable(colors.surface, context.dp(30).toFloat())
        titleView.setTextColor(colors.textPrimary)
        descriptionView.setTextColor(colors.textSecondary)
        for (i in 0 until bodyView.childCount) {
            val child = bodyView.getChildAt(i)
            if (child is LinearLayout) {
                for (j in 0 until child.childCount) {
                    val c = child.getChildAt(j)
                    if (c is TextView) {
                        if (j == 0) c.setTextColor(colors.accent) else c.setTextColor(colors.textPrimary)
                    }
                }
            }
        }
        primaryButton.background = rippleRounded(colors.accent, colors.ripple, context.dp(26).toFloat())
        primaryButton.setTextColor(colors.onAccent)
        secondaryButton.background = rippleRounded(Color.TRANSPARENT, colors.ripple, context.dp(23).toFloat())
        secondaryButton.setTextColor(colors.textSecondary)
    }

    fun show(listener: Listener, colors: AppColors) {
        this.listener = listener
        applyColors(colors)
        applyBottomPadding()
        visibility = View.VISIBLE
        card.animate().cancel()
        card.translationY = context.dp(160).toFloat()
        card.alpha = 0f
        card.post {
            card.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(400)
                .setInterpolator(DecelerateInterpolator(1.7f))
                .start()
        }
    }

    fun hide() {
        if (visibility != View.VISIBLE) return
        card.animate().cancel()
        card.animate()
            .translationY(card.height.toFloat().coerceAtLeast(context.dp(120).toFloat()))
            .alpha(0f)
            .setDuration(240)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                visibility = View.GONE
                listener = null
            }
            .start()
    }
}
