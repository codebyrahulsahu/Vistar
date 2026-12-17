package com.vistaar.tv

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.net.URI

/** Each slot is independent; an invalid edit never replaces its saved playlist. */
class CustomPlaylistSettingsActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private val pending = arrayOfNulls<Runnable>(CustomPlaylist.SLOT_COUNT)
    private val addresses = ArrayList<EditText>()
    private val labels = ArrayList<EditText>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); Store.init(this)
        fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(20), dp(20), dp(20)); setBackgroundColor(N.BG)
            addView(TextView(context).apply { text = "Free TV Playlists"; textSize = 22f; setTextColor(Color.WHITE) })
            addView(TextView(context).apply { text = "Paste or load up to five M3U, M3U8 or JSON channel lists."; setTextColor(N.MUTED) })
        }
        repeat(CustomPlaylist.SLOT_COUNT) { slot ->
            val address = EditText(this).apply {
                hint = "https://example.com/playlist.m3u"; setSingleLine(); setText(savedInstanceState?.getString("url.$slot") ?: CustomPlaylist.url(slot))
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            }
            val label = EditText(this).apply {
                hint = "Tab label (optional)"; setSingleLine()
                setText(savedInstanceState?.getString("label.$slot") ?: if (CustomPlaylist.url(slot).isEmpty()) "" else CustomPlaylist.label(slot))
                filters = arrayOf(android.text.InputFilter.LengthFilter(30))
            }
            addresses.add(address); labels.add(label)
            val status = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f; text = if (CustomPlaylist.url(slot).isEmpty()) "Not loaded" else "Saved · ${CustomPlaylist.channels(slot).size} channels" }
            fun cancel() { pending[slot]?.let(ui::removeCallbacks); pending[slot] = null; CustomPlaylist.cancelPending(slot) }
            fun load() {
                pending[slot]?.let(ui::removeCallbacks); pending[slot] = null
                val link = address.text.toString().trim()
                status.text = "Loading playlist…"
                CustomPlaylist.load(slot, link, label.text.toString()) loaded@{ error ->
                    if (isFinishing || isDestroyed) return@loaded
                    if (error != null) status.text = "Could not load: $error. The saved playlist was kept."
                    else {
                        status.text = "Loaded ${CustomPlaylist.channels(slot).size} channels"
                        startActivity(Intent(this, customTvTarget(slot)).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                        finish()
                    }
                }
            }
            address.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    cancel()
                    val value = s?.toString()?.trim().orEmpty()
                    val valid = runCatching { URI(value).let { it.scheme in listOf("http", "https") && !it.host.isNullOrBlank() && it.userInfo == null } }.getOrDefault(false)
                    status.text = if (value.isEmpty()) "Enter a playlist URL" else if (!valid) "Enter a valid HTTP or HTTPS URL" else "Waiting for URL…"
                    if (valid) { val task = Runnable { load() }; pending[slot] = task; ui.postDelayed(task, 1200) }
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
            layout.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(0, dp(14), 0, dp(14))
                addView(TextView(context).apply { text = "Playlist ${slot + 1}"; textSize = 18f; setTextColor(Color.WHITE) })
                addView(label, LinearLayout.LayoutParams(-1, -2)); addView(address, LinearLayout.LayoutParams(-1, -2))
                addView(status, LinearLayout.LayoutParams(-1, -2))
                addView(LinearLayout(context).apply {
                    fun action(title: String, onClick: () -> Unit) = Button(context).apply { text = title; setOnClickListener { onClick() } }
                    addView(action("Paste") {
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@CustomPlaylistSettingsActivity)?.toString()
                        if (text.isNullOrBlank()) status.text = "Clipboard has no URL" else address.setText(text.trim())
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(action("Load / Reload") { cancel(); load() }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(action("Edit") { address.requestFocus(); address.setSelection(address.length()); (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(address, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) }, LinearLayout.LayoutParams(0, -2, 1f))
                    addView(action("Remove") { cancel(); CustomPlaylist.remove(slot); address.setText(""); label.setText(""); status.text = "Removed" }, LinearLayout.LayoutParams(0, -2, 1f))
                })
            }, LinearLayout.LayoutParams(-1, -2))
        }
        layout.addView(Button(this).apply { text = "Back"; setOnClickListener { finish() } })
        setContentView(ScrollView(this).apply { addView(layout) })
    }
    override fun onSaveInstanceState(outState: Bundle) {
        addresses.forEachIndexed { slot, view -> outState.putString("url.$slot", view.text.toString()) }
        labels.forEachIndexed { slot, view -> outState.putString("label.$slot", view.text.toString()) }
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() {
        pending.forEachIndexed { slot, task -> task?.let(ui::removeCallbacks); CustomPlaylist.cancelPending(slot) }
        super.onDestroy()
    }
}

internal fun customTvTarget(slot: Int): Class<out Activity> = when (slot) {
    0 -> CustomTvActivity::class.java
    1 -> CustomTv2Activity::class.java
    2 -> CustomTv3Activity::class.java
    3 -> CustomTv4Activity::class.java
    4 -> CustomTv5Activity::class.java
    else -> throw IllegalArgumentException("Invalid playlist slot")
}
open class CustomTvActivity : FreeTvActivity() {
    protected open val slot = 0
    override val combineHdSources = false
    override fun pool() = CustomPlaylist.channels(slot)
    override fun catOf(ch: Channel) = CustomPlaylist.categories(slot).getOrNull(-ch.lang - 1) ?: "General"
    override fun catOrder(counts: Map<String, Int>) = CustomPlaylist.categories(slot).filter { it in counts }
    override val orderKey get() = if (slot == 0) "custom-free" else "custom-free-$slot"
}
class CustomTv2Activity : CustomTvActivity() { override val slot = 1 }
class CustomTv3Activity : CustomTvActivity() { override val slot = 2 }
class CustomTv4Activity : CustomTvActivity() { override val slot = 3 }
class CustomTv5Activity : CustomTvActivity() { override val slot = 4 }
