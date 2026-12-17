package com.vistaar.tv

import android.animation.LayoutTransition
import android.content.ClipData
import android.content.SharedPreferences
import android.os.Build
import android.view.DragEvent
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.LinearLayout

private const val MOBILE_TAB_ORDER_KEY = "ord.mobile-tabs"
private class TabDrag(val row: LinearLayout, val item: View)

/** Shared touch reordering for the top pills and bottom bar; only an accepted drop is persisted. */
@Suppress("DEPRECATION")
internal fun enableTabReorder(row: LinearLayout, changed: () -> Unit) {
    row.layoutTransition = LayoutTransition().apply { enableTransitionType(LayoutTransition.CHANGING) }
    fun sync() {
        val children = (0 until row.childCount).map { row.getChildAt(it) }
        val order = mobileTabs.map { it.target.name }
        order.forEachIndexed { index, id ->
            val view = children.firstOrNull { it.tag == id } ?: return@forEachIndexed
            if (row.indexOfChild(view) != index) {
                val params = view.layoutParams
                row.removeView(view); row.addView(view, index, params)
            }
        }
        changed()
    }
    val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == MOBILE_TAB_ORDER_KEY) sync() }
    row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { Store.prefs.registerOnSharedPreferenceChangeListener(listener); sync() }
        override fun onViewDetachedFromWindow(v: View) { Store.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    })
    (0 until row.childCount).forEach { i ->
        val item = row.getChildAt(i)
        item.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            val drag = TabDrag(row, it)
            val started = if (Build.VERSION.SDK_INT >= 24) it.startDragAndDrop(ClipData.newPlainText("", ""), View.DragShadowBuilder(it), drag, 0)
                else it.startDrag(ClipData.newPlainText("", ""), View.DragShadowBuilder(it), drag, 0)
            if (started) { it.alpha = .4f; it.animate().scaleX(1.05f).scaleY(1.05f).setDuration(120).start() }
            started
        }
    }
    row.setOnDragListener { _, event ->
        val drag = event.localState as? TabDrag
        if (drag == null || drag.row !== row) return@setOnDragListener false
        when (event.action) {
            DragEvent.ACTION_DRAG_STARTED -> true
            DragEvent.ACTION_DRAG_LOCATION -> {
                val index = (0 until row.childCount).firstOrNull { event.x < row.getChildAt(it).right } ?: (row.childCount - 1)
                val from = row.indexOfChild(drag.item)
                if (from >= 0 && index >= 0 && from != index) {
                    val params = drag.item.layoutParams
                    row.removeView(drag.item); row.addView(drag.item, index, params)
                }
                true
            }
            DragEvent.ACTION_DROP -> {
                Order.save("mobile-tabs", (0 until row.childCount).map { row.getChildAt(it).tag as String })
                true
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                drag.item.animate().scaleX(1f).scaleY(1f).setDuration(120).start(); drag.item.alpha = 1f
                sync(); true
            }
            else -> true
        }
    }
}
