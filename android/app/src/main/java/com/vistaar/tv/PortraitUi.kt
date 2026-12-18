package com.vistaar.tv

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

@Suppress("DEPRECATION")
private fun View.startLegacyDrag(clip: android.content.ClipData, shadow: View.DragShadowBuilder) {
    startDrag(clip, shadow, this, 0)
}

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
    setBackgroundColor(N.BG)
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
/** Floating capsule navigation for phones. Keeps the user's locally saved drag order. */
internal fun Activity.mobileNav(current: Class<*>, refresh: (() -> Unit)? = null) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
    setBackgroundColor(Color.TRANSPARENT)
    setPadding(mobileDp(12), mobileDp(5), mobileDp(12), mobileDp(10))

    val capsule = LinearLayout(this@mobileNav).apply {
        gravity = Gravity.CENTER
        background = rr(0xE6151C2C.toInt(), mobileDp(28), N.HAIR, mobileDp(1))
        setPadding(mobileDp(6), mobileDp(5), mobileDp(6), mobileDp(5))
        elevation = mobileDp(8).toFloat()
    }
    val scroll = HorizontalScrollView(this@mobileNav).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        clipToPadding = false
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(mobileDp(2), 0, mobileDp(2), 0)
        }
        val tabs = Order.arrange(navTabs().filter { it.first != "YouTube" } + listOf("Settings" to SettingsActivity::class.java), "mobile-nav") { it.first }
        fun navItem(label: String, target: Class<*>, res: Int) = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val selected = target == current
            val tint = if (selected) Color.WHITE else N.TEXT2
            if (selected) background = rr(0xFF244A82.toInt(), mobileDp(19), N.CYAN, mobileDp(1))
            addView(icon(res, 20, tint), LinearLayout.LayoutParams(mobileDp(22), mobileDp(22)))
            addView(mobileText(label, 10, tint, selected).apply {
                gravity = Gravity.CENTER
                maxLines = 1
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = mobileDp(2) })
            isFocusable = true
            isClickable = true
            contentDescription = label
            tag = label
            setOnLongClickListener {
                val clip = android.content.ClipData.newPlainText("nav-item", label)
                val shadow = View.DragShadowBuilder(this)
                if (android.os.Build.VERSION.SDK_INT >= 24) startDragAndDrop(clip, shadow, this, 0)
                else startLegacyDrag(clip, shadow)
                true
            }
            setPadding(mobileDp(9), mobileDp(5), mobileDp(9), mobileDp(5))
            setOnClickListener { if (target != current) goTo(target) }
        }
        val iconFor: (String) -> Int = { name -> when (name) {
            "Home" -> R.drawable.ic_channels
            "Jio TV" -> R.drawable.ic_live
            "Free TV" -> R.drawable.ic_channels
            "HD" -> R.drawable.ic_quality
            "Guide" -> R.drawable.ic_guide
            "Favourites" -> R.drawable.ic_star
            else -> R.drawable.ic_settings
        } }
        tabs.forEach { (name, target) ->
            row.addView(navItem(name, target, iconFor(name)), LinearLayout.LayoutParams(mobileDp(62), mobileDp(54)))
        }
        row.setOnDragListener { _, event ->
            when (event.action) {
                android.view.DragEvent.ACTION_DROP -> {
                    val source = event.localState as? View
                    if (source != null && source.parent === row && source.tag is String) {
                        val from = row.indexOfChild(source)
                        var to = row.childCount - 1
                        for (i in 0 until row.childCount) {
                            val child = row.getChildAt(i)
                            if (event.x < child.left + child.width / 2f) { to = i; break }
                        }
                        if (from >= 0 && to >= 0 && from != to) {
                            row.removeView(source)
                            row.addView(source, to.coerceAtMost(row.childCount))
                            Order.save("mobile-nav", (0 until row.childCount).mapNotNull { row.getChildAt(it).tag as? String })
                        }
                    }
                    true
                }
                android.view.DragEvent.ACTION_DRAG_STARTED, android.view.DragEvent.ACTION_DRAG_ENDED -> true
                else -> true
            }
        }
        if (refresh != null) row.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(icon(R.drawable.ic_refresh, 20, N.TEXT2))
            contentDescription = "Refresh channels"
            isFocusable = true
            setOnClickListener { refresh() }
        }, LinearLayout.LayoutParams(mobileDp(48), mobileDp(54)))
        addView(row)
    }
    capsule.addView(scroll, LinearLayout.LayoutParams(-1, -2))
    addView(capsule, LinearLayout.LayoutParams(-1, -2))
}
