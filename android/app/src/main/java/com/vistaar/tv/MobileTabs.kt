package com.vistaar.tv

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout

private const val TAB_FROM = "vistaar.tab.from"
private const val TAB_BAR_TAG = "vistaar.mobile.tab.bar"
internal data class MobileTab(val label: String, val target: Class<out Activity>, val icon: Int)
private val defaultMobileTabs = listOf(
    MobileTab("Home", HomeActivity::class.java, R.drawable.ic_tab_home),
    MobileTab("Jio TV", LiveTvActivity::class.java, R.drawable.ic_tab_jio),
    MobileTab("TV", FreeTvActivity::class.java, R.drawable.ic_tab_tv),
    MobileTab("Favourites", FavoritesActivity::class.java, R.drawable.ic_star_outline)
)
internal val mobileTabs: List<MobileTab> get() = Order.arrange(defaultMobileTabs + (0 until CustomPlaylist.SLOT_COUNT).filter { CustomPlaylist.url(it).isNotEmpty() }.map { MobileTab(CustomPlaylist.label(it), customTvTarget(it), R.drawable.ic_tab_tv) }, "mobile-tabs") { it.target.name }

/** Keep tab activities in the task when possible; no activity animation moves the chrome. */
internal fun Activity.switchMobileTab(current: Class<*>, target: Class<*>) {
    if (current == target) return
    val from = mobileTabs.indexOfFirst { it.target == current }
    startActivity(Intent(this, target).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT).putExtra(TAB_FROM, from))
    @Suppress("DEPRECATION")
    overridePendingTransition(0, 0)
}

internal fun Activity.isMobileTabIntent() = intent.hasExtra(TAB_FROM)

/** Animation is applied to the content only, not to either navigation bar. */
internal fun Activity.resumeMobileTab(content: View?) {
    if (!intent.hasExtra(TAB_FROM)) return
    val from = intent.getIntExtra(TAB_FROM, -1)
    intent.removeExtra(TAB_FROM)
    val bar = window.decorView.findViewWithTag<MobileTabBar>(TAB_BAR_TAG)
    bar?.animateFrom(from)
    val to = mobileTabs.indexOfFirst { it.target == this::class.java }
    content?.apply {
        animate().cancel(); alpha = 0f; translationX = if (from <= to) 8f else -8f
        animate().alpha(1f).translationX(0f).setDuration(150).setInterpolator(DecelerateInterpolator()).start()
    }
}

internal class MobileTabBar(private val activity: Activity, private val current: Class<*>) : FrameLayout(activity) {
    private val selected get() = mobileTabs.indexOfFirst { it.target == current }
    private val indicator = View(activity).apply { background = rr(0xCC006E69.toInt(), activity.mobileDp(14), 0xAA19D6C1.toInt(), activity.mobileDp(1)) }
    private var motion: ValueAnimator? = null
    private var tabRow: LinearLayout? = null
    private val playlistListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (CustomPlaylist.isPreferenceKey(key)) rebuildTabs()
    }
    init {
        tag = TAB_BAR_TAG
        indicator.visibility = if (selected < 0) View.INVISIBLE else View.VISIBLE
        setPadding(activity.mobileDp(5), activity.mobileDp(5), activity.mobileDp(5), activity.mobileDp(5))
        background = rr(0xF20E141E.toInt(), activity.mobileDp(18), 0x66465665, activity.mobileDp(1))
        addView(indicator, LayoutParams(0, -1))
        rebuildTabs()
    }
    private fun rebuildTabs() {
        tabRow?.let { removeView(it) }
        val row = LinearLayout(activity).apply {
            mobileTabs.forEachIndexed { index, tab ->
                val active = index == selected
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; contentDescription = tab.label; isSelected = active; isFocusable = true
                    tag = tab.target.name
                    addView(ImageView(context).apply {
                        setImageResource(tab.icon); setColorFilter(if (active) Color.WHITE else N.MUTED)
                    }, LinearLayout.LayoutParams(activity.mobileDp(24), activity.mobileDp(24)))
                    addView(activity.mobileText(tab.label, 11, if (active) Color.WHITE else N.MUTED).apply { gravity = Gravity.CENTER; maxLines = 1 },
                        LinearLayout.LayoutParams(-2, -2).apply { topMargin = activity.mobileDp(3) })
                    setOnClickListener { activity.switchMobileTab(current, tab.target) }
                }, LinearLayout.LayoutParams(0, -1, 1f))
            }
            enableTabReorder(this) { updateIndicator() }
        }
        tabRow = row; addView(row, LayoutParams(-1, -1))
        indicator.layoutParams = (indicator.layoutParams as LayoutParams).apply { width = (width - paddingLeft - paddingRight).coerceAtLeast(0) / mobileTabs.size }
        updateIndicator()
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow(); Store.prefs.registerOnSharedPreferenceChangeListener(playlistListener)
    }

    private fun updateIndicator() {
        indicator.visibility = if (selected < 0) View.INVISIBLE else View.VISIBLE
        val available = width - paddingLeft - paddingRight
        if (available > 0) indicator.animate().translationX((selected * available / mobileTabs.size).toFloat()).setDuration(150).start()
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        indicator.layoutParams = (indicator.layoutParams as LayoutParams).apply { width = (w - paddingLeft - paddingRight) / mobileTabs.size }
        indicator.translationX = (selected * (w - paddingLeft - paddingRight) / mobileTabs.size).toFloat()
    }
    fun animateFrom(from: Int) {
        if (selected < 0 || from !in mobileTabs.indices || from == selected) return
        post {
            val cell = (width - paddingLeft - paddingRight).toFloat() / mobileTabs.size
            if (cell <= 0) return@post
            motion?.cancel()
            val startPosition = from * cell; val endPosition = selected * cell
            motion = ValueAnimator.ofFloat(0f, 0.45f).apply {
                duration = 450; interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener { animation ->
                    val t = (animation.animatedValue as Float).toDouble()
                    val remaining = tabSpringRemaining(t)
                    indicator.translationX = (endPosition + (startPosition - endPosition) * remaining).toFloat()
                }
                start()
            }
        }
    }
    override fun onDetachedFromWindow() { Store.prefs.unregisterOnSharedPreferenceChangeListener(playlistListener); motion?.cancel(); motion = null; super.onDetachedFromWindow() }
}
