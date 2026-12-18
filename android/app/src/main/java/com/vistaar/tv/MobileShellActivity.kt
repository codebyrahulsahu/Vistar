package com.vistaar.tv

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Phone shell backed by the same catalogue, Jio login, EPG and player as the TV screens. */
class MobileShellActivity : Activity() {
    private val bg = 0xff080c12.toInt(); private val surface = 0xff111824.toInt()
    private val border = 0xff253041.toInt(); private val blue = 0xff3b82f6.toInt()
    private val pale = 0xff8cbcff.toInt(); private val muted = 0xff8995a7.toInt()
    private val white = 0xfff5f7fb.toInt(); private val red = 0xffef4444.toInt()
    private var tab = 0; private var language = "All"; private var tvFilter = "Free TV"; private var day = 0
    private var query = ""; private var visibleGuide = 8; private var visibleChannels = 30
    private var pendingReminder: Pair<Channel, Program>? = null
    private lateinit var content: FrameLayout; private lateinit var nav: LinearLayout
    private var signIn: JioSignInPanel? = null
    private var active = false
    private var guideInitiallyEmpty = false
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private fun d(v: Int) = mobileDp(v)
    private fun label(s: String, size: Int, color: Int = white, bold: Boolean = false) = TextView(this).apply {
        text = s; textSize = size.toFloat(); setTextColor(color); includeFontPadding = false
        typeface = Typeface.create(if (bold) "sans-serif-medium" else "sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    private fun eyebrow(s: String) = label(s, 10, pale, true).apply { letterSpacing = .12f }
    private fun box(fill: Int = surface, radius: Int = 14, stroke: Int = border) = rr(fill, d(radius), stroke, d(1).coerceAtLeast(1))
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun lp(w: Int = -1, h: Int = -2, top: Int = 0) = LinearLayout.LayoutParams(if (w < 0) w else d(w), if (h < 0) h else d(h)).apply { topMargin = d(top) }
    private fun pad(v: View, l: Int, t: Int, r: Int, b: Int) = v.setPadding(d(l), d(t), d(r), d(b))
    private fun play(ch: Channel) { startActivity(Intent(this, PlayerActivity::class.java).putExtra("id", ch.id)) }
    private fun channelMeta(ch: Channel) = if (ch.id < 0) Free.catName(ch.lang) else listOf(langName(ch.lang), GENRES[ch.cat]).filterNotNull().joinToString(" · ")
    private fun logo(ch: Channel, size: Int = 52) = FrameLayout(this).apply {
        background = box(0xff192333.toInt(), 10)
        val initials = ch.name.split(' ').filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1).uppercase() }
        val fallback = label(initials, 15, white, true).apply { gravity = Gravity.CENTER }
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER; pad(this, 5, 5, 5, 5) }
        addView(fallback, FrameLayout.LayoutParams(-1, -1)); addView(image, FrameLayout.LayoutParams(-1, -1))
        Images.load(image, ch.logo) { fallback.visibility = if (it) View.GONE else View.VISIBLE }
        contentDescription = "${Catalog.label(ch)} logo"
    }
    override fun onCreate(state: Bundle?) {
        super.onCreate(state); Store.init(this); window.statusBarColor = bg; window.navigationBarColor = bg
        tab = state?.getInt("tab") ?: 0; language = state?.getString("language") ?: "All"
        tvFilter = state?.getString("tvFilter") ?: "Free TV"; day = state?.getInt("day") ?: 0
        content = FrameLayout(this); nav = row()
        setContentView(column().apply { setBackgroundColor(bg); addView(topBar(), lp(h = 64)); addView(content, LinearLayout.LayoutParams(-1, 0, 1f)); addView(nav, lp(h = 68)) })
        render()
    }
    override fun onResume() {
        super.onResume(); active = true
        Catalog.onChange = { if (active && (tab == 0 || (tab == 3 && Catalog.playableChannels().isNotEmpty() && guideInitiallyEmpty))) render() }
        Catalog.start(false); render()
    }
    override fun onPause() { active = false; Catalog.onChange = null; super.onPause() }
    override fun onDestroy() { signIn?.close(); super.onDestroy() }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("tab", tab); out.putString("language", language); out.putString("tvFilter", tvFilter); out.putInt("day", day) }
    private fun iconButton(res: Int, desc: String, action: () -> Unit) = FrameLayout(this).apply {
        background = box(); contentDescription = desc
        addView(ImageView(context).apply { setImageResource(res); setColorFilter(white) }, FrameLayout.LayoutParams(d(19), d(19), Gravity.CENTER)); setOnClickListener { action() }
    }
    private fun topBar() = row().apply {
        pad(this, 20, 0, 20, 0)
        addView(FrameLayout(context).apply { background = box(0xff2563eb.toInt(), 10, blue); addView(label("V", 19, white, true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1)) }, lp(34, 34))
        addView(label("Vistaar", 20, white, true), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(10) })
        addView(iconButton(R.drawable.ic_search, "Search") { startActivity(Intent(this@MobileShellActivity, SearchActivity::class.java)) }, lp(40, 40))
        addView(iconButton(R.drawable.ic_profile, "Profile") { startActivity(Intent(this@MobileShellActivity, SettingsActivity::class.java)) }, lp(40, 40).apply { marginStart = d(9) })
    }
    private fun renderNav() {
        nav.removeAllViews(); nav.setBackgroundColor(0xff0b111b.toInt())
        listOf("Home", "JioTV", "TV", "Guide", "More").forEachIndexed { i, name ->
            val on = i == tab
            nav.addView(column().apply {
                gravity = Gravity.CENTER; addView(label(listOf("⌂", "▣", "▱", "▤", "•••")[i], 23, if (on) blue else muted, true).apply { gravity = Gravity.CENTER }, lp(h = 27))
                addView(label(name, 10, if (on) pale else muted, on).apply { gravity = Gravity.CENTER }, lp(h = 16))
                addView(View(context).apply { background = rr(if (on) blue else Color.TRANSPARENT, d(2)) }, lp(18, 3, 3))
                contentDescription = name; setOnClickListener { if (tab != i) { tab = i; visibleGuide = 8; visibleChannels = 30; render() } }
            }, LinearLayout.LayoutParams(0, -1, 1f))
        }
    }
    private fun render() {
        renderNav(); content.removeAllViews(); signIn?.close(); signIn = null
        if (tab == 1 && !Store.loggedIn) {
            signIn = JioSignInPanel(this) { Catalog.start(true); render() }
            content.addView(signIn!!.view, FrameLayout.LayoutParams(-1, -1)); return
        }
        val body = column().apply { pad(this, 20, 16, 20, 28) }
        when (tab) { 0 -> home(body); 1 -> jio(body); 2 -> tv(body); 3 -> guide(body); else -> more(body) }
        content.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(body) }, FrameLayout.LayoutParams(-1, -1))
    }
    private fun heading(body: LinearLayout, eye: String, title: String, subtitle: String) {
        body.addView(column().apply { addView(eyebrow(eye)); addView(label(title, 29, white, true), lp(top = 6)); addView(label(subtitle, 13, muted), lp(top = 5)) })
    }
    private fun section(body: LinearLayout, title: String, link: String, action: () -> Unit) {
        body.addView(row().apply { addView(label(title, 18, white, true), LinearLayout.LayoutParams(0, -2, 1f)); addView(label(link, 12, pale, true).apply { setOnClickListener { action() } }) }, lp(top = 25))
    }
    private fun info(body: LinearLayout, s: String) { body.addView(label(s, 13, muted), lp(top = 14)) }
    private fun home(body: LinearLayout) {
        heading(body, "GOOD EVENING", "Welcome home", "Something great is on right now")
        val recent = Catalog.recents(); val favs = Catalog.favourites()
        val featured = recent.firstOrNull() ?: favs.firstOrNull() ?: Catalog.playableChannels().firstOrNull() ?: Catalog.freeChannels().firstOrNull()
        if (featured != null) {
            val show = label("Live TV", 13, muted)
            body.addView(row().apply {
                background = box(0xff3b241b.toInt(), 18, 0xff71422a.toInt()); pad(this, 18, 22, 18, 22)
                addView(logo(featured), lp(70, 70)); addView(column().apply {
                    addView(eyebrow("CONTINUE WATCHING")); addView(label(Catalog.label(featured), 19, white, true), lp(top = 8)); addView(show, lp(top = 6))
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(14) }); addView(label("▶", 17, bg, true).apply { gravity = Gravity.CENTER; background = rr(white, d(24)); setOnClickListener { play(featured) } }, lp(44, 44))
                setOnClickListener { play(featured) }
            }, lp(top = 22))
            Epg.load(featured.id) { shows -> Epg.now(shows)?.let { show.text = it.title } }
        } else info(body, if (Catalog.scanning) "Loading channels…" else "No channels available yet.")
        section(body, "Recently watched", "See all") { tab = 2; render() }; tiles(body, recent, "Watch a channel to see it here.")
        section(body, "Your favourites", "See all") { startActivity(Intent(this, FavoritesActivity::class.java)) }; tiles(body, favs, "Your favourite channels will appear here.")
        section(body, "Browse by language", "All channels") { tab = 1; render() }
    }
    private fun tiles(body: LinearLayout, channels: List<Channel>, empty: String) {
        if (channels.isEmpty()) { info(body, empty); return }
        body.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(row().apply {
                channels.forEach { ch -> addView(column().apply {
                    addView(logo(ch), lp(h = 100)); addView(label(Catalog.label(ch), 12, white, true).apply { maxLines = 1 }, lp(top = 8))
                    val subtitle = label(channelMeta(ch), 11, muted).apply { maxLines = 1 }; addView(subtitle, lp(top = 4))
                    Epg.load(ch.id) { shows -> Epg.now(shows)?.let { subtitle.text = it.title } }; setOnClickListener { play(ch) }
                }, lp(100).apply { marginEnd = d(12) }) }
            })
        }, lp(top = 14))
    }
    private fun chips(body: LinearLayout, values: List<String>, selected: String, action: (String) -> Unit) {
        body.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row().apply {
            values.forEach { value -> addView(label(value, 13, if (value == selected) pale else muted, value == selected).apply {
                pad(this, 15, 10, 15, 10); background = box(if (value == selected) 0xff142945.toInt() else surface, 20, if (value == selected) blue else border); setOnClickListener { action(value) }
            }, lp().apply { width = -2; marginEnd = d(8) }) }
        }) }, lp(top = 20))
    }
    private fun channelCard(ch: Channel): View = row().apply {
        background = box(); pad(this, 13, 13, 13, 13); addView(logo(ch), lp(48, 48))
        val show = label(channelMeta(ch), 11, muted).apply { maxLines = 2 }
        addView(column().apply { addView(label(Catalog.label(ch), 14, white, true)); addView(show, lp(top = 6)) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(12) })
        addView(label("▶", 16, pale)); setOnClickListener { play(ch) }
        Epg.cached(ch.id)?.let { shows -> Epg.now(shows)?.let { show.text = "${channelMeta(ch)} · ${it.title}" } }
    }
    private fun jio(body: LinearLayout) {
        heading(body, "YOUR ENTERTAINMENT", "JioTV", "Live channels and programmes")
        val channels = Catalog.playableChannels(); val languages = listOf("All") + channels.map { langName(it.lang) }.distinct().sorted()
        chips(body, languages, language) { language = it; visibleChannels = 30; render() }
        val filtered = channels.filter { language == "All" || langName(it.lang) == language }
        if (filtered.isEmpty()) info(body, if (Catalog.scanning) "Loading your Jio channels…" else Catalog.error ?: "No channels available for this account.")
        channelList(body, filtered)
    }
    private fun tv(body: LinearLayout) {
        heading(body, "FREE TO WATCH · HANDPICKED FOR YOU", "Explore TV", "Find your next favourite channel")
        chips(body, listOf("Free TV", "HD"), tvFilter) { tvFilter = it; visibleChannels = 30; render() }
        val channels = if (tvFilter == "HD") (Catalog.playableChannels() + Catalog.freeChannels()).filter { it.hd } else Catalog.freeChannels()
        if (channels.isEmpty()) info(body, "Loading channels…")
        channelList(body, channels)
    }
    private fun channelList(body: LinearLayout, channels: List<Channel>) {
        val list = column(); body.addView(list)
        fun append() {
            list.removeAllViews()
            channels.take(visibleChannels).forEach { list.addView(channelCard(it), lp(top = 10)) }
            if (visibleChannels < channels.size) list.addView(label("Show more channels", 13, pale, true).apply {
                gravity = Gravity.CENTER; pad(this, 12, 14, 12, 14); background = box(); setOnClickListener { visibleChannels += 30; append() }
            }, lp(top = 12))
        }
        append()
    }
    private fun guide(body: LinearLayout) {
        guideInitiallyEmpty = Catalog.playableChannels().isEmpty()
        val date = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(System.currentTimeMillis())
        heading(body, "YOUR CHANNELS, IN REAL TIME", "TV Guide", "$date · Individual channel schedules")
        if (!Store.loggedIn) {
            info(body, "Sign in to JioTV to see your channel schedules.")
            body.addView(label("Sign in to Jio", 13, white, true).apply { pad(this, 14, 12, 14, 12); background = box(blue, 20, blue); setOnClickListener { tab = 1; render() } }, lp(top = 16).apply { width = -2 })
            return
        }
        val results = column()
        body.addView(EditText(this).apply {
            hint = "Search shows or channels"; setSingleLine(); textSize = 13f; setTextColor(white); setHintTextColor(muted); background = box(); pad(this, 15, 0, 15, 0)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0); compoundDrawablePadding = d(11); compoundDrawables[0]?.setTint(muted); setText(query)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { query = s.toString(); visibleGuide = 8; guideResults(results) }
                override fun afterTextChanged(s: Editable?) {}
            })
        }, lp(h = 48, top = 20))
        body.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(row().apply {
                (0..4).forEach { i ->
                    val calendar = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, i) }
                    val dayName = when (i) { 0 -> "Today"; 1 -> "Tomorrow"; else -> SimpleDateFormat("EEE", Locale.getDefault()).format(calendar.time) }
                    val dateText = SimpleDateFormat("d MMM", Locale.getDefault()).format(calendar.time)
                    addView(column().apply {
                        gravity = Gravity.CENTER; background = box(if (day == i) 0xff142945.toInt() else surface, 12, if (day == i) blue else border)
                        addView(label(dayName, 11, if (day == i) pale else muted, true)); addView(label(dateText, 13, white, true), lp(top = 6).apply { width = -2 })
                        setOnClickListener { day = i; visibleGuide = 8; render() }
                    }, lp(78, 62).apply { marginEnd = d(8) })
                }
            })
        }, lp(top = 14))
        body.addView(label("${Catalog.playableChannels().size} channels · Schedule shown in local time", 11, muted), lp(top = 20))
        body.addView(results, lp(top = 13)); guideResults(results)
    }
    private fun guideResults(results: LinearLayout) {
        results.removeAllViews()
        val search = query.trim()
        val channels = Catalog.playableChannels().filter { search.isEmpty() || Catalog.label(it).contains(search, true) || Catalog.numberOf(it.id).toString().contains(search) }
        if (channels.isEmpty()) { info(results, if (Catalog.scanning) "Loading your Jio channels…" else "No matching channels."); return }
        val requestedDay = day
        channels.take(visibleGuide).forEach { ch ->
            val card = column().apply { background = box(); clipToOutline = true }
            card.addView(row().apply {
                pad(this, 13, 13, 13, 13); addView(logo(ch), lp(43, 43))
                addView(column().apply { addView(label("${Catalog.numberOf(ch.id)}  ${Catalog.label(ch)}", 14, white, true)); addView(label(channelMeta(ch), 11, muted), lp(top = 5)) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = d(11) })
                setOnClickListener { play(ch) }
            })
            val programmeArea = column(); card.addView(programmeArea); results.addView(card, lp(top = if (results.childCount == 0) 0 else 12))
            programmeArea.addView(label("Loading schedule…", 11, muted).apply { pad(this, 16, 10, 16, 16) })
            Epg.load(ch.id, requestedDay) { shows ->
                if (requestedDay == day && card.parent === results) {
                    programmeArea.removeAllViews()
                    if (shows.isEmpty()) programmeArea.addView(label("No schedule available", 11, muted).apply { pad(this, 16, 10, 16, 16) })
                    shows.sortedBy { it.start }.forEach { programmeArea.addView(programmeRow(ch, it)) }
                }
            }
        }
        if (channels.size > visibleGuide) results.addView(label("Show more channels", 13, pale, true).apply {
            gravity = Gravity.CENTER; pad(this, 12, 14, 12, 14); background = box(); setOnClickListener { visibleGuide += 8; guideResults(results) }
        }, lp(top = 12))
    }
    private fun programmeRow(ch: Channel, programme: Program): View {
        val now = System.currentTimeMillis(); val live = now >= programme.start && now < programme.end
        return row().apply {
            background = rr(if (live) 0xff192c46.toInt() else surface, 0)
            addView(View(context).apply { setBackgroundColor(if (live) blue else Color.TRANSPARENT) }, lp(3, 62))
            addView(label("${timeFormat.format(programme.start)}–${timeFormat.format(programme.end)}", 10, muted).apply { gravity = Gravity.CENTER }, lp(88))
            addView(column().apply {
                addView(label(programme.title + if (live) "  ● LIVE" else "", 12, white, true).apply { maxLines = 2 })
                addView(label(if (live) "Now · Ends at ${timeFormat.format(programme.end)}" else "${if (programme.start > now) "Scheduled" else "Ended"} · ${timeFormat.format(programme.end)} end", 10, muted), lp(top = 5))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            val bell = ImageView(context).apply {
                setImageResource(R.drawable.ic_reminder); setColorFilter(if (ShowReminders.contains(context, ch.id, programme.start)) blue else muted)
                contentDescription = "Toggle reminder for ${programme.title}"; pad(this, 11, 11, 11, 11)
                setOnClickListener { toggleReminder(ch, programme, this) }
            }
            addView(bell, lp(44, 44)); setOnClickListener { if (live) play(ch) }
        }
    }
    private fun toggleReminder(ch: Channel, programme: Program, icon: ImageView) {
        if (ShowReminders.contains(this, ch.id, programme.start)) {
            ShowReminders.cancel(this, ch.id, programme.start); icon.setColorFilter(muted); return
        }
        if (programme.start <= System.currentTimeMillis()) { Toast.makeText(this, "Reminders are available for upcoming shows", Toast.LENGTH_SHORT).show(); return }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingReminder = ch to programme; requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 821); return
        }
        if (ShowReminders.schedule(this, ch.id, Catalog.label(ch), programme)) { icon.setColorFilter(blue); Toast.makeText(this, "Reminder set", Toast.LENGTH_SHORT).show() }
        else Toast.makeText(this, "Unable to set reminder", Toast.LENGTH_SHORT).show()
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 821) {
            val pending = pendingReminder; pendingReminder = null
            if (pending != null && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                if (ShowReminders.schedule(this, pending.first.id, Catalog.label(pending.first), pending.second)) Toast.makeText(this, "Reminder set", Toast.LENGTH_SHORT).show()
                render()
            } else Toast.makeText(this, "Notification permission is required for reminders", Toast.LENGTH_SHORT).show()
        }
    }
    private fun more(body: LinearLayout) {
        heading(body, "VISTAAR", "More", "Your app settings")
        listOf("Settings" to SettingsActivity::class.java, "Favourites" to FavoritesActivity::class.java).forEach { (name, target) ->
            body.addView(label(name, 15, white, true).apply { pad(this, 16, 18, 16, 18); background = box(); setOnClickListener { startActivity(Intent(this@MobileShellActivity, target)) } }, lp(top = 12))
        }
    }
}
