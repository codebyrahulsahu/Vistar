package com.vistaar.tv

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow

/** Channel numbers use the same catalogue order as Search and the fullscreen player. */
internal fun inlineChannelPad(activity: Activity, player: PreviewPlayer, onSelect: (Channel) -> Unit): View {
    fun dp(n: Int) = activity.mobileDp(n)
    var popup: PopupWindow? = null
    return ImageView(activity).apply {
        setImageResource(R.drawable.ic_player_keypad); setColorFilter(Color.WHITE)
        setPadding(dp(8), dp(8), dp(8), dp(8)); background = rr(0xAA16191F.toInt(), dp(10))
        contentDescription = "Channel keypad"; isFocusable = true
        setOnClickListener { anchor ->
            if (popup?.isShowing == true) { popup?.dismiss(); return@setOnClickListener }
            var input = ""
            val status = activity.mobileText("Enter channel number", 12, Color.WHITE, true).apply { maxLines = 2; minHeight = dp(36) }
            val content = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(8), dp(8), dp(8))
                background = rr(0xF016191F.toInt(), dp(12), 0x44FFFFFF, dp(1))
                addView(status, LinearLayout.LayoutParams(-1, -2))
                fun render() {
                    val channels = Catalog.numberedChannels()
                    val index = universalChannelIndex(input, channels.size)
                    val match = index?.let { channels.getOrNull(it) }
                    status.text = when {
                        input.isEmpty() -> "Enter channel number"
                        match == null -> "$input · No channel"
                        else -> "$input · ${Catalog.label(match)}\n${if (match.id < 0) "TV" else "Jio TV"}${if (match.hd) " · HD" else ""}"
                    }
                }
                listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "OK"), listOf("Clear", "Close")).forEach { keys ->
                    addView(LinearLayout(context).apply {
                        keys.forEach { key ->
                            addView(activity.mobileText(key, 13, Color.WHITE, true).apply {
                                gravity = Gravity.CENTER; isFocusable = true
                                contentDescription = when (key) { "⌫" -> "Delete digit"; "OK" -> "Select channel"; "Clear" -> "Clear digits"; "Close" -> "Close keypad"; else -> "Digit $key" }
                                setOnClickListener {
                                    when (key) {
                                        "⌫" -> input = input.dropLast(1)
                                        "Clear" -> input = ""
                                        "Close" -> popup?.dismiss()
                                        "OK" -> {
                                            val channels = Catalog.numberedChannels()
                                            val match = universalChannelIndex(input, channels.size)?.let { channels.getOrNull(it) }
                                            if (match != null) { popup?.dismiss(); onSelect(match) }
                                        }
                                        else -> if (input.length < 9) input += key
                                    }
                                    render()
                                }
                            }, LinearLayout.LayoutParams(0, dp(34), 1f))
                        }
                    }, LinearLayout.LayoutParams(-1, dp(34)))
                }
            }
            popup = PopupWindow(content, dp(190), -2, true).apply {
                setBackgroundDrawable(rr(0xF016191F.toInt(), dp(12))); elevation = dp(8).toFloat(); isOutsideTouchable = true
                setOnDismissListener { player.setMenuOpen(false); popup = null }
                player.setMenuOpen(true)
                showAsDropDown(anchor, 0, dp(4), Gravity.END)
            }
        }
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) { popup?.dismiss(); popup = null }
        })
    }
}
