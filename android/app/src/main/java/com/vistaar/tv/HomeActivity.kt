package com.vistaar.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.OrientationEventListener
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Home: a hero for what you watched last (or your first favourite), then rows of channels. */
class HomeActivity : Activity() {
    companion object {
        internal const val EXTRA_SELECT_CHANNEL = "vistaar.home.select.channel"
        internal const val EXTRA_SELECT_CHANNELS = "vistaar.home.select.channels"
        // Survive this Activity being torn down while PlayerActivity is in front (common on low-memory TVs), unlike
        // an instance field: Section itself can't survive that (its Views die with the Activity), so a plain Int row
        // key stands in for it -- RECENT, FAVS, or the genre key (GENRES) of a category row -- so Back can prefer the
        // row the channel was actually opened from instead of landing on "Recently watched" just because it's first.
        private const val HOME_FULLSCREEN = 876
        private const val RECENT = -1
        private const val FAVS = -2
        private var lastPlayedId: Long? = null
        private var lastPlayedRow: Int? = null
    }

    private class Section(val box: LinearLayout, val title: TextView, val adapter: StripAdapter, val strip: RecyclerView) { var rowKey = 0; var all: List<Channel> = emptyList(); var seeAll: View? = null }

    private val phone get() = portraitMode
    private lateinit var header: Header
    private lateinit var scroll: ScrollView
    private lateinit var backdrop: ArtView
    private lateinit var hero: LinearLayout
    private lateinit var skeleton: LinearLayout
    private lateinit var heroLogo: LogoBox
    private lateinit var heroName: TextView
    private lateinit var heroNum: TextView
    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var heroUntil: TextView
    private lateinit var heroDesc: TextView
    private lateinit var heroStart: TextView
    private lateinit var heroEnd: TextView
    private lateinit var heroBar: Bar
    private lateinit var recent: Section
    private lateinit var favs: Section
    private val catRows = ArrayList<Section>()
    private lateinit var column: LinearLayout
    private lateinit var newCatRow: () -> Section
    private var heroCh: Channel? = null
    private var homeActiveList: List<Channel> = emptyList()
    private var pendingHomeChannel: Long? = null
    private var pendingHomeList: List<Long> = emptyList()
    private val homePlayerLazy = lazy { HomeInlinePlayer(this, { openHomeFullscreen() }, { stepHomeChannel(-1) }, { stepHomeChannel(1) }, { selectNumberedChannel(it) }) }
    private fun selectNumberedChannel(ch: Channel) {
        val currentList = homeActiveList.ifEmpty { homePool() }
        if (currentList.none { it.id == ch.id }) homeActiveList = Catalog.numberedChannels()
        else homeActiveList = currentList
        Catalog.pushRecent(ch.id); SelectedChannel.id = ch.id; heroCh = ch; bindHero(ch); refreshRows()
    }
    private fun stepHomeChannel(direction: Int) {
        val list = homeActiveList.ifEmpty { homePool() }
        val index = list.indexOfFirst { it.id == heroCh?.id }
        if (index < 0 || list.isEmpty()) return
        val ch = list[(index + direction + list.size) % list.size]
        Catalog.pushRecent(ch.id); heroCh = ch; bindHero(ch); refreshRows()
    }
    private val homePlayer by homePlayerLazy
    private var homeForeground = false
    private var homeRotationArmed = false
    private var homeFullscreenOpen = false
    private var homeProgram: Program? = null
    private val homeUi = Handler(Looper.getMainLooper())
    private val homeProgressTick = object : Runnable {
        override fun run() {
            if (!homeForeground) return
            homeProgram?.let { show ->
                val now = System.currentTimeMillis()
                if (now in show.start until show.end) {
                    val fraction = (now - show.start).toFloat() / (show.end - show.start).coerceAtLeast(1)
                    homePlayer.setProgress(fraction); heroBar.progress = fraction
                    heroUntil.text = "Until ${fmt(show.end)}  ·  ${((show.end - now) / 60_000).coerceAtLeast(0)} min left"
                }
            }
            homeUi.postDelayed(this, 30_000)
        }
    }
    private val homeOrientation by lazy {
        object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                if (isPhysicalPortrait(orientation)) homeRotationArmed = true
                else if (isPhysicalLandscape(orientation) && homeRotationArmed && homeForeground && !homeFullscreenOpen && homePlayer.isPlaying()) {
                    homeRotationArmed = false; openHomeFullscreen()
                }
            }
        }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Store.init(this)
        if (!Store.hasAccess) return goLogin()
        pendingHomeChannel = b?.takeIf { it.containsKey(EXTRA_SELECT_CHANNEL) }?.getLong(EXTRA_SELECT_CHANNEL)
        pendingHomeList = b?.getLongArray(EXTRA_SELECT_CHANNELS)?.toList().orEmpty()
        receiveHomeSelection(intent)
        header = Header(this, HomeActivity::class.java)
        backdrop = ArtView(this)

        // ---- hero
        heroLogo = LogoBox(this, 56, 14)
        heroName = txt("", 22, N.TEXT, 500); heroNum = txt("", 22, N.MUTED, mono = true)
        heroTitle = txt("", 80, N.TEXT, 600).apply { letterSpacing = -0.025f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.05f) }
        heroSub = txt("", 28, N.TEXT2, 500)
        heroUntil = txt("", 22, N.TEXT, 600)
        heroDesc = txt("", 24, N.TEXT2).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.3f) }
        heroStart = txt("", 18, N.MUTED, mono = true); heroEnd = txt("", 18, N.MUTED, mono = true)
        heroBar = Bar(this, px(3))
        val guideBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER; focusSkin(px(14), N.FILL, 1.06f); setPadding(px(32), 0, px(32), 0)
            addView(icon(R.drawable.ic_guide, 24, N.TEXT, "p"), LinearLayout.LayoutParams(px(24), px(24)))
            addView(txt("Guide", 24, N.TEXT, 500, tag = "p"), LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(14) })
            setOnClickListener { goTo(GuideActivity::class.java) }
        }
        hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; noClip()
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(heroLogo, LinearLayout.LayoutParams(px(56), px(56)))
                addView(heroName, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(16) })
                addView(heroNum, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(16) })
            })
            addView(heroTitle, LinearLayout.LayoutParams(px(900), -2).apply { topMargin = px(22) })
            addView(heroSub, LinearLayout.LayoutParams(px(900), -2).apply { topMargin = px(8) })
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(if (phone) mobileBadge() else liveBadge()); addView(heroUntil, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(16) })
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(22) })
            addView(heroDesc, LinearLayout.LayoutParams(px(760), -2).apply { topMargin = px(22) })
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(heroStart); addView(heroBar, LinearLayout.LayoutParams(px(400), px(6)).apply { setMargins(px(20), 0, px(20), 0) }); addView(heroEnd)
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(22) })
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; noClip()
                if (Store.loggedIn) addView(guideBtn, LinearLayout.LayoutParams(-2, px(68)))
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(32) })
        }

        // loading skeleton (shown until the first playable channel is known)
        skeleton = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(View(context).apply { background = rr(N.SURFACE, px(14)) }, LinearLayout.LayoutParams(px(420), px(56)))
            addView(View(context).apply { background = rr(N.SURFACE, px(14)) }, LinearLayout.LayoutParams(px(820), px(84)).apply { topMargin = px(28) })
            addView(View(context).apply { background = rr(N.SURFACE, px(10)) }, LinearLayout.LayoutParams(px(560), px(34)).apply { topMargin = px(24) })
            addView(LinearLayout(context).apply {
                (0 until 5).forEach { addView(View(context).apply { background = rr(N.SURFACE, px(16)) }, LinearLayout.LayoutParams(px(400), px(225)).apply { marginEnd = px(32) }) }
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(120) })
        }

        // ---- rows
        fun section(tiles: Boolean): Section {
            lateinit var sec: Section
            val adapter = StripAdapter(this, tiles, { play(it, sec) }, { Catalog.toggleFav(it.id); refreshRows(true) }, mobileHome = phone)
            val title = if (phone) mobileText("", 15, bold = true) else txt("", 30, N.TEXT, 600)
            val stripView = strip(adapter, if (tiles) 250 else 262)
            val seeAll = if (phone && tiles) mobileText("See All", 12, N.TEXT2, true).apply {
                gravity = Gravity.CENTER; minHeight = mobileDp(44); setPadding(mobileDp(8), 0, mobileDp(5), 0)
                setOnClickListener {
                    val all = sec.all
                    if (all.isNotEmpty()) android.app.AlertDialog.Builder(this@HomeActivity).setTitle(sec.title.text)
                        .setItems(all.map { Catalog.label(it) }.toTypedArray()) { _, i -> play(all[i], sec) }.show()
                }
            } else null
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; noClip()
                if (phone) addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL; setPadding(mobileDp(14), 0, mobileDp(12), 0)
                    addView(title, LinearLayout.LayoutParams(0, -2, 1f)); seeAll?.let { addView(it) }
                }) else addView(title, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(96) })
                addView(stripView, LinearLayout.LayoutParams(-1, if (phone) mobileDp(104) else -2).apply { topMargin = if (phone) mobileDp(2) else px(12) })
            }
            sec = Section(box, title, adapter, stripView).apply { this.seeAll = seeAll }
            return sec
        }
        recent = section(false); favs = section(true)
        newCatRow = { section(true) }

        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; noClip(); setPadding(0, px(218), 0, px(80))
            addView(FrameLayout(context).apply { noClip(); addView(hero); addView(skeleton); if (phone) setPadding(mobileDp(14), 0, mobileDp(14), 0) else setPadding(px(96), 0, 0, 0) },
                LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(96) })
            listOf(recent, favs).forEach { addView(it.box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(28) }) }
        }
        fun dp(value: Int) = mobileDp(value)
        val mobileBar = if (phone) mobileNav(HomeActivity::class.java) { Catalog.start(true); refresh() } else null
        if (phone) {
            hero.addView(homePlayer.view, 0, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
            heroDesc.maxLines = 2
            heroLogo.layoutParams = (heroLogo.layoutParams as LinearLayout.LayoutParams).apply { width = dp(28); height = dp(28) }
            column.setPadding(0, dp(14), 0, dp(28))
            heroName.textSize = 14f; heroNum.textSize = 12f; heroUntil.textSize = 13f
            heroTitle.layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT
            heroTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32f)
            heroSub.layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT
            heroSub.textSize = 15f
            heroDesc.layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT
            heroDesc.textSize = 14f
        } else {
            hero.addView(homePlayer.view, 0, LinearLayout.LayoutParams(px(640), -2).apply { bottomMargin = px(24) })
        }

        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = phone; noClip(); isFillViewport = true; addView(column)
            viewTreeObserver.addOnScrollChangedListener {
                val a = (1f - scrollY / px(160).toFloat()).coerceIn(0f, 1f)
                header.view.alpha = a; header.view.visibility = if (a <= 0f) View.INVISIBLE else View.VISIBLE
            }
        }
        if (mobileBar != null) {
            setContentView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
                addView(mobileBar); addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
                addView(MobileTabBar(this@HomeActivity, HomeActivity::class.java), LinearLayout.LayoutParams(-1, mobileDp(72)).apply { setMargins(mobileDp(12), 0, mobileDp(12), mobileDp(6)) })
            })
            return
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(N.BG); noClip()
            addView(backdrop, FrameLayout.LayoutParams(-1, -1))
            addView(View(context).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xF007080A.toInt(), 0xB307080A.toInt(), 0x0007080A)) },
                FrameLayout.LayoutParams(-1, -1))
            addView(View(context).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x8C07080A.toInt(), 0x0007080A, 0x0007080A, N.BG)) },
                FrameLayout.LayoutParams(-1, -1))
            addView(scroll, FrameLayout.LayoutParams(-1, -1))
            addView(header.view, header.layoutParams())
        })
    }

    override fun onResume() {
        super.onResume()
        if (!Store.hasAccess) return
        if (!Store.langsDone) { startActivity(Intent(this, LanguageActivity::class.java).putExtra("first", true)); return } // first run: pick languages
        val fromTab = phone && isMobileTabIntent()
        Catalog.onChange = { refresh() }
        Catalog.start(false)
        refresh()
        homeForeground = true; homeFullscreenOpen = false; homePlayer.resume()
        homeUi.removeCallbacks(homeProgressTick); homeUi.post(homeProgressTick)
        if (phone && homeOrientation.canDetectOrientation()) homeOrientation.enable()
        val pending = lastPlayedId; val pendingRow = lastPlayedRow; lastPlayedId = null; lastPlayedRow = null
        if (!fromTab && (pending == null || !focusChannel(pending, pendingRow))) scroll.requestFocus()
        if (phone) resumeMobileTab(scroll)
    }

    override fun onPause() {
        homeForeground = false; homeUi.removeCallbacks(homeProgressTick)
        if (homePlayerLazy.isInitialized()) homePlayer.pause()
        if (phone) homeOrientation.disable()
        super.onPause(); Catalog.onChange = null
    }
    override fun onDestroy() { if (homePlayerLazy.isInitialized()) homePlayer.close(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == HOME_FULLSCREEN && data?.hasExtra("id") == true) {
            val id = data.getLongExtra("id", 0L)
            (Catalog.all + Catalog.freeChannels()).firstOrNull { it.id == id }?.let { heroCh = it; bindHero(it) }
        }
    }

    private fun openHomeFullscreen() {
        val ch = heroCh ?: return
        if (homeFullscreenOpen) return
        homeFullscreenOpen = true; homeRotationArmed = false
        val list = homeActiveList.ifEmpty { homePool() }
        val ids = (if (list.any { it.id == ch.id }) list else listOf(ch) + list).map { it.id }.distinct().toLongArray()
        startActivityForResult(Intent(this, PlayerActivity::class.java).putExtra("id", ch.id).putExtra("ids", ids)
            .putExtra("fullscreen", true).putExtra("inline_origin", true).putExtra("home_rotation", true), HOME_FULLSCREEN)
    }

    private fun receiveHomeSelection(source: Intent?) {
        if (source?.hasExtra(EXTRA_SELECT_CHANNEL) != true) return
        pendingHomeChannel = source.getLongExtra(EXTRA_SELECT_CHANNEL, 0L)
        pendingHomeList = source.getLongArrayExtra(EXTRA_SELECT_CHANNELS)?.toList().orEmpty()
        source.removeExtra(EXTRA_SELECT_CHANNEL); source.removeExtra(EXTRA_SELECT_CHANNELS)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingHomeChannel?.let { outState.putLong(EXTRA_SELECT_CHANNEL, it) }
        if (pendingHomeChannel != null) outState.putLongArray(EXTRA_SELECT_CHANNELS, pendingHomeList.toLongArray())
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(i: Intent?) {
        super.onNewIntent(i)
        if (i != null) { setIntent(i); receiveHomeSelection(i) }
        if (homeForeground && ::scroll.isInitialized && pendingHomeChannel != null) refresh()
        if (::scroll.isInitialized && !isMobileTabIntent()) { scroll.scrollTo(0, 0); scroll.requestFocus() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (scroll.scrollY > 0) { scroll.smoothScrollTo(0, 0); scroll.requestFocus() } else confirmExit() }

    private fun goLogin() { startActivity(Intent(this, SplashActivity::class.java)); finish() }

    private fun play(ch: Channel, from: Section? = null) {
        homeActiveList = from?.all?.takeIf { row -> row.any { it.id == ch.id } } ?: homePool()
        Catalog.pushRecent(ch.id); heroCh = ch; bindHero(ch); refreshRows()
        scroll.smoothScrollTo(0, 0)
    }

    /** Refocuses the row tile for channel [id], preferring the row keyed [preferredRow] (its own channel may also be in
     * "Recently watched", which would otherwise win just by being searched first), so Back from the player doesn't
     * reset focus to the hero. */
    private fun focusChannel(id: Long, preferredRow: Int?): Boolean {
        val rows = listOf(recent, favs) + catRows
        val ordered = if (preferredRow != null) rows.sortedByDescending { it.rowKey == preferredRow } else rows
        for (s in ordered) {
            val idx = s.adapter.items.indexOfFirst { it.id == id }
            if (idx < 0) continue
            val vh = s.strip.findViewHolderForAdapterPosition(idx)
            if (vh != null) vh.itemView.requestFocus()
            else { s.strip.scrollToPosition(idx); s.strip.post { s.strip.findViewHolderForAdapterPosition(idx)?.itemView?.requestFocus() } }
            return true
        }
        return false
    }

    private fun refresh() {
        header.update()
        val selected = pendingHomeChannel?.let { id -> (Catalog.playableChannels() + Catalog.freeChannels()).firstOrNull { it.id == id } }
        if (selected != null) {
            val available = (Catalog.playableChannels() + Catalog.freeChannels()).distinctBy { it.id }
            val byId = available.associateBy { it.id }
            homeActiveList = homeSelectionOrder(selected.id, pendingHomeList, available.map { it.id }).mapNotNull { byId[it] }
            pendingHomeChannel = null; pendingHomeList = emptyList()
            if (homePlayerLazy.isInitialized()) homePlayer.resetToPreview()
            Catalog.pushRecent(selected.id); SelectedChannel.id = selected.id; heroCh = selected; bindHero(selected)
            scroll.scrollTo(0, 0)
        }
        val playable = homePool()
        val current = heroCh?.let { ch -> Catalog.numberedChannels().firstOrNull { it.id == ch.id } }
        val loading = playable.isEmpty() && current == null
        skeleton.visibility = if (loading) View.VISIBLE else View.GONE
        hero.visibility = if (loading) View.INVISIBLE else View.VISIBLE
        if (loading) { (listOf(recent, favs) + catRows).forEach { it.box.visibility = View.GONE }; return }
        val target = selected ?: (if (phone) current else null)
            ?: Catalog.recents().firstOrNull() ?: Catalog.favourites().firstOrNull() ?: categoryRows().firstOrNull()?.second?.firstOrNull() ?: current ?: playable.first()
        if (heroCh?.id != target.id) { heroCh = target; bindHero(target) }
        refreshRows()
    }

    private fun refreshRows(force: Boolean = false) {
        forceRows = force
        val pinned = Catalog.favourites()
        recent.rowKey = RECENT
        if (phone) {
            val ids = pinned.map { it.id }.toSet()
            show(recent, "Pinned & recently watched", pinned + Catalog.recents().filter { it.id !in ids }.take(10))
            favs.rowKey = FAVS; show(favs, "", emptyList())
        } else {
            show(recent, "Recently watched", Catalog.recents())
            favs.rowKey = FAVS; show(favs, "Your favourites", pinned)
        }
        val rows = categoryRows()
        while (catRows.size < rows.size) newCatRow().also { catRows.add(it); column.addView(it.box, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(28) }) }
        catRows.forEachIndexed { i, s ->
            val r = rows.getOrNull(i)
            s.rowKey = r?.first ?: 0
            s.all = r?.second.orEmpty()
            s.seeAll?.visibility = if (s.all.isEmpty()) View.GONE else View.VISIBLE
            if (r == null) show(s, "", emptyList()) else show(s, "${GENRES.getValue(r.first)}  ·  ${r.second.size} channels", r.second.take(14))
        }
    }

    private var forceRows = false

    private fun categoryRows() = HomeRows.build(Catalog.playableChannels(), Catalog.freeChannels(), Store.genres, Store.langs.toList()) { Free.catName(it.lang) }

    /** Jio channels; if the scan finished with none (e.g. the Jio session expired), the free channels so Home isn't stuck loading. */
    private fun homePool() = Catalog.playableChannels().ifEmpty { if (Catalog.scanning) emptyList() else Catalog.freeChannels() }

    private fun show(s: Section, title: String, list: List<Channel>) {
        if (s.rowKey < 0) { s.all = list; s.seeAll?.visibility = View.GONE }
        s.title.text = title; s.adapter.submit(list); if (forceRows) s.adapter.notifyDataSetChanged() // stars changed
        s.box.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun bindHero(ch: Channel) {
        backdrop.setStyle(ch.id.toInt()); heroLogo.bind(ch); homeProgram = null
        homePlayer.bind(ch, start = homeForeground)
        heroName.text = Catalog.label(ch); heroNum.text = (if (phone) " · " else "") + Catalog.numberOf(ch.id).toString()
        heroTitle.text = Catalog.label(ch); val category = if (ch.id < 0) Free.catName(ch.lang) else GENRES[ch.cat] ?: langName(ch.lang)
        val metadata = (if (phone) category else langName(ch.lang)) + if (ch.hd) " · HD" else ""
        heroSub.text = metadata
        heroUntil.text = "Live now"; heroDesc.text = ""; heroStart.text = ""; heroEnd.text = ""; heroBar.progress = 0f
        val noGuide = ch.id < 0 && Catalog.twinOf(ch.id) == null // a free channel with no Jio twin has nothing to show
        if (noGuide) heroDesc.text = "Free channel: it has no programme guide."
        heroBar.visibility = if (noGuide) View.INVISIBLE else View.VISIBLE
        Epg.load(ch.id) { list ->
            if (heroCh?.id != ch.id) return@load
            val p = Epg.now(list) ?: return@load
            homeProgram = p
            heroTitle.text = p.title
            heroSub.text = if (phone) metadata else Epg.next(list)?.let { "Up next: ${it.title} at ${fmt(it.start)}" } ?: metadata
            val left = ((p.end - System.currentTimeMillis()) / 60_000).toInt().coerceAtLeast(0)
            heroUntil.text = "Until ${fmt(p.end)}  ·  $left min left"
            heroDesc.text = p.desc; heroStart.text = fmt(p.start); heroEnd.text = fmt(p.end)
            heroBar.progress = (System.currentTimeMillis() - p.start).toFloat() / (p.end - p.start).coerceAtLeast(1)
            homePlayer.setProgress(heroBar.progress)
        }
    }
}
