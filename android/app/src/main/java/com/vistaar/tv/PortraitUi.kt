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
internal fun Activity.mobileNav(current: Class<*>, refresh: (() -> Unit)? = null) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
    val brand = mobileBrand()
    fun action(res: Int, desc: String, run: () -> Unit) = icon(res, 20, N.TEXT2).apply {
        val pad = mobileDp(11); setPadding(pad, pad, pad, pad); contentDescription = desc; setOnClickListener { run() }
    }
    if (refresh != null) brand.addView(action(R.drawable.ic_refresh, "Refresh channels", refresh), LinearLayout.LayoutParams(mobileDp(44), mobileDp(44)))
    brand.addView(action(R.drawable.ic_settings, "Settings") { goTo(SettingsActivity::class.java) }, LinearLayout.LayoutParams(mobileDp(44), mobileDp(44)))
    addView(brand, LinearLayout.LayoutParams(-1, mobileDp(54)))
    addView(HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        val row = LinearLayout(context).apply { setPadding(mobileDp(10), 0, mobileDp(10), mobileDp(5)) }
        var selected: android.view.View? = null
        val tabs = listOf("Search" to SearchActivity::class.java) + navTabs() + listOf("YouTube" to YouTubeActivity::class.java)
        for ((name, target) in tabs) row.addView(mobileText(name, 14, if (target == current) N.TEXT else N.TEXT2, target == current).apply {
            gravity = Gravity.CENTER; isSelected = target == current; setPadding(mobileDp(12), 0, mobileDp(12), 0)
            background = rr(if (isSelected) N.SEL else N.SURFACE2, mobileDp(14)); isFocusable = true
            if (isSelected) selected = this
            setOnClickListener { if (target != current) { if (target == YouTubeActivity::class.java) startActivity(android.content.Intent(this@mobileNav, target)) else goTo(target) } }
        }, LinearLayout.LayoutParams(-2, mobileDp(42)).apply { marginEnd = mobileDp(5) })
        addView(row); post { selected?.let { scrollTo((it.left - width / 3).coerceAtLeast(0), 0) } }
    }, LinearLayout.LayoutParams(-1, -2))
}
