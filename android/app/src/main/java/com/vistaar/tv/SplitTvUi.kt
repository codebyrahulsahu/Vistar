package com.vistaar.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Shared styling for the two portrait channel browsers only. */
private val splitActive = 0xFF008F94.toInt()

internal fun Activity.splitTvNav(current: Class<*>, refresh: (() -> Unit)? = null): View = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
    val header = mobileBrand()
    fun action(res: Int, label: String, run: () -> Unit) = ImageView(context).apply {
        setImageResource(res); setColorFilter(Color.WHITE); setPadding(mobileDp(10), mobileDp(10), mobileDp(10), mobileDp(10))
        contentDescription = label; setOnClickListener { run() }
    }
    header.addView(action(R.drawable.ic_search, "Search") { startActivity(Intent(this@splitTvNav, SearchActivity::class.java)) }, LinearLayout.LayoutParams(mobileDp(44), mobileDp(44)))
    if (refresh != null) header.addView(action(R.drawable.ic_refresh, "Refresh channels", refresh), LinearLayout.LayoutParams(mobileDp(44), mobileDp(44)))
    header.addView(action(R.drawable.ic_settings, "Settings") { startActivity(Intent(this@splitTvNav, SettingsActivity::class.java)) }, LinearLayout.LayoutParams(mobileDp(44), mobileDp(44)))
    addView(header, LinearLayout.LayoutParams(-1, mobileDp(54)))
    addView(HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        val scroller = this
        fun rebuild() {
            scroller.removeAllViews()
            val row = LinearLayout(context).apply { setPadding(mobileDp(10), 0, mobileDp(10), 0) }
            var selected: View? = null
            mobileTabs.forEach { tab ->
                val label = tab.label; val target = tab.target
                val active = target == current
                row.addView(mobileText(label, 12, if (active) Color.WHITE else N.TEXT2, true).apply {
                    gravity = Gravity.CENTER; setPadding(mobileDp(14), 0, mobileDp(14), 0); isFocusable = true
                    tag = target.name
                    background = rr(if (active) splitActive else N.SURFACE2, mobileDp(19), if (active) splitActive else N.HAIR, mobileDp(1))
                    if (active) selected = this
                    setOnClickListener { if (!active) switchMobileTab(current, target) }
                }, LinearLayout.LayoutParams(-2, mobileDp(38)).apply { marginEnd = mobileDp(6) })
            }
            enableTabReorder(row) { }
            scroller.addView(row)
            scroller.post { selected?.let { scroller.scrollTo((it.left - scroller.width / 3).coerceAtLeast(0), 0) } }
        }
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "customPlaylistUrl" || key == "customPlaylistLabel") rebuild()
        }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { Store.prefs.registerOnSharedPreferenceChangeListener(listener) }
            override fun onViewDetachedFromWindow(v: View) { Store.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        })
        rebuild()
    }, LinearLayout.LayoutParams(-1, mobileDp(46)))
}

internal fun Activity.splitCategoryRow(): LinearLayout = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL; minimumHeight = mobileDp(44)
    setPadding(mobileDp(7), mobileDp(4), mobileDp(6), mobileDp(4))
    addView(ImageView(context).apply { setImageResource(R.drawable.ic_channels); setColorFilter(N.MUTED) }, LinearLayout.LayoutParams(mobileDp(16), mobileDp(16)))
    addView(mobileText("", 12, N.TEXT2, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = mobileDp(6) })
    addView(mobileText("", 10, N.MUTED, true).apply {
        gravity = Gravity.CENTER; setPadding(mobileDp(5), mobileDp(2), mobileDp(5), mobileDp(2)); background = rr(N.SURFACE, mobileDp(10))
    })
}

internal fun LinearLayout.bindSplitCategory(name: String, count: String, active: Boolean) {
    (getChildAt(1) as TextView).text = name
    (getChildAt(2) as TextView).text = count
    background = rr(if (active) N.SEL else Color.TRANSPARENT, context.mobileDp(10), N.HAIR, context.mobileDp(1))
    isSelected = active
}
