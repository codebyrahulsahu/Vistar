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
/** Minimal portrait top bar: brand at left, Search (magnifying glass only) at right. */
internal fun Activity.mobileTopBar(refresh: (() -> Unit)? = null) = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    setPadding(mobileDp(14), mobileDp(6), mobileDp(12), mobileDp(6))
    setBackgroundColor(0xFF0F0F0F.toInt())
    addView(BrandMark(this@mobileTopBar), LinearLayout.LayoutParams(mobileDp(28), mobileDp(28)))
    addView(mobileText("Vistaar", 19, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = mobileDp(9) })
    if (refresh != null) addView(icon(R.drawable.ic_refresh, 21, N.TEXT2).apply {
        contentDescription = "Refresh channels"; setPadding(mobileDp(10), mobileDp(10), mobileDp(10), mobileDp(10))
        setOnClickListener { refresh() }
    }, LinearLayout.LayoutParams(mobileDp(42), mobileDp(42)))
    addView(icon(R.drawable.ic_search, 22, N.TEXT).apply {
        contentDescription = "Search"; background = rr(N.SURFACE2, mobileDp(22))
        setPadding(mobileDp(10), mobileDp(10), mobileDp(10), mobileDp(10))
        setOnClickListener { goTo(SearchActivity::class.java) }
    }, LinearLayout.LayoutParams(mobileDp(42), mobileDp(42)).apply { marginStart = mobileDp(6) })
}

/** Fixed bottom-only navigation. Search remains in the top bar; no microphone control is added. */
internal fun Activity.mobileNav(current: Class<*>, refresh: (() -> Unit)? = null) = LinearLayout(this).apply {
    setBackgroundColor(0xFF0F0F0F.toInt())
    background = android.graphics.drawable.GradientDrawable().apply {
        setColor(0xFF0F0F0F.toInt()); setStroke(mobileDp(1), 0xFF292929.toInt())
    }
    val scroll = HorizontalScrollView(this@mobileNav).apply {
        isHorizontalScrollBarEnabled = false; overScrollMode = android.view.View.OVER_SCROLL_NEVER
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(mobileDp(6), mobileDp(5), mobileDp(6), mobileDp(5))
        }
        val tabs = navTabs() + listOf("YouTube" to YouTubeActivity::class.java, "Settings" to SettingsActivity::class.java)
        fun navItem(label: String, target: Class<*>, res: Int) = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            val selected = target == current
            val tint = if (selected) N.ACCENT else N.TEXT2
            addView(icon(res, 20, tint), LinearLayout.LayoutParams(mobileDp(22), mobileDp(22)))
            addView(mobileText(label, 10, tint, selected).apply {
                gravity = Gravity.CENTER; maxLines = 1
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = mobileDp(3) })
            isFocusable = true; isClickable = true; contentDescription = label
            setPadding(mobileDp(8), mobileDp(3), mobileDp(8), mobileDp(3))
            setOnClickListener {
                if (target != current) {
                    if (target == YouTubeActivity::class.java) startActivity(android.content.Intent(this@mobileNav, target))
                    else goTo(target)
                }
            }
        }
        val iconFor: (String) -> Int = { name -> when (name) {
            "Home" -> R.drawable.ic_channels
            "Jio TV" -> R.drawable.ic_live
            "Free TV" -> R.drawable.ic_channels
            "HD" -> R.drawable.ic_quality
            "Guide" -> R.drawable.ic_guide
            "Favourites" -> R.drawable.ic_star
            "YouTube" -> R.drawable.ic_play
            else -> R.drawable.ic_settings
        } }
        tabs.forEach { (name, target) ->
            row.addView(navItem(name, target, iconFor(name)), LinearLayout.LayoutParams(mobileDp(62), mobileDp(52)))
        }
        if (refresh != null) row.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(icon(R.drawable.ic_refresh, 20, N.TEXT2))
            contentDescription = "Refresh channels"; isFocusable = true; setOnClickListener { refresh() }
        }, LinearLayout.LayoutParams(mobileDp(48), mobileDp(52)))
        addView(row)
    }
    addView(scroll, LinearLayout.LayoutParams(-1, mobileDp(60)))
}
