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
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** Free TV: the iptv-org India playlist. Same layout as Live TV (categories | channels | preview), without a programme guide. */
open class FreeTvActivity : Activity() {
    private companion object { const val REQ_PLAY = 1; const val HD_CATEGORY = "__vistaar_hd_channels__" }
    /** The HD tab reuses this screen with a different channel pool. */
    protected open val hdOnly = false
    protected open val combineHdSources = true
    protected open fun pool(): List<Channel> = Free.shown
    protected open fun catOf(ch: Channel): String = Free.catName(ch.lang)
    protected open fun catOrder(counts: Map<String, Int>): List<String> = Free.cats.filter { it in counts }
    /** Key of the viewer's saved category order, or null when the categories are fixed (HD and Favourites). */
    protected open val orderKey: String? = "free"

    private val mobile get() = portraitMode
    private fun size(tv: Int, dp: Int) = if (mobile) mobileDp(dp) else px(tv)
    private fun text(tv: Int, sp: Int, color: Int = N.TEXT, weight: Int = 400): TextView =
        if (mobile) mobileText("", sp, color, weight >= 500) else txt("", tv, color, weight)

    private data class Cat(val name: String?, val count: Int) // name null = all

    private lateinit var header: Header
    private var tabContent: View? = null
    private lateinit var catList: RecyclerView
    private lateinit var chList: RecyclerView
    private lateinit var empty: TextView
    private lateinit var backdrop: ArtView
    private lateinit var pArt: ArtView
    private lateinit var pLogo: LogoBox
    private lateinit var pFallback: LogoBox
    private lateinit var pCat: TextView
    private lateinit var pMeta: TextView
    private lateinit var pTitle: TextView
    private lateinit var pSub: TextView
    private lateinit var pNote: TextView

    private var cats: List<Cat> = emptyList()
    private var cat: String? = null
    private var universalMode = false
    private var channels: List<Channel> = emptyList()
    private var previewCh: Channel? = null
    private val pp by lazy { PreviewPlayer(this, previewBeforePlay = true) }
    private var previewMuted = true
    private var screenActive = false
    private val orientation by lazy { InlineOrientation(this, { screenActive && pp.isPlaying() }, { previewCh?.let { play(it, fullscreen = true) } }) }
    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Store.init(this)
        if (!Store.hasAccess) { startActivity(Intent(this, SplashActivity::class.java)); finish(); return }
        header = Header(this, this::class.java)
        backdrop = ArtView(this).apply { alpha = 0.28f }

        catList = RecyclerView(this).apply { layoutManager = LinearLayoutManager(context, RecyclerView.VERTICAL, false); adapter = CatAdapter(); itemAnimator = null; noClip(); setPadding(px(8), px(4), px(8), px(4)) }
        chList = RecyclerView(this).apply { layoutManager = LinearLayoutManager(context); adapter = ChAdapter(); itemAnimator = null; noClip(); setPadding(px(8), px(8), px(8), px(40)) }
        empty = text(24, 14, N.MUTED).apply { visibility = View.GONE; maxWidth = if (mobile) resources.displayMetrics.widthPixels - mobileDp(28) else px(640); setLineSpacing(0f, 1.3f) }

