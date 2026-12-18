package com.vistaar.tv

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Free TV playlist: pick an iptv-org country playlist or type any M3U link with the on-screen keyboard. The old list is kept if the new one fails. */
class PlaylistActivity : Activity(), RemoteText {
    override fun onRemoteText(s: String) { url = s.trim().take(300); update() }
    private lateinit var urlText: TextView
    private lateinit var status: TextView
    private var url = ""
    private var busy = false
    private var savedBox: LinearLayout? = null

    private val presets = listOf("India" to "in", "United States" to "us", "United Kingdom" to "gb", "Pakistan" to "pk", "Bangladesh" to "bd", "Nepal" to "np",
        "Sri Lanka" to "lk", "United Arab Emirates" to "ae", "Singapore" to "sg", "Malaysia" to "my", "Canada" to "ca", "Australia" to "au")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Store.init(this)
        url = Store.playlistUrl

        urlText = txt("", 26, N.TEXT, 500, mono = true).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.START }
        status = txt("", 20, N.MUTED)
        val box = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(px(24), px(12), px(24), px(12)); background = rr(N.SURFACE, px(20), 0x995AA9FF.toInt(), px(2))
            addView(urlText, LinearLayout.LayoutParams(-1, -2))
        }
        fun key(label: String?, ico: Int?, click: () -> Unit) = FrameLayout(this).apply {
            focusSkin(px(14), N.SURFACE, 1.06f); setOnClickListener { click() }
            if (ico != null) addView(icon(ico, 28, N.TEXT, "p"), FrameLayout.LayoutParams(px(28), px(28), Gravity.CENTER))
            else addView(txt(label!!, if (label.length > 1) 20 else 26, N.TEXT, 500, tag = "p"), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        fun row(vararg items: Pair<View, Float>) = LinearLayout(this).apply {
            noClip(); items.forEachIndexed { i, (v, w) -> addView(v, LinearLayout.LayoutParams(0, px(64), w).apply { if (i > 0) marginStart = px(10) }) }
        }
        val keyboard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; noClip()
            "abcdefghijklmnopqrstuvwxyz0123456789".chunked(9).forEach { r ->
                addView(row(*r.map { c -> key(c.toString().uppercase(), null) { type(c.toString()) } to 1f }.toTypedArray()), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
            }
            addView(row(*":/.-_?=&%".map { c -> key(c.toString(), null) { type(c.toString()) } to 1f }.toTypedArray()), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
            addView(row(key("https://", null) { url = "https://"; update() } to 2f, key(null, R.drawable.ic_backspace) { if (url.isNotEmpty()) { url = url.dropLast(1); update() } } to 1f,
                key("Clear", null) { url = ""; update() } to 1f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        }
        val use = LinearLayout(this).apply {
            gravity = Gravity.CENTER; focusSkin(px(16), N.TEXT, 1.03f)
            addView(txt("Use this link", 24, N.INK, 600)); setOnClickListener { apply(url.trim()) }
        }
        val presetList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; noClip(); setPadding(px(8), px(4), px(8), px(40))
            presets.forEachIndexed { i, (name, code) ->
                val link = "https://iptv-org.github.io/iptv/countries/$code.m3u"
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL; focusSkin(px(14), N.SURFACE, 1.03f); setPadding(px(22), 0, px(22), 0)
                    addView(txt(name, 22, N.TEXT, 500, tag = "p"), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(txt(if (i == 0) "default" else code.uppercase(), 18, N.MUTED, mono = true, tag = "s"))
                    setOnClickListener { url = link; update(); apply(link) }
                }, LinearLayout.LayoutParams(-1, px(68)).apply { bottomMargin = px(8) })
            }
        }
        if (portraitMode) {
            val d = { v: Int -> mobileDp(v) }
            urlText.textSize = 15f
            urlText.maxLines = 3
            status.textSize = 13f
            (urlText.parent as? android.view.ViewGroup)?.removeView(urlText)
            val mobileBox = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(d(12), d(10), d(12), d(10))
                background = rr(N.SURFACE, d(12), N.ACCENT, d(1))
                addView(urlText, LinearLayout.LayoutParams(-1, -2))
            }
            fun mobileKey(label: String, action: () -> Unit, weight: Float = 1f) = FrameLayout(this).apply {
                background = rr(N.SURFACE, d(8), N.HAIR, d(1))
                isFocusable = true; isClickable = true
                minimumHeight = d(42)
                addView(mobileText(label, if (label.length > 3) 12 else 15, N.TEXT, true),
                    FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
                setOnClickListener { action() }
                tag = weight
            }
            fun mobileRow(vararg entries: Pair<String, () -> Unit>) = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                entries.forEachIndexed { i, entry ->
                    addView(mobileKey(entry.first, entry.second), LinearLayout.LayoutParams(0, d(42), 1f).apply {
                        if (i > 0) marginStart = d(5)
                    })
                }
            }
            val mobileKeyboard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val chars = listOf("abcdefghij", "klmnopqrst", "uvwxyz0123", "456789")
                chars.forEach { row ->
                    addView(mobileRow(*row.map { ch -> ch.toString().uppercase() to { type(ch.toString()) } }.toTypedArray()),
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) })
                }
                addView(mobileRow(
                    ":" to { type(":") }, "/" to { type("/") }, "." to { type(".") }, "-" to { type("-") },
                    "_" to { type("_") }, "?" to { type("?") }, "=" to { type("=") }, "&" to { type("&") }),
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) })
                addView(mobileRow("https://" to { url = "https://"; update() },
                    "⌫" to { if (url.isNotEmpty()) { url = url.dropLast(1); update() } },
                    "Clear" to { url = ""; update() }),
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) })
            }
            val mobileUse = mobileText("Use this link", 15, N.INK, true).apply {
                gravity = Gravity.CENTER; background = rr(N.TEXT, d(12)); isFocusable = true
                setPadding(0, d(13), 0, d(13)); setOnClickListener { apply(url.trim()) }
            }
            val countries = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            presets.forEachIndexed { i, (name, code) ->
                val link = "https://iptv-org.github.io/iptv/countries/$code.m3u"
                countries.addView(LinearLayout(this@PlaylistActivity).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    background = rr(N.SURFACE, d(10), N.HAIR, d(1))
                    isFocusable = true; setPadding(d(12), 0, d(12), 0)
                    addView(mobileText(name, 14, N.TEXT, true), LinearLayout.LayoutParams(0, -2, 1f))
                    addView(mobileText(if (i == 0) "DEFAULT" else code.uppercase(), 11, N.MUTED, true))
                    setOnClickListener { url = link; update(); apply(link) }
                }, LinearLayout.LayoutParams(-1, d(46)).apply { bottomMargin = d(6) })
            }
            val mobileBody = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(d(14), d(12), d(14), d(24))
                addView(mobileText("Free TV playlist", 22, N.TEXT, true))
                addView(mobileText("Choose a country playlist or enter your own M3U link.", 13, N.MUTED),
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(5); bottomMargin = d(12) })
                addView(mobileBox)
                addView(mobileKeyboard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(8) })
                addView(mobileUse, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(10) })
                addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(9) })
                addView(mobileText("Country playlists", 17, N.TEXT, true),
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(20); bottomMargin = d(8) })
                addView(countries)
                addView(mobileText("Saved playlists", 17, N.TEXT, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(20); bottomMargin = d(8) })
                savedBox = LinearLayout(this@PlaylistActivity).apply { orientation = LinearLayout.VERTICAL }
                addView(savedBox)
            }
            setContentView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setBackgroundColor(N.BG)
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(d(14), 0, d(12), 0)
                    addView(BrandMark(context), LinearLayout.LayoutParams(d(27), d(27)))
                    addView(mobileText("Vistaar", 20, N.TEXT, true), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(8) })
                    addView(mobileText("‹ Settings", 13, N.TEXT2, true).apply {
                        gravity = Gravity.CENTER; setPadding(d(10), d(9), d(10), d(9)); background = rr(N.SURFACE, d(10))
                        setOnClickListener { finish() }
                    })
                }, LinearLayout.LayoutParams(-1, d(54)))
                addView(View(context).apply { setBackgroundColor(N.HAIR) }, LinearLayout.LayoutParams(-1, d(1)))
                addView(ScrollView(context).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(mobileBody) },
                    LinearLayout.LayoutParams(-1, 0, 1f))
            })
            renderSavedPlaylists()
            update()
            return
        }

        setContentView(FrameLayout(this).apply {
            setBackgroundColor(N.BG); noClip()
            addView(View(context).apply { setBackgroundColor(N.SURFACE2) }, FrameLayout.LayoutParams(px(640), -1, Gravity.END))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; focusSkin(px(26), N.SURFACE, 1.04f); setPadding(px(16), 0, px(22), 0)
                addView(icon(R.drawable.ic_left, 20, N.TEXT2, "p"), LinearLayout.LayoutParams(px(20), px(20)))
                addView(txt("Settings", 20, N.TEXT2, 500, tag = "p"), LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(8) })
                setOnClickListener { finish() }
            }, FrameLayout.LayoutParams(-2, px(52)).apply { setMargins(px(96), px(54), 0, 0) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; noClip()
                addView(txt("Free TV playlist", 48, N.TEXT, 600).apply { letterSpacing = -0.01f })
                addView(txt("Any M3U link works. The default is the iptv-org India list.", 22, N.MUTED), LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(8); bottomMargin = px(20) })
                addView(box, LinearLayout.LayoutParams(-1, px(104)))
                addView(keyboard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
                addView(use, LinearLayout.LayoutParams(-1, px(72)).apply { topMargin = px(20) })
                addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14) })
            }, FrameLayout.LayoutParams(px(1000), -1).apply { setMargins(px(96), px(150), 0, 0) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; noClip()
                addView(txt("Country playlists", 28, N.TEXT, 600), LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(8); bottomMargin = px(16) })
                addView(ScrollView(context).apply { isVerticalScrollBarEnabled = false; noClip(); addView(presetList) }, LinearLayout.LayoutParams(-1, 0, 1f))
            }, FrameLayout.LayoutParams(px(500), -1, Gravity.END).apply { setMargins(0, px(150), px(70), px(54)) })
        })
        update()
    }


    private fun renderSavedPlaylists() {
        val box = savedBox ?: return
        box.removeAllViews()
        val entries = PlaylistLibrary.all()
        if (entries.isEmpty()) {
            box.addView(mobileText("No saved playlists yet. Load an M3U link to save it here.", 12, N.MUTED))
            return
        }
        entries.forEach { entry ->
            box.addView(LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rr(N.SURFACE, mobileDp(10), N.HAIR, mobileDp(1))
                setPadding(mobileDp(12), 0, mobileDp(8), 0)
                addView(mobileText(entry.name, 13, N.TEXT, true), LinearLayout.LayoutParams(0, mobileDp(46), 1f))
                addView(mobileText("Use", 12, N.ACCENT, true).apply {
                    setPadding(mobileDp(10), mobileDp(8), mobileDp(10), mobileDp(8))
                    setOnClickListener { url = entry.url; update(); apply(entry.url) }
                })
                addView(mobileText("×", 18, N.MUTED, true).apply {
                    setPadding(mobileDp(10), mobileDp(8), mobileDp(10), mobileDp(8))
                    contentDescription = "Remove playlist"
                    setOnClickListener { PlaylistLibrary.remove(entry.url); renderSavedPlaylists() }
                })
            }, LinearLayout.LayoutParams(-1, mobileDp(48)).apply { bottomMargin = mobileDp(6) })
        }
    }

    private fun type(s: String) { if (url.length < 200) { url += s; update() } }

    private fun update() { urlText.text = url.ifEmpty { "https://" }; urlText.setTextColor(if (url.isEmpty()) N.DIM else N.TEXT) }

    private fun apply(link: String) {
        if (busy) return
        if (!link.startsWith("http://") && !link.startsWith("https://")) { say("The link must start with http:// or https://", true); return }
        busy = true; say("Loading playlist…", false)
        Free.switchTo(link) { err ->
            busy = false
            if (err == null) {
                val label = link.substringAfterLast("/").ifBlank { "My Playlist" }.removeSuffix(".m3u").ifBlank { "My Playlist" }
                PlaylistLibrary.add(label, link)
                renderSavedPlaylists()
                say("Loaded ${Free.channels.size} channels. Playlist saved.", false)
            } else say("$err. The previous playlist is still in use.", true)
        }
    }

    private fun say(m: String, bad: Boolean) { status.text = m; status.setTextColor(if (bad) 0xFFF2B544.toInt() else N.MUTED) }
}
