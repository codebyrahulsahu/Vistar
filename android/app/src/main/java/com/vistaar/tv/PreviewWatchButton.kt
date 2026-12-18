package com.vistaar.tv

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * One canonical preview Watch pill shared by Jio TV, Free TV, HD and custom
 * Free TV playlist previews. Keep visual changes here rather than per tab.
 */
internal fun previewWatchButton(context: Context, onWatch: () -> Unit): LinearLayout {
    val density = context.resources.displayMetrics.density
    fun dp(value: Int) = (value * density).toInt()
    val pillBackground = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(18).toFloat()
        setColor(0xAA090C14.toInt())
        setStroke(dp(1), 0x55FFFFFF)
    }
    val mask = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(18).toFloat()
        setColor(Color.WHITE)
    }
    return LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(28), 0, dp(28), 0)
        background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), pillBackground, mask)
        elevation = dp(4).toFloat()
        isClickable = true
        isFocusable = true
        contentDescription = "Watch"
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_play)
            setColorFilter(Color.WHITE)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        addView(TextView(context).apply {
            text = "Watch"
            setTextColor(Color.WHITE)
            textSize = 22f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            includeFontPadding = true
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) })
        setOnClickListener { onWatch() }
    }
}
