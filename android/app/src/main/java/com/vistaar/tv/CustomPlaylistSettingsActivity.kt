package com.vistaar.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.net.URI

/** Editor for one independent custom tab. The last valid playlist remains active on errors. */
class CustomPlaylistSettingsActivity : Activity() {
    private val ui = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private lateinit var address: EditText
    private lateinit var label: EditText
    private lateinit var status: TextView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); Store.init(this)
        val density = resources.displayMetrics.density
        fun dp(n: Int) = (n * density + .5f).toInt()
        address = EditText(this).apply {
            hint = "https://example.com/playlist.m3u"; setSingleLine(); setText(CustomPlaylist.url)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        label = EditText(this).apply { hint = "Tab label (optional)"; setSingleLine(); setText(if (CustomPlaylist.url.isEmpty()) "" else CustomPlaylist.label); filters = arrayOf(android.text.InputFilter.LengthFilter(30)) }
        status = TextView(this).apply { setTextColor(Color.WHITE); textSize = 14f }
        fun load() {
            val link = address.text.toString().trim()
            pending?.let(ui::removeCallbacks); pending = null
            status.text = "Loading playlist…"
            CustomPlaylist.load(link, label.text.toString()) loaded@{ error ->
                if (isFinishing || isDestroyed) return@loaded
                if (error != null) status.text = "Could not load playlist: $error. Your previous playlist was kept."
                else {
                    status.text = "Loaded ${CustomPlaylist.channels.size} channels"
                    startActivity(Intent(this, CustomTvActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                    finish()
                }
            }
        }
        address.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                pending?.let(ui::removeCallbacks); CustomPlaylist.cancelPending()
                val value = s?.toString()?.trim().orEmpty()
                val valid = runCatching { URI(value).let { it.scheme in listOf("http", "https") && !it.host.isNullOrBlank() && it.userInfo == null } }.getOrDefault(false)
                status.text = if (value.isEmpty()) "Paste a playlist URL" else if (!valid) "Enter a valid HTTP or HTTPS URL" else "Waiting for URL…"
                if (valid) { val task = Runnable { load() }; pending = task; ui.postDelayed(task, 1200) }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(20), dp(20), dp(20)); setBackgroundColor(N.BG)
            addView(TextView(context).apply { text = "Free TV Playlist"; textSize = 22f; setTextColor(Color.WHITE) })
            addView(TextView(context).apply { text = "Paste an M3U, M3U8 or JSON channel playlist URL. A new tab opens when it loads."; setTextColor(N.MUTED) })
            addView(label, LinearLayout.LayoutParams(-1, -2)); addView(address, LinearLayout.LayoutParams(-1, -2))
            addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            addView(Button(context).apply { text = "Load playlist"; setOnClickListener { load() } })
            addView(Button(context).apply { text = "Remove custom playlist"; isEnabled = CustomPlaylist.url.isNotEmpty(); setOnClickListener {
                pending?.let(ui::removeCallbacks); pending = null; CustomPlaylist.remove(); finish()
            } })
            addView(Button(context).apply { text = "Back"; gravity = Gravity.CENTER; setOnClickListener { finish() } })
        }
        setContentView(ScrollView(this).apply { addView(layout) })
    }
    override fun onDestroy() { pending?.let(ui::removeCallbacks); CustomPlaylist.cancelPending(); super.onDestroy() }
}

class CustomTvActivity : FreeTvActivity() {
    override val combineHdSources = false
    override fun pool() = CustomPlaylist.channels
    override fun catOf(ch: Channel) = CustomPlaylist.categories.getOrNull(-ch.lang - 1) ?: "General"
    override fun catOrder(counts: Map<String, Int>) = CustomPlaylist.categories.filter { it in counts }
    override val orderKey: String = "custom-free"
}
