package com.vistaar.tv

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Gives a favourite your own name, with the on-screen keyboard (or by typing from the phone remote). */
class RenameActivity : Activity(), RemoteText {
    private companion object { const val MAX = 40 }

    private lateinit var field: TextView
    private var name = ""
    private var caps = false

    override fun onRemoteText(s: String) { name = s.take(MAX); update() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Store.init(this)
        val id = intent.getLongExtra("id", 0)
        val ch = Catalog.favourites().firstOrNull { it.id == id } ?: return finish()
        name = Catalog.label(ch)

        field = txt("", 34, N.TEXT, 600).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.START }
        val box = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(px(28), 0, px(28), 0); background = rr(N.SURFACE, px(20), 0x995AA9FF.toInt(), px(2))
            addView(field, LinearLayout.LayoutParams(-1, -2))
        }
        fun key(label: String?, ico: Int?, click: () -> Unit) = FrameLayout(this).apply {
            focusSkin(px(14), N.SURFACE, 1.06f); setOnClickListener { click() }
            if (ico != null) addView(icon(ico, 28, N.TEXT, "p"), FrameLayout.LayoutParams(px(28), px(28), Gravity.CENTER))
            else addView(txt(label!!, if (label.length > 1) 20 else 26, N.TEXT, 500, tag = "p"), FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        fun row(vararg items: Pair<View, Float>) = LinearLayout(this).apply {
            noClip(); items.forEachIndexed { i, (v, w) -> addView(v, LinearLayout.LayoutParams(0, px(68), w).apply { if (i > 0) marginStart = px(10) }) }
        }
        val keyboard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; noClip()
            "abcdefghijklmnopqrstuvwxyz0123456789".chunked(9).forEach { r ->
                addView(row(*r.map { c -> key(c.uppercaseChar().toString(), null) { type(c) } to 1f }.toTypedArray()), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
            }
            addView(row(key("Caps", null) { caps = !caps; update() } to 2f, key("Space", null) { type(' ') } to 3f, key("&", null) { type('&') } to 1f, key("-", null) { type('-') } to 1f,
                key(null, R.drawable.ic_backspace) { name = name.dropLast(1); update() } to 1f, key("Clear", null) { name = ""; update() } to 1f), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
        }
        val save = LinearLayout(this).apply {
            gravity = Gravity.CENTER; focusSkin(px(16), N.TEXT, 1.03f)
            addView(txt("Save name", 24, N.INK, 600)); setOnClickListener { Catalog.rename(ch, name); finish() }
        }
        val original = LinearLayout(this).apply {
            gravity = Gravity.CENTER; focusSkin(px(16), N.FILL, 1.03f); setPadding(px(28), 0, px(28), 0)
            addView(txt("Use original name", 22, N.TEXT, 500, tag = "p")); setOnClickListener { Catalog.rename(ch, ""); finish() }
        }
        if (portraitMode) {
            val d = { v: Int -> mobileDp(v) }
            field.textSize = 17f
            (field.parent as? android.view.ViewGroup)?.removeView(field)
            val mobileBox = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(d(12), d(12), d(12), d(12))
                background = rr(N.SURFACE, d(12), N.ACCENT, d(1))
                addView(field, LinearLayout.LayoutParams(-1, -2))
            }
            fun mobileKey(label: String, action: () -> Unit) = FrameLayout(this).apply {
                background = rr(N.SURFACE, d(8), N.HAIR, d(1)); isFocusable = true
                addView(mobileText(label, if (label.length > 2) 12 else 16, N.TEXT, true),
                    FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
                setOnClickListener { action() }
            }
            fun mobileRow(vararg keys: Pair<String, () -> Unit>) = LinearLayout(this).apply {
                keys.forEachIndexed { i, pair ->
                    addView(mobileKey(pair.first, pair.second), LinearLayout.LayoutParams(0, d(42), 1f).apply {
                        if (i > 0) marginStart = d(5)
                    })
                }
            }
            val mobileKeyboard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                listOf("abcde", "fghij", "klmno", "pqrst", "uvwxy", "z0123", "456789").forEach { row ->
                    addView(mobileRow(*row.map { ch -> ch.uppercaseChar().toString() to { type(ch) } }.toTypedArray()),
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) })
                }
                addView(mobileRow("Caps" to { caps = !caps; update() }, "Space" to { type(' ') },
                    "&" to { type('&') }, "-" to { type('-') },
                    "⌫" to { name = name.dropLast(1); update() }, "Clear" to { name = ""; update() }),
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6) })
            }
            val mobileSave = mobileText("Save name", 15, N.INK, true).apply {
                gravity = Gravity.CENTER; background = rr(N.TEXT, d(10)); isFocusable = true
                setPadding(0, d(12), 0, d(12))
                setOnClickListener { Catalog.rename(ch, name); finish() }
            }
            val mobileOriginal = mobileText("Use original name", 14, N.TEXT, true).apply {
                gravity = Gravity.CENTER; background = rr(N.SURFACE, d(10)); isFocusable = true
                setPadding(0, d(12), 0, d(12))
                setOnClickListener { Catalog.rename(ch, ""); finish() }
            }
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(d(14), d(12), d(14), d(22))
                addView(mobileText("Rename channel", 22, N.TEXT, true))
                addView(mobileText("Original name: ${ch.name}", 12, N.MUTED).apply { maxLines = 2 },
                    LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(5); bottomMargin = d(12) })
                addView(mobileBox)
                addView(mobileKeyboard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(10) })
                addView(mobileSave, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(12) })
                addView(mobileOriginal, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(7) })
            }
            setContentView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setBackgroundColor(N.BG)
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(d(14), 0, d(12), 0)
                    addView(BrandMark(context), LinearLayout.LayoutParams(d(27), d(27)))
                    addView(mobileText("Vistaar", 20, N.TEXT, true), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(8) })
                    addView(mobileText("‹ Favourites", 13, N.TEXT2, true).apply {
                        gravity = Gravity.CENTER; setPadding(d(10), d(9), d(10), d(9)); background = rr(N.SURFACE, d(10))
                        setOnClickListener { finish() }
                    })
                }, LinearLayout.LayoutParams(-1, d(54)))
                addView(View(context).apply { setBackgroundColor(N.HAIR) }, LinearLayout.LayoutParams(-1, d(1)))
                addView(android.widget.ScrollView(context).apply { isFillViewport = true; isVerticalScrollBarEnabled = false; addView(body) },
                    LinearLayout.LayoutParams(-1, 0, 1f))
            })
            update()
            return
        }

        setContentView(FrameLayout(this).apply {
            setBackgroundColor(N.BG); noClip()
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; focusSkin(px(26), N.SURFACE, 1.04f); setPadding(px(16), 0, px(22), 0)
                addView(icon(R.drawable.ic_left, 20, N.TEXT2, "p"), LinearLayout.LayoutParams(px(20), px(20)))
                addView(txt("Favourites", 20, N.TEXT2, 500, tag = "p"), LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(8) })
                setOnClickListener { finish() }
            }, FrameLayout.LayoutParams(-2, px(52)).apply { setMargins(px(96), px(54), 0, 0) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; noClip()
                addView(txt("Rename channel", 48, N.TEXT, 600).apply { letterSpacing = -0.01f })
                addView(txt("Original name: ${ch.name}", 22, N.MUTED), LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(8); bottomMargin = px(24) })
                addView(box, LinearLayout.LayoutParams(-1, px(96)))
                addView(keyboard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
                addView(LinearLayout(context).apply {
                    noClip(); addView(save, LinearLayout.LayoutParams(0, px(76), 1f)); addView(original, LinearLayout.LayoutParams(-2, px(76)).apply { marginStart = px(16) })
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(24) })
            }, FrameLayout.LayoutParams(px(1000), -2, Gravity.CENTER_HORIZONTAL).apply { topMargin = px(150) })
        })
        update()
        keyboard.post { ((keyboard.getChildAt(0) as LinearLayout).getChildAt(0)).requestFocus() }
    }

    /** Words start with a capital on their own; Caps keeps every letter upper case (for names such as HD or TV). */
    private fun type(c: Char) {
        if (name.length >= MAX) return
        name += if (caps || name.isEmpty() || name.endsWith(' ')) c.uppercaseChar() else c
        update()
    }

    private fun update() {
        field.text = (name.ifEmpty { "Original name" }) + if (caps) "   ⇧" else ""
        field.setTextColor(if (name.isEmpty()) N.DIM else N.TEXT)
    }
}
