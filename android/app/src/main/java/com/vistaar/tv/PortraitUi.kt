package com.vistaar.tv

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

internal val Context.portraitMode get() = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
internal fun Context.mobileDp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
internal fun Context.mobileText(value: String, size: Int, color: Int = N.TEXT, bold: Boolean = false) = TextView(this).apply {
    text = value; textSize = size.toFloat(); setTextColor(color)
    if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
}
internal fun Context.mobileBadge() = mobileText("LIVE", 10, Color.WHITE, true).apply {
    gravity = Gravity.CENTER; setPadding(mobileDp(6), mobileDp(3), mobileDp(6), mobileDp(3)); background = rr(N.LIVE, mobileDp(4))
}
internal fun Context.mobileBrand() = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL; setPadding(mobileDp(14), 0, mobileDp(10), 0)
    addView(BrandMark(context), LinearLayout.LayoutParams(mobileDp(28), mobileDp(28)))
    addView(mobileText("Vistaar", 20, bold = true), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = mobileDp(9) })
}
internal fun Activity.mobileNav(current: Class<*>, refresh: (() -> Unit)? = null) = splitTvNav(current, refresh)
