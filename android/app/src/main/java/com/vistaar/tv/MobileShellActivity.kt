package com.vistaar.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Phone-only preview shell. The sample programmes are deliberately not treated as playable channels. */
class MobileShellActivity : Activity() {
    private val bg = 0xff080c12.toInt(); private val surface = 0xff111824.toInt()
    private val border = 0xff253041.toInt(); private val blue = 0xff3b82f6.toInt()
    private val pale = 0xff8cbcff.toInt(); private val muted = 0xff8995a7.toInt()
    private val white = 0xfff5f7fb.toInt(); private val red = 0xffef4444.toInt()
    private var tab = 0; private var language = "Hindi"; private var category = "Action"; private var day = 0
    private val reminders = mutableSetOf<String>()
    private lateinit var content: FrameLayout; private lateinit var nav: LinearLayout
    private var query = ""

    private data class Sample(val number: String, val name: String, val mono: String, val language: String, val genre: String, val show: String, val colors: IntArray)
    private fun colors(a: Long, b: Long) = intArrayOf(a.toInt(), b.toInt())
    private val channels by lazy { listOf(
        Sample("101", "Sunrise News", "SN", "Hindi", "News", "Morning Headlines", colors(0xff9a421e, 0xffe88a3d)),
        Sample("312", "Metro Movies", "MM", "Hindi", "Movies", "City Lights", colors(0xff492a75, 0xff9c65c3)),
        Sample("418", "Tarang Music", "TM", "Hindi", "Music", "Morning Raaga", colors(0xff8b3155, 0xffd66a83)),
        Sample("506", "Little Stars", "LS", "Hindi", "Kids", "Wonder Tales", colors(0xffad641b, 0xffe8b04d)),
        Sample("722", "Rasoi Food", "RF", "Hindi", "Lifestyle", "The Spice Route", colors(0xffa84b1c, 0xffdf8639))
    ) }
    private val cricket by lazy { Sample("204", "Cricket Zone", "CZ", "English", "Sports", "Cricket Central", colors(0xff185b40, 0xff54a66b)) }
    private val science by lazy { Sample("", "Gyan Science", "GS", "Hindi", "Science", "Science Today", colors(0xff205286, 0xff55a3d0)) }
    private fun d(v: Int) = mobileDp(v)
    private fun label(s: String, size: Int, color: Int = white, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size.toFloat(); setTextColor(color); includeFontPadding = false
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    private fun eyebrow(s: String) = label(s, 10, pale, true).apply { letterSpacing = .12f }
    private fun box(fill: Int = surface, radius: Int = 14, stroke: Int = border) = rr(fill, d(radius), stroke, d(1).coerceAtLeast(1))
    private fun gradient(c: IntArray, radius: Int = 14) = GradientDrawable(GradientDrawable.Orientation.TL_BR, c).apply { cornerRadius = d(radius).toFloat() }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    private fun lp(w: Int = -1, h: Int = -2, top: Int = 0) = LinearLayout.LayoutParams(if (w < 0) w else d(w), if (h < 0) h else d(h)).apply { topMargin = d(top) }
    private fun pad(v: View, l: Int, t: Int, r: Int, b: Int) = v.setPadding(d(l), d(t), d(r), d(b))
    private fun preview() = Toast.makeText(this, "Sample preview", Toast.LENGTH_SHORT).show()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = bg; window.navigationBarColor = bg
        tab = state?.getInt("tab") ?: 0; language = state?.getString("language") ?: "Hindi"
        category = state?.getString("category") ?: "Action"; day = state?.getInt("day") ?: 0
        reminders.addAll(state?.getStringArrayList("reminders") ?: emptyList())
        content = FrameLayout(this); nav = row()
        setContentView(column().apply {
            setBackgroundColor(bg); addView(topBar(), lp(h = 64)); addView(content, LinearLayout.LayoutParams(-1, 0, 1f)); addView(nav, lp(h = 68))
        })
        render()
    }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out); out.putInt("tab", tab); out.putString("language", language); out.putString("category", category)
        out.putInt("day", day); out.putStringArrayList("reminders", ArrayList(reminders))
    }
    private fun iconButton(res: Int, description: String, action: () -> Unit): View = FrameLayout(this).apply {
        background = box(0xff111824.toInt(), 24); contentDescription = description
        addView(ImageView(context).apply { setImageResource(res); setColorFilter(white) }, FrameLayout.LayoutParams(d(19), d(19), Gravity.CENTER))
        setOnClickListener { action() }
    }
    private fun topBar() = row().apply {
        pad(this, 20, 0, 20, 0)
        addView(FrameLayout(context).apply { background = box(0xff2563eb.toInt(), 10, 0xff2563eb.toInt()); addView(label("V", 19, white, true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1)) }, lp(34, 34))
        addView(label("Vistaar", 20, white, true), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(10) })
        addView(iconButton(R.drawable.ic_search, "Search") { startActivity(Intent(this@MobileShellActivity, SearchActivity::class.java)) }, lp(40, 40))
        addView(iconButton(R.drawable.ic_profile, "Profile") { startActivity(Intent(this@MobileShellActivity, SettingsActivity::class.java)) }, lp(40, 40).apply { marginStart = d(9) })
    }
    private fun renderNav() {
        nav.removeAllViews(); nav.setBackgroundColor(0xff0b111b.toInt())
        val names = listOf("Home", "JioTV", "TV", "Guide", "More")
        val symbols = listOf("⌂", "▣", "▱", "▤", "•••")
        names.forEachIndexed { i, name ->
            val active = i == tab
            nav.addView(column().apply {
                gravity = Gravity.CENTER
                addView(label(symbols[i], 23, if (active) blue else muted, true).apply { gravity = Gravity.CENTER }, lp(h = 27))
                addView(label(name, 10, if (active) pale else muted, active).apply { gravity = Gravity.CENTER }, lp(h = 16))
                addView(View(context).apply { background = rr(if (active) blue else Color.TRANSPARENT, d(2)) }, lp(18, 3, 3))
                contentDescription = name; setOnClickListener { if (tab != i) { tab = i; render() } }
            }, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }
    private fun render() {
        renderNav(); content.removeAllViews()
        val body = column().apply { pad(this, 20, 16, 20, 28) }
        when (tab) { 0 -> home(body); 1 -> jio(body); 2 -> tv(body); 3 -> guide(body); else -> more(body) }
        content.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; isFillViewport = true; addView(body) }, FrameLayout.LayoutParams(-1, -1))
    }
    private fun heading(body: LinearLayout, eye: String, title: String, subtitle: String, pill: String? = null, pillColor: Int = pale) {
        body.addView(row().apply {
            addView(column().apply {
                addView(eyebrow(eye)); addView(label(title, 29, white, true), lp(top = 6)); addView(label(subtitle, 13, muted), lp(top = 5))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (pill != null) addView(label(pill, 10, pillColor, true).apply { gravity = Gravity.CENTER; pad(this, 11, 7, 11, 7); background = box(0xff101a25.toInt(), 20, pillColor) })
        }, lp())
    }
    private fun section(body: LinearLayout, title: String, link: String) {
        body.addView(row().apply {
            addView(label(title, 18, white, true), LinearLayout.LayoutParams(0, -2, 1f))
            addView(label(link, 12, pale, true).apply { setOnClickListener { tab = if (link == "All channels") 1 else 4; render() } })
        }, lp(top = 25))
    }
    private fun liveBadge() = label("●  LIVE", 9, white, true).apply { pad(this, 7, 4, 7, 4); background = rr(red, d(5)) }
    private fun monogram(s: String) = label(s, 17, white, true).apply { gravity = Gravity.CENTER; background = rr(0xb9161a22.toInt(), d(12)) }
    private fun progress() = FrameLayout(this).apply {
        background = rr(0xff2a3442.toInt(), d(2)); addView(View(context).apply { background = rr(blue, d(2)) }, FrameLayout.LayoutParams(d(110), -1))
    }
    private inner class Rings : View(this@MobileShellActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = d(1).toFloat(); color = 0x26ffffff }
        override fun onDraw(c: Canvas) { super.onDraw(c); for (r in 1..4) c.drawCircle(width * .90f, height * .36f, d(32 + r * 25).toFloat(), paint) }
    }
    private fun home(body: LinearLayout) {
        heading(body, "GOOD EVENING", "Welcome home", "Something great is on right now")
        body.addView(FrameLayout(this).apply {
            background = gradient(colors(0xff382019, 0xffa85625), 18); clipToOutline = true
            addView(Rings(), FrameLayout.LayoutParams(-1, -1))
            addView(label("●  LIVE NOW", 10, white, true).apply { pad(this, 9, 6, 9, 6); background = rr(0x99221b1c.toInt(), d(20)) }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(d(16), d(16), 0, 0) })
            addView(column().apply {
                addView(label("CONTINUE WATCHING", 10, 0xffffc6a2.toInt(), true).apply { letterSpacing = .1f })
                addView(label("Sunrise News", 24, white, true), lp(top = 7)); addView(label("Morning Headlines · 18 min left", 12, 0xffe6cec2.toInt()), lp(top = 5))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(d(16), 0, 0, d(23)) })
            addView(playCircle(), FrameLayout.LayoutParams(d(44), d(44), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, d(16), d(22)) })
            addView(progress(), FrameLayout.LayoutParams(-1, d(3), Gravity.BOTTOM)); setOnClickListener { preview() }
        }, lp(h = 186, top = 22))
        section(body, "Recently watched", "See all"); tiles(body, listOf(channels[0], channels[1], channels[2], cricket), setOf("SN"))
        section(body, "Your favourites", "See all"); tiles(body, listOf(channels[3], science, channels[4]), setOf("LS"))
        section(body, "Browse by language", "All channels")
    }
    private fun tiles(body: LinearLayout, items: List<Sample>, live: Set<String>) {
        body.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row().apply {
                items.forEach { c -> addView(column().apply {
                    addView(FrameLayout(context).apply {
                        background = gradient(c.colors); addView(monogram(c.mono), FrameLayout.LayoutParams(d(47), d(47), Gravity.CENTER))
                        if (c.mono in live) addView(liveBadge(), FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(d(7), d(7), 0, 0) })
                    }, lp(h = 100)); addView(label(c.name, 12, white, true).apply { maxLines = 1 }, lp(top = 8)); addView(label(c.show, 11, muted).apply { maxLines = 1 }, lp(top = 4)); setOnClickListener { preview() }
                }, lp(100).apply { marginEnd = d(12) }) }
            })
        }, lp(top = 14))
    }
    private fun chips(body: LinearLayout, values: List<String>, selected: String, action: (String) -> Unit, solid: Boolean = false) {
        body.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(row().apply {
                values.forEach { value ->
                    val active = value == selected
                    addView(label(if (solid && value == "Action") "Action  04" else value, 13, if (active && solid) bg else if (active) pale else muted, active).apply {
                        pad(this, 15, 10, 15, 10); background = box(if (active && solid) 0xff9bc6ff.toInt() else if (active) 0xff142945.toInt() else surface, 20, if (active) blue else border)
                        setOnClickListener { action(value) }
                    }, lp().apply { width = -2; marginEnd = d(8) })
                }
            })
        }, lp(top = 20))
    }
    private fun jio(body: LinearLayout) {
        heading(body, "YOUR ENTERTAINMENT", "JioTV", "Live channels and programmes", "PREVIEW")
        chips(body, listOf("All", "Hindi", "English", "Tamil", "Telugu"), language, { language = it; render() })
        channels.filter { language == "All" || it.language == language }.forEach { c ->
            body.addView(column().apply {
                background = box(); pad(this, 13, 13, 13, 13)
                addView(row().apply {
                    addView(label(c.mono, 15, white, true).apply { gravity = Gravity.CENTER; background = gradient(c.colors, 10) }, lp(48, 48))
                    addView(column().apply { addView(label("${c.number}  ${c.name}", 14, white, true)); addView(label("${c.language} · ${c.genre} · ${c.show}", 11, muted).apply { maxLines = 1 }, lp(top = 6)) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(12) })
                    addView(label("● LIVE", 10, red, true))
                }); addView(progress(), lp(h = 3, top = 12)); setOnClickListener { preview() }
            }, lp(top = 10))
        }
        body.addView(column().apply {
            background = box(); pad(this, 16, 16, 16, 16)
            addView(label("Sample channel previews. Sign in with your own Jio number to access channels included in your plan.", 13, muted).apply { setLineSpacing(d(3).toFloat(), 1f) })
            addView(label("Sign in to Jio", 12, white, true).apply { pad(this, 16, 10, 16, 10); background = rr(0xff2563eb.toInt(), d(20)); setOnClickListener { startActivity(Intent(this@MobileShellActivity, LoginActivity::class.java).putExtra("add", true)) } }, lp(top = 14).apply { width = -2 })
        }, lp(top = 16))
    }
    private fun playCircle() = label("▶", 14, bg, true).apply { gravity = Gravity.CENTER; background = rr(white, d(30)); contentDescription = "Play"; setOnClickListener { preview() } }
    private data class Film(val badge: String, val art: String, val tag: String, val title: String, val meta: String, val colors: IntArray)
    private fun tv(body: LinearLayout) {
        heading(body, "FREE TO WATCH · HANDPICKED FOR YOU", "Explore TV", "Find your next favourite story", "FREE", 0xff6ed2a0.toInt())
        chips(body, listOf("Action", "Drama", "Comedy", "Family"), category, { category = it; render() }, true)
        if (category != "Action") return
        body.addView(FrameLayout(this).apply {
            background = gradient(colors(0xff22191a, 0xff77401f), 18); clipToOutline = true; addView(Rings(), FrameLayout.LayoutParams(-1, -1))
            addView(column().apply {
                addView(label("ACTION SPOTLIGHT · NEW", 10, 0xffffc499.toInt(), true).apply { letterSpacing = .08f })
                addView(label("SHADOW", 32, white, true), lp(top = 13)); addView(label("One city. No way out.", 13, white), lp(top = 5)); addView(label("Action · Hindi · 2h 04m", 11, 0xffd9c0b4.toInt()), lp(top = 9))
                addView(label("▶  Watch now", 12, bg, true).apply { pad(this, 15, 10, 15, 10); background = rr(white, d(20)); setOnClickListener { preview() } }, lp(top = 20).apply { width = -2 })
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(d(18), 0, 0, d(18)) })
            addView(label("01 / 04", 11, white, true), FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, d(18), d(24)) })
        }, lp(h = 238, top = 18))
        body.addView(row().apply { addView(column().apply { addView(eyebrow("CURATED FOR YOU")); addView(label("Action picks", 19, white, true), lp(top = 6)) }, LinearLayout.LayoutParams(0, -2, 1f)); addView(label("04 TITLES", 10, muted, true)) }, lp(top = 26))
        val films = listOf(
            Film("NEW", "SHADOW", "One city. No way out.", "Shadow Protocol", "Action · Hindi · 2h 04m", colors(0xff382122, 0xff9c542e)),
            Film("TOP PICK", "ROGUE", "Trust is the first casualty.", "Rogue Run", "Action thriller · Tamil · 1h 52m", colors(0xff172b3a, 0xff476675)),
            Film("4K", "STEEL", "The final frontier fights back.", "Steel", "", colors(0xff252e3b, 0xff617285)),
            Film("ADRENALINE", "REDLINE", "The clock is running.", "Redline", "", colors(0xff4d2221, 0xffa43c31))
        )
        films.chunked(2).forEach { pair -> body.addView(row().apply {
            gravity = Gravity.TOP
            pair.forEachIndexed { index, film -> addView(column().apply {
                addView(FrameLayout(context).apply {
                    background = gradient(film.colors); addView(label(film.badge, 9, white, true).apply { pad(this, 7, 5, 7, 5); background = rr(0x99212930.toInt(), d(5)) }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(d(12), d(12), 0, 0) })
                    addView(column().apply { addView(label(film.art, 21, white, true)); addView(label(film.tag, 11, 0xffe5d7d0.toInt()), lp(top = 5)) }, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(d(12), 0, d(38), d(22)) })
                    addView(playCircle(), FrameLayout.LayoutParams(d(34), d(34), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, d(10), d(12)) })
                }, lp(h = 170)); addView(label(film.title, 13, white, true), lp(top = 9)); if (film.meta.isNotEmpty()) addView(label(film.meta, 10, muted), lp(top = 5))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { if (index > 0) marginStart = d(12) }) }
        }, lp(top = 15)) }
    }
    private data class Programme(val time: String, val title: String, val detail: String, val live: Boolean = false)
    private fun guide(body: LinearLayout) {
        heading(body, "YOUR CHANNELS, IN REAL TIME", "TV Guide", "Fri, 18 Dec · Individual channel schedules", "●  ON AIR", red)
        val results = column()
        val search = EditText(this).apply {
            hint = "Search shows or channels"; setSingleLine(); textSize = 13f; setTextColor(white); setHintTextColor(muted)
            background = box(); pad(this, 15, 0, 15, 0); setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0)
            compoundDrawablePadding = d(11); compoundDrawables[0]?.setTint(muted); setText(query)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { query = s.toString(); guideResults(results) }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        body.addView(search, lp(h = 48, top = 20))
        body.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row().apply {
                listOf("Today" to "18 Dec", "Tomorrow" to "19 Dec", "Sun" to "20 Dec", "Mon" to "21 Dec", "Tue" to "22 Dec").forEachIndexed { i, pair ->
                    addView(column().apply {
                        gravity = Gravity.CENTER; background = box(if (day == i) 0xff142945.toInt() else surface, 12, if (day == i) blue else border)
                        addView(label(pair.first, 11, if (day == i) pale else muted, true)); addView(label(pair.second, 13, white, true), lp(top = 6).apply { width = -2 })
                        setOnClickListener { day = i; render() }
                    }, lp(78, 62).apply { marginEnd = d(8) })
                }
            })
        }, lp(top = 14))
        body.addView(row().apply {
            addView(label("8 channels · Schedule shown in local time", 11, muted), LinearLayout.LayoutParams(0, -2, 1f))
            addView(label("● Live now", 10, red, true).apply { pad(this, 9, 6, 9, 6); background = box(surface, 20) })
        }, lp(top = 20))
        body.addView(results, lp(top = 13)); guideResults(results)
    }
    private fun guideResults(results: LinearLayout) {
        results.removeAllViews()
        if (day != 0) return
        val shows = listOf(
            Programme("10:30–11:30", "India First", "Scheduled · 11:30 end"),
            Programme("11:30–12:30", "Morning Headlines", "Now · Ends at 12:30", true),
            Programme("12:30–13:00", "Market Watch", "Scheduled · 13:00 end"),
            Programme("13:00–14:00", "The Newsroom", "Scheduled · 14:00 end"),
            Programme("14:00–15:00", "India at 2", "Scheduled · 15:00 end")
        )
        listOf(channels[0] to shows, cricket to listOf(Programme("10:30–11:30", "Cricket Central", "Scheduled · 11:30 end"))).forEach { (channel, programmes) ->
            val matching = if (query.isBlank() || channel.name.contains(query, true) || channel.number.contains(query, true)) programmes else programmes.filter { it.title.contains(query, true) }
            if (matching.isEmpty()) return@forEach
            results.addView(column().apply {
                background = box(); clipToOutline = true
                addView(row().apply {
                    pad(this, 13, 13, 13, 13)
                    addView(label(channel.mono, 14, white, true).apply { gravity = Gravity.CENTER; background = gradient(channel.colors, 10) }, lp(43, 43))
                    addView(column().apply { addView(label("${channel.number}  ${channel.name}", 14, white, true)); addView(label("${channel.language} · ${channel.genre}", 11, muted), lp(top = 5)) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(11) })
                    addView(label("● LIVE", 10, red, true))
                })
                matching.forEach { programme ->
                    val key = "${channel.number}:${programme.title}"
                    addView(row().apply {
                        background = rr(if (programme.live) 0xff192c46.toInt() else surface, 0)
                        addView(View(context).apply { setBackgroundColor(if (programme.live) blue else Color.TRANSPARENT) }, lp(3, 62))
                        addView(label(programme.time, 10, muted).apply { gravity = Gravity.CENTER; maxLines = 1 }, lp(88))
                        addView(column().apply {
                            addView(row().apply { addView(label(programme.title, 12, white, true).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f)); if (programme.live) addView(label("● LIVE", 9, red, true)) })
                            addView(label(programme.detail, 10, muted), lp(top = 5))
                        }, LinearLayout.LayoutParams(0, -2, 1f))
                        addView(ImageView(context).apply {
                            setImageResource(R.drawable.ic_reminder); setColorFilter(if (key in reminders) blue else muted); contentDescription = if (key in reminders) "Remove reminder for ${programme.title}" else "Set reminder for ${programme.title}"
                            pad(this, 11, 11, 11, 11)
                            setOnClickListener {
                                if (!reminders.add(key)) reminders.remove(key)
                                setColorFilter(if (key in reminders) blue else muted)
                                contentDescription = if (key in reminders) "Remove reminder for ${programme.title}" else "Set reminder for ${programme.title}"
                                Toast.makeText(this@MobileShellActivity, if (key in reminders) "Reminder selected for sample programme" else "Reminder removed", Toast.LENGTH_SHORT).show()
                            }
                        }, lp(44, 44))
                    }, lp())
                }
            }, lp(top = if (results.childCount == 0) 0 else 12))
        }
    }
    private fun more(body: LinearLayout) {
        heading(body, "VISTAAR", "More", "Your app settings")
        listOf("Settings" to SettingsActivity::class.java, "Favourites" to FavoritesActivity::class.java).forEach { (name, target) ->
            body.addView(label(name, 15, white, true).apply { pad(this, 16, 18, 16, 18); background = box(); setOnClickListener { startActivity(Intent(this@MobileShellActivity, target)) } }, lp(top = 12))
        }
    }
}