        pArt = ArtView(this); pLogo = LogoBox(this, size(64, 36), size(14, 7)); pFallback = LogoBox(this, 72, 12, N.SURFACE)
        pCat = text(18, 12, N.TEXT2); pMeta = text(20, 12, N.MUTED); pTitle = text(40, 18, N.TEXT, 600).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        pSub = text(20, 12, N.MUTED); pNote = text(22, 12, N.TEXT2).apply { maxLines = 3; setLineSpacing(0f, 1.3f) }
        val watchBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER; focusSkin(px(14), N.FILL, 1.04f); setPadding(px(28), 0, px(28), 0)
            addView(icon(R.drawable.ic_play, 22, N.TEXT, "p"), LinearLayout.LayoutParams(px(22), px(22)))
            addView(if (mobile) mobileText("Full screen", 14, bold = true) else txt("Full screen", 22, N.TEXT, 500, tag = "p"), LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(12) })
            setOnClickListener { previewCh?.let { play(it, fullscreen = true) } }
        }
        val artBox = FrameLayout(this).apply {
            clipRound(if (mobile) mobileDp(12) else px(24))
            if (mobile) { background = rr(N.SURFACE2, mobileDp(12), N.HAIR, mobileDp(1)) }
            else addView(pArt, FrameLayout.LayoutParams(-1, -1))
            if (mobile) addView(pFallback, FrameLayout.LayoutParams(mobileDp(72), mobileDp(72), Gravity.CENTER))
            addView(pp.view, FrameLayout.LayoutParams(-1, -1))
            if (!mobile) addView(View(context).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x0007080A, 0xBF07080A.toInt())) }, FrameLayout.LayoutParams(-1, -1))
            val live = if (mobile) previewLiveBadge(this@FreeTvActivity, pp) else liveBadge()
            addView(live, FrameLayout.LayoutParams(-2, -2).apply { setMargins(px(20), px(20), 0, 0) })
            addView(pLogo, FrameLayout.LayoutParams(size(64, 36), size(64, 36), Gravity.BOTTOM).apply { setMargins(px(20), 0, 0, px(20)) })
            addView(pCat, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, px(20), px(24)) })
            val mute = android.widget.ImageView(context).apply {
                setImageResource(R.drawable.ic_preview_muted); setColorFilter(Color.WHITE)
                val pad = size(9, 6); setPadding(pad, pad, pad, pad); background = rr(0xAA16191F.toInt(), size(20, 14))
                contentDescription = "Unmute preview"
                setOnClickListener {
                    previewMuted = !previewMuted; pp.setMuted(previewMuted)
                    setImageResource(if (previewMuted) R.drawable.ic_preview_muted else R.drawable.ic_audio)
                    contentDescription = if (previewMuted) "Unmute preview" else "Mute preview"
                }
            }
            val caption = android.widget.ImageView(context).apply {
                setImageResource(R.drawable.ic_captions); setColorFilter(Color.WHITE); setPadding(mobileDp(6), mobileDp(6), mobileDp(6), mobileDp(6))
                background = rr(0xAA16191F.toInt(), mobileDp(14)); contentDescription = "Stream captions"
                setOnClickListener { showInlineCaptionsMenu(this@FreeTvActivity, it, pp) }
            }
            if (mobile) addView(caption, FrameLayout.LayoutParams(mobileDp(32), mobileDp(32), Gravity.TOP or Gravity.END).apply { setMargins(0, mobileDp(4), mobileDp(40), 0) })
            val more = android.widget.ImageView(context).apply {
                setImageResource(R.drawable.ic_more_vertical); setColorFilter(Color.WHITE); setPadding(mobileDp(6), mobileDp(6), mobileDp(6), mobileDp(6))
                background = rr(0xAA16191F.toInt(), mobileDp(14)); contentDescription = "Video quality and stream captions"
                setOnClickListener { showInlinePlayerMenu(this@FreeTvActivity, it, pp) }
            }
            if (mobile) addView(more, FrameLayout.LayoutParams(mobileDp(32), mobileDp(32), Gravity.TOP or Gravity.END).apply { setMargins(0, mobileDp(4), mobileDp(4), 0) })
            addView(mute, FrameLayout.LayoutParams(size(44, 28), size(44, 28), Gravity.TOP or Gravity.END).apply { setMargins(0, size(20, 4), size(20, 76), 0) })
            addView(watchBtn, FrameLayout.LayoutParams(-2, size(60, 38), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = size(20, 4) })
            if (mobile) {
                val keypad = inlineChannelPad(this@FreeTvActivity, pp) { selectNumberedChannel(it) }
                addView(keypad, FrameLayout.LayoutParams(mobileDp(36), mobileDp(36), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, mobileDp(4), mobileDp(4)) })
                val transport = inlinePreviewTransport(this@FreeTvActivity, pp, { stepPreview(-1) }, { stepPreview(1) })
                addView(transport, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
                addView(previewHdHint(this@FreeTvActivity, pp), FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(mobileDp(4), mobileDp(30), 0, 0) })
                previewAutoHide(this, pp, mute, watchBtn, transport, caption, more, live, keypad)
            }
        }
        if (mobile) bindPreviewExpansion(artBox, pp) { fraction ->
            val base = (resources.displayMetrics.widthPixels - mobileDp(24)) * 9 / 16
            val lp = artBox.layoutParams
            if (lp != null) { lp.height = base + (mobileDp(32) * fraction).toInt(); artBox.layoutParams = lp }
        }
        val aside = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(artBox, LinearLayout.LayoutParams(-1, if (mobile) (resources.displayMetrics.widthPixels - mobileDp(24)) * 9 / 16 else px(356)))
            addView(pSub, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(24) })
            addView(pTitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
            addView(pMeta, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(8) })
            addView(pNote, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(20) })
            if (!mobile) addView(View(context), LinearLayout.LayoutParams(1, size(60, 44)).apply { topMargin = px(24) })
            if (!mobile) addView(txt("OK to watch  ·  Hold OK to favourite  ·  ◀ categories", 18, N.DIM), LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(20) })
        }
        if (mobile) {
            val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK) }
            root.addView(splitTvNav(this@FreeTvActivity::class.java) { Catalog.start(true); refresh() })
            tabContent = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(aside, LinearLayout.LayoutParams(-1, -2).apply { setMargins(mobileDp(12), mobileDp(4), mobileDp(12), mobileDp(6)) })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(catList, LinearLayout.LayoutParams(0, -1, .34f))
                    addView(FrameLayout(context).apply {
                        addView(chList, FrameLayout.LayoutParams(-1, -1)); addView(empty, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
                    }, LinearLayout.LayoutParams(0, -1, .66f))
                }, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(mobileDp(6), 0, mobileDp(6), 0) })
            }
            root.addView(tabContent, LinearLayout.LayoutParams(-1, 0, 1f))
            root.addView(MobileTabBar(this, this@FreeTvActivity::class.java), LinearLayout.LayoutParams(-1, mobileDp(72)).apply { setMargins(mobileDp(12), 0, mobileDp(12), mobileDp(6)) })
            setContentView(root)
            return
        }
        val body = LinearLayout(this).apply {
            noClip()
            addView(catList, LinearLayout.LayoutParams(px(316), -1))
            addView(FrameLayout(context).apply { noClip(); addView(chList, FrameLayout.LayoutParams(-1, -1)); addView(empty, FrameLayout.LayoutParams(-2, -2).apply { topMargin = px(40); marginStart = px(24) }) },
                LinearLayout.LayoutParams(px(716), -1).apply { marginStart = px(32) })
            addView(aside, LinearLayout.LayoutParams(0, -1, 1f).apply { marginStart = px(48) })
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(N.BG); noClip()
            addView(backdrop, FrameLayout.LayoutParams(px(1100), -1, Gravity.END))
            addView(View(context).apply { background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(N.BG, N.BG, 0x9907080A.toInt())) }, FrameLayout.LayoutParams(-1, -1))
            addView(body, FrameLayout.LayoutParams(-1, -1).apply { setMargins(px(88), px(160), px(96), px(54)) })
            addView(header.view, header.layoutParams())
        })
    }

    override fun onResume() {
        super.onResume()
        if (!Store.hasAccess) return
        screenActive = true
        if (mobile) orientation.resume()
        Catalog.onChange = { refresh() }
        previewCh?.let { pp.show(it) }
        Catalog.start(false); refresh()
        if (mobile) resumeMobileTab(tabContent)
    }

    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); if (i != null) setIntent(i) }
    override fun onPause() { screenActive = false; if (mobile) orientation.pause(); super.onPause(); Catalog.onChange = null; pp.release() }
    override fun onDestroy() { if (mobile) orientation.pause(); pp.close(); super.onDestroy() }

    private fun play(ch: Channel, fullscreen: Boolean = false) { pp.release(); startActivityForResult(Intent(this, PlayerActivity::class.java).putExtra("id", ch.id).putExtra("fullscreen", fullscreen).putExtra("inline_origin", mobile && fullscreen).putExtra("home_rotation", mobile && fullscreen).putExtra("hd", hdOnly).putExtra("ids", channels.map { it.id }.toLongArray()), REQ_PLAY) }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == REQ_PLAY && data?.hasExtra("id") == true) {
            val pos = channels.indexOfFirst { it.id == data.getLongExtra("id", 0) }
            if (pos >= 0) { preview(channels[pos]); chList.smoothScrollAndFocus(pos) }
            else Catalog.numberedChannels().firstOrNull { it.id == data.getLongExtra("id", 0L) }?.let { selectNumberedChannel(it) }
        }
    }

    private fun refresh() {
        header.update()
        val all = pool()
        val hdChannels = ((if (combineHdSources) Catalog.playableChannels() else emptyList()) + all).filter { it.hd }.distinctBy { it.id }
        val counts = all.groupingBy { catOf(it) }.eachCount()
        val names = catOrder(counts).let { l -> orderKey?.let { Order.arrange(l, it) { n -> n } } ?: l }
        val newCats = listOf(Cat(null, if (universalMode) Catalog.numberedChannels().size else all.size)) + (if (!hdOnly) listOf(Cat(HD_CATEGORY, hdChannels.size)) else emptyList()) + names.map { Cat(it, counts.getValue(it)) }
        if (newCats != cats) { cats = newCats; catList.adapter?.notifyDataSetChanged() }
        if (cats.none { it.name == cat }) cat = null
        val newList = when { universalMode -> Catalog.numberedChannels(); cat == null -> all; !hdOnly && cat == HD_CATEGORY -> hdChannels; else -> all.filter { catOf(it) == cat } }
        val firstFill = channels.isEmpty() && newList.isNotEmpty()
        if (newList != channels) { channels = newList; chList.adapter?.notifyDataSetChanged() }
        empty.text = when {
            Free.loading || Catalog.scanning && hdOnly -> "Loading channels…"
            Free.error != null -> "Couldn't load the free channels (${Free.error}). Check your connection, then press the refresh button."
            else -> "No channels found."
        }
        empty.visibility = if (channels.isEmpty()) View.VISIBLE else View.GONE
        if (previewCh == null || channels.none { it.id == previewCh?.id }) channels.firstOrNull()?.let { preview(it) }
        if (firstFill) chList.post { chList.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus() }
    }

    /** Hold OK on a category to move it with Up/Down. */
    private val mover by lazy {
        Mover(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, 1, { cats.size }, { f, t -> moveCat(f, t) }, { p -> catList.adapter?.notifyItemChanged(p) },
            px(14), { catList.findViewHolderForAdapterPosition(it)?.itemView })
    }
    private fun moveCat(from: Int, to: Int) {
        cats = Order.moved(cats, from, to)
        catList.adapter?.apply { notifyItemMoved(from, to); notifyItemChanged(from); notifyItemChanged(to) }
        orderKey?.let { k -> Order.save(k, cats.drop(1).mapNotNull { it.name }) }
        catList.post { catList.findViewHolderForAdapterPosition(to)?.itemView?.requestFocus() }
    }

    private fun selectNumberedChannel(ch: Channel) {
        if (channels.none { it.id == ch.id }) {
            universalMode = true; cat = null; refresh()
        }
        val position = channels.indexOfFirst { it.id == ch.id }
        if (position >= 0) { preview(ch, immediate = true); chList.smoothScrollToPosition(position) }
    }

    private fun stepPreview(delta: Int) {
        if (channels.isEmpty()) return
        val current = channels.indexOfFirst { it.id == previewCh?.id }.coerceAtLeast(0)
        val next = (current + delta + channels.size) % channels.size
        preview(channels[next], immediate = true); chList.smoothScrollToPosition(next)
    }

    private fun preview(ch: Channel, immediate: Boolean = false) {
        if (previewCh?.id == ch.id && !immediate) return
        previewCh = ch
        SelectedChannel.id = ch.id
        if (mobile) chList.post { chList.adapter?.notifyDataSetChanged() }
        pp.show(ch, immediate)
        backdrop.setStyle(ch.id.toInt()); pArt.setStyle(ch.id.toInt()); pLogo.bind(ch); if (mobile) pFallback.bind(ch)
        val free = ch.url.isNotEmpty()
        pCat.text = langName(ch.lang) + if (ch.hd) " · HD" else ""
        pSub.text = "${Catalog.label(ch)} · ${Catalog.numberOf(ch.id)}"; pTitle.text = Catalog.label(ch); pMeta.text = (if (free) "Free TV" else "Jio TV") + if (ch.hd) " · HD" else ""
        pNote.text = if (free) "A free stream from the community iptv-org playlist. Availability varies, and some channels may be offline." else "On your Jio plan."
    }

    /** Down on the last channel stays put; Left goes back to the open category, not whichever row is nearest. */
    private fun chKey(code: Int, e: KeyEvent, pos: Int): Boolean {
        if (code == KeyEvent.KEYCODE_DPAD_LEFT && e.action == KeyEvent.ACTION_DOWN) {
            val pos = cats.indexOfFirst { it.name == cat }.coerceAtLeast(0)
            (catList.layoutManager as LinearLayoutManager).scrollToPosition(pos)
            catList.post { catList.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus() }
            return true
        }
        return chList.stepFocus(pos, code, e, channels.size)
    }

    private fun select(c: String?) {
        if (cat == c && !universalMode) return
        universalMode = false; cat = c; refresh()
        chList.scrollToPosition(0)
        for (i in 0 until catList.childCount) { // repaint in place: rebinding would drop focus
            val v = catList.getChildAt(i) as LinearLayout
            (v.tag as? Cat)?.let { c ->
                if (mobile) v.bindSplitCategory(when (c.name) { null -> "All channels"; HD_CATEGORY -> "HD channels"; else -> c.name }, c.count.toString(), c.name == cat)
                else v.paintCat(px(14), c.name == cat, v.isFocused)
            }
        }
    }

    private inner class CatAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = cats.size
        override fun onCreateViewHolder(parent: ViewGroup, t: Int): RecyclerView.ViewHolder {
            val c = this@FreeTvActivity
            if (mobile) {
                val row = splitCategoryRow().apply {
                    layoutParams = RecyclerView.LayoutParams(-1, mobileDp(46)).apply { bottomMargin = mobileDp(4) }
                    isFocusable = true; isClickable = true
                    setOnFocusChangeListener { v, focused ->
                        val item = v.tag as? Cat ?: return@setOnFocusChangeListener
                        (v as LinearLayout).bindSplitCategory(
                            when (item.name) { null -> "All channels"; HD_CATEGORY -> "HD channels"; else -> item.name },
                            item.count.toString(), item.name == cat)
                        if (focused) ui.postDelayed({ if (v.hasFocus()) select(item.name) }, 220)
                    }
                }
                return object : RecyclerView.ViewHolder(row) {}
            }
            val row = LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(size(20, 10), 0, size(20, 10), 0)
                layoutParams = RecyclerView.LayoutParams(if (mobile) -2 else -1, size(64, 42)).apply { bottomMargin = px(6); if (mobile) marginEnd = mobileDp(6) }
                addView(text(22, 13, N.TEXT, 500).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(if (mobile) -2 else 0, -2, if (mobile) 0f else 1f))
                addView(text(18, 11, N.MUTED), LinearLayout.LayoutParams(-2, -2).apply { if (mobile) marginStart = mobileDp(6) })
                isFocusable = true; isClickable = true
                setOnFocusChangeListener { v, f ->
                    val c = v.tag as? Cat ?: return@setOnFocusChangeListener
                    (v as LinearLayout).paintCat(px(14), c.name == cat, f)
                    if (f) ui.postDelayed({ if (v.hasFocus()) select(c.name) }, 220) // browsing categories switches the list
                }
            }
            return object : RecyclerView.ViewHolder(row) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, p: Int) {
            val c = cats[p]; val row = h.itemView as LinearLayout
            row.tag = c
            val label = when (c.name) { null -> "All channels"; HD_CATEGORY -> "HD channels"; else -> c.name }
            val count = if (mover.on && p == mover.cur) "▲▼" else c.count.toString()
            if (mobile) row.bindSplitCategory(label, count, c.name == cat)
            else { (row.getChildAt(0) as TextView).text = label; (row.getChildAt(1) as TextView).text = count; row.paintCat(px(14), c.name == cat, row.isFocused) }
            if (mover.on && p == mover.cur) row.lifted(px(14), true)
            row.setOnClickListener { select(c.name) }
            if (orderKey != null) row.setOnLongClickListener { mover.begin(this@FreeTvActivity, h.bindingAdapterPosition) }
            row.setOnKeyListener { _, code, e -> mover.key(h.bindingAdapterPosition, code, e) || catList.stepFocus(h.bindingAdapterPosition, code, e, cats.size) }
        }
    }

    private inner class ChAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = channels.size
        override fun onCreateViewHolder(parent: ViewGroup, t: Int): RecyclerView.ViewHolder {
            val c = this@FreeTvActivity
            val num = text(22, 12, N.MUTED).apply { tag = "s" }
            val logo = LogoBox(c, size(56, 37), size(12, 8))
            val name = text(22, 14, N.TEXT, 600).apply { tag = "p" }.apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            val sub = text(20, 12, N.MUTED).apply { tag = "s" }.apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            val star = c.icon(R.drawable.ic_star, 22, N.ACCENT, "a")
            val bell = c.icon(R.drawable.ic_reminder, 22, N.MUTED).apply { contentDescription = "Remind me"; setPadding(size(5, 6), size(5, 6), size(5, 6), size(5, 6)); isFocusable = true }
            val row = LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(size(24, 9), 0, size(24, 9), 0); focusSkin(size(16, 11), if (mobile) N.SURFACE else Color.TRANSPARENT, if (mobile) 1f else 1.03f)
                layoutParams = RecyclerView.LayoutParams(-1, size(96, 58)).apply { bottomMargin = size(8, 5) }
                addView(num, LinearLayout.LayoutParams(size(56, 32), -2))
                addView(logo, LinearLayout.LayoutParams(size(56, 37), size(56, 37)).apply { marginEnd = size(20, 9) })
                addView(LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL; addView(name, LinearLayout.LayoutParams(0, -2, 1f)); addView(star, LinearLayout.LayoutParams(px(22), px(22)).apply { marginStart = px(10) }) })
                    addView(sub, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(4) })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(bell, LinearLayout.LayoutParams(size(40, 34), size(40, 34)))
                addView(if (mobile) mobileBadge() else liveBadge())
            }
            val refs = arrayOf<Any?>(num, logo, name, sub, star, null, bell) // [5] = channel currently bound
            row.tag = refs
            val skin = row.onFocusChangeListener
            row.setOnFocusChangeListener { x, f -> skin.onFocusChange(x, f); if (f) (refs[5] as? Channel)?.let { preview(it) } }
            return object : RecyclerView.ViewHolder(row) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, p: Int) {
            val ch = channels[p]; val row = h.itemView
            if (mobile) { row.isSelected = ch.id == previewCh?.id; row.background = rr(if (row.isSelected) N.SEL else N.SURFACE2, size(16, 11), N.HAIR, mobileDp(1)) }
            @Suppress("UNCHECKED_CAST") val v = row.tag as Array<Any?>
            v[5] = ch
            (v[0] as TextView).text = Catalog.numberOf(ch.id).toString(); (v[1] as LogoBox).bind(ch)
            (v[2] as TextView).text = Catalog.label(ch); (v[3] as TextView).text = langName(ch.lang) + if (ch.hd) " · HD" else ""
            (v[4] as View).visibility = if (Catalog.isFav(ch.id)) View.VISIBLE else View.GONE
            (v[6] as View).apply { contentDescription = "Remind me about ${Catalog.label(ch)}"; setOnClickListener { ReminderUi.chooseNext(this@FreeTvActivity, ch) } }
            row.setOnClickListener {
                if (mobile) { preview(ch, immediate = true); chList.smoothScrollToPosition(p) } else play(ch)
            }
            row.setOnLongClickListener { Catalog.toggleFav(ch.id); notifyItemChanged(p); true }
            row.setOnKeyListener { _, code, e -> chKey(code, e, h.bindingAdapterPosition) }
        }
    }
}
