package com.vistaar.tv

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Keeps double taps confined to the same channel and the system double-tap interval. */
internal class ChannelTapTracker(private val timeoutMs: Long) {
    private var lastId: Long? = null
    private var lastTime = 0L
    fun reset() { lastId = null }
    fun tap(id: Long, time: Long): Boolean {
        val doubleTap = lastId == id && time >= lastTime && time - lastTime <= timeoutMs
        if (doubleTap) reset() else { lastId = id; lastTime = time }
        return doubleTap
    }
}

/** Portrait Jio TV browser with a live preview above the category and channel lists. */
internal class MobileJioTv(private val activity: LiveTvActivity, state: Bundle?) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val livePreview = PreviewPlayer(activity, releaseOnError = true, previewBeforePlay = true)
    private var previewChannelId: Long? = null
    private var previewMuted = true
    private var active = false
    private var foreground = false
    private val orientation by lazy { InlineOrientation(activity, { active && livePreview.isPlaying() }, { selected()?.let { play(it, fullscreen = true) } }) }
    private val signIn = JioSignInPanel(activity) { syncSignIn(); if (foreground) resume() }
    private fun syncSignIn() { signIn.view.visibility = if (Store.loggedIn) View.GONE else View.VISIBLE }
    private var previewJob: Job? = null
    private var snapshotJob: Job? = null
    private var all: List<Channel> = emptyList()
    private var filtered: List<Channel> = emptyList()
    private var genre = state?.getBoolean("mobileGenre") ?: Store.prefs.getBoolean("liveByGenre", true)
    private var category = state?.getInt("mobileCategory") ?: -1
    private var universalMode = state?.getBoolean("mobileUniversal") ?: false
    private var selectedId = state?.getLong("mobileSelected") ?: -1L
    private val categoryList = RecyclerView(activity)
    private val channelList = RecyclerView(activity)
    private val categories = CategoryAdapter()
    private val channelAdapter = ChannelAdapter()
    private val channelTaps = ChannelTapTracker(ViewConfiguration.getDoubleTapTimeout().toLong())
    private val genreTab = activity.mobileText("Genre", 11, Color.WHITE, true)
    private val languageTab = activity.mobileText("Language", 11, Color.WHITE, true)
    private val image = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val previewLogo = LogoBox(activity, 52, 10, N.SURFACE)
    private val previewName = activity.mobileText("", 13, Color.WHITE, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    private val previewTag = activity.mobileText("", 10, N.TEXT2)
    private val previewShow = activity.mobileText("", 11, Color.WHITE, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
    private val previewTime = activity.mobileText("", 10, N.MUTED).apply { maxLines = 2 }
    private val previewDesc = activity.mobileText("", 10, N.TEXT2).apply { maxLines = 4; ellipsize = TextUtils.TruncateAt.END }
    private val bar = android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progressTintList = android.content.res.ColorStateList.valueOf(N.LIVE) }
    private fun dp(n: Int) = activity.mobileDp(n)
    private fun text(value: String, size: Int, color: Int = N.TEXT, bold: Boolean = false) = activity.mobileText(value, size, color, bold)

    var transitionContent: View? = null
        private set
    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
        addView(activity.splitTvNav(LiveTvActivity::class.java) { Catalog.start(true); updateChannels() })
        val content = FrameLayout(context).apply {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(previewPanel(), LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(4), dp(12), dp(6)) })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    addView(LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(LinearLayout(context).apply {
                            genreTab.gravity = Gravity.CENTER; languageTab.gravity = Gravity.CENTER
                            genreTab.setOnClickListener { switchMode(true) }; languageTab.setOnClickListener { switchMode(false) }
                            addView(genreTab, LinearLayout.LayoutParams(0, dp(38), 1f)); addView(languageTab, LinearLayout.LayoutParams(0, dp(38), 1f))
                        })
                        categoryList.layoutManager = LinearLayoutManager(context); categoryList.adapter = categories; categoryList.itemAnimator = null
                        addView(categoryList, LinearLayout.LayoutParams(-1, 0, 1f))
                    }, LinearLayout.LayoutParams(0, -1, .34f))
                    channelList.layoutManager = LinearLayoutManager(context); channelList.adapter = channelAdapter; channelList.itemAnimator = null
                    channelList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                            if (newState != RecyclerView.SCROLL_STATE_IDLE) channelTaps.reset()
                        }
                    })
                    addView(channelList, LinearLayout.LayoutParams(0, -1, .66f).apply { marginStart = dp(4) })
                }, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dp(6), 0, dp(6), 0) })
            }, FrameLayout.LayoutParams(-1, -1))
            addView(signIn.view, FrameLayout.LayoutParams(-1, -1))
        }
        transitionContent = content
        addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(MobileTabBar(activity, LiveTvActivity::class.java), LinearLayout.LayoutParams(-1, dp(72)).apply { setMargins(dp(12), 0, dp(12), dp(6)) })
    }

    private fun previewPanel() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        val fullScreen = text("Full screen", 10, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = rr(N.SURFACE, dp(8)); setPadding(dp(6), 0, dp(6), 0)
            val playIcon = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_play)?.mutate()
            playIcon?.setBounds(0, 0, dp(10), dp(10)); playIcon?.setTint(Color.WHITE)
            setCompoundDrawables(playIcon, null, null, null); compoundDrawablePadding = dp(3)
            setOnClickListener { selected()?.let { play(it, fullscreen = true) } }
        }
        var expansion = 0f
        val art = object : FrameLayout(context) {
            override fun onMeasure(w: Int, h: Int) {
                val width = View.MeasureSpec.getSize(w)
                val height = width * 9 / 16 + (minOf(dp(32), width / 12) * expansion).toInt()
                // Keep the centred fallback above the bottom control even in the narrow preview column.
                val logoHeight = (height - 2 * dp(22)).coerceIn(0, dp(40))
                (previewLogo.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                    lp.height = logoHeight; lp.width = logoHeight * 48 / 40
                }
                super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            }
        }.apply {
            background = rr(N.SURFACE, dp(8)); clipRound(dp(8))
            addView(previewLogo, FrameLayout.LayoutParams(dp(48), dp(40), Gravity.CENTER))
            addView(livePreview.view, FrameLayout.LayoutParams(-1, -1))
            val mute = ImageView(context).apply {
                setImageResource(R.drawable.ic_audio); setColorFilter(Color.WHITE)
                setPadding(dp(6), dp(6), dp(6), dp(6)); background = rr(0xAA16191F.toInt(), dp(14))
                alpha = .65f; contentDescription = "Unmute preview"
                setOnClickListener {
                    previewMuted = !previewMuted; livePreview.setMuted(previewMuted)
                    alpha = if (previewMuted) .65f else 1f
                    contentDescription = if (previewMuted) "Unmute preview" else "Mute preview"
                    setImageResource(if (previewMuted) R.drawable.ic_preview_muted else R.drawable.ic_audio)
                }
                setImageResource(R.drawable.ic_preview_muted)
            }
            val caption = ImageView(context).apply {
                setImageResource(R.drawable.ic_captions); setColorFilter(Color.WHITE); setPadding(dp(6), dp(6), dp(6), dp(6))
                background = rr(0xAA16191F.toInt(), dp(14)); contentDescription = "Stream captions"
                setOnClickListener { showInlineCaptionsMenu(activity, it, livePreview) }
            }
            addView(caption, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(4), dp(40), 0) })
            val more = ImageView(context).apply {
                setImageResource(R.drawable.ic_more_vertical); setColorFilter(Color.WHITE); setPadding(dp(6), dp(6), dp(6), dp(6))
                background = rr(0xAA16191F.toInt(), dp(14)); contentDescription = "Video quality and stream captions"
                setOnClickListener { showInlinePlayerMenu(activity, it, livePreview) }
            }
            addView(more, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(4), dp(4), 0) })
            addView(mute, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.TOP or Gravity.END).apply { setMargins(0, dp(4), dp(76), 0) })
            addView(fullScreen, FrameLayout.LayoutParams(-2, dp(20), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(2) })
            val keypad = inlineChannelPad(activity, livePreview) { selectNumberedChannel(it) }
            addView(keypad, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(4), dp(4)) })
            val transport = inlinePreviewTransport(activity, livePreview, { stepPreview(-1) }, { stepPreview(1) })
            addView(transport, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            addView(previewHdHint(activity, livePreview), FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(4), 0, 0, dp(4)) })
            val live = previewLiveBadge(activity, livePreview)
            addView(live, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(4), dp(4), 0, 0) })
            previewAutoHide(this, livePreview, mute, fullScreen, transport, caption, more, live, keypad)
        }
        bindPreviewExpansion(art, livePreview) { expansion = it; art.requestLayout() }
        addView(art, LinearLayout.LayoutParams(-1, -2))
        addView(previewName, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        addView(previewShow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        addView(previewTag, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        addView(previewTime, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        addView(bar, LinearLayout.LayoutParams(-1, dp(3)).apply { topMargin = dp(5) })
        addView(previewDesc, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        addView(LinearLayout(context).apply {
            fun button(label: String, action: () -> Unit) = text(label, 10, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; background = rr(N.SURFACE, dp(8)); setOnClickListener { action() }
            }
            addView(View(context), LinearLayout.LayoutParams(0, dp(40), 1f))
            addView(button("Schedule") { selected()?.let(::schedule) }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginStart = dp(3) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    fun resume() {
        foreground = true
        syncSignIn()
        if (!Store.loggedIn) { active = false; orientation.pause(); livePreview.release(); return }
        active = true
        orientation.resume()
        Catalog.onChange = { updateChannels() }
        Catalog.start(false)
        updateChannels()
    }
    fun pause() { foreground = false; active = false; orientation.pause(); previewChannelId = null; livePreview.release(); channelTaps.reset(); Catalog.onChange = null; previewJob?.cancel(); snapshotJob?.cancel() }
    private fun updateChannels() { all = Catalog.playableChannels(); refresh() }
    fun save(out: Bundle) { out.putBoolean("mobileGenre", genre); out.putInt("mobileCategory", category); out.putBoolean("mobileUniversal", universalMode); out.putLong("mobileSelected", selectedId) }
    fun close() { active = false; orientation.pause(); signIn.close(); livePreview.close(); previewJob?.cancel(); snapshotJob?.cancel(); scope.cancel() }
    private fun selected() = filtered.firstOrNull { it.id == selectedId }
    private fun switchMode(value: Boolean) { if (genre != value || universalMode) { channelTaps.reset(); universalMode = false; genre = value; category = -1; Store.prefs.edit().putBoolean("liveByGenre", value).apply(); refresh() } }
    private fun key(ch: Channel) = if (genre) (if (ch.cat in GENRES) ch.cat else 0) else ch.lang
    private fun refresh() {
        genreTab.background = rr(if (genre) N.SEL else N.SURFACE, dp(8)); languageTab.background = rr(if (!genre) N.SEL else N.SURFACE, dp(8))
        val grouped = all.groupBy(::key)
        val keys = if (genre) (GENRES.keys + 0).filter { it in grouped } else grouped.keys.sorted()
        categories.items = listOf(Triple(-1, "All channels", if (universalMode) Catalog.numberedChannels().size else all.size)) + keys.map { Triple(it, if (genre) GENRES[it] ?: "Other" else langName(it), grouped[it]?.size ?: 0) }
        if (categories.items.none { it.first == category } && !Catalog.scanning) category = -1
        categories.notifyDataSetChanged()
        filtered = if (universalMode) Catalog.numberedChannels() else if (category == -1) all else all.filter { key(it) == category }
        if (selectedId !in filtered.map { it.id } && !Catalog.scanning) selectedId = filtered.firstOrNull()?.id ?: -1L
        else if (selectedId == -1L && filtered.isNotEmpty()) selectedId = filtered.first().id
        channelAdapter.notifyDataSetChanged()
        selected()?.let { bindPreview(it) } ?: clearPreview()
    }
    fun restorePlayerChannel(id: Long) {
        val pos = filtered.indexOfFirst { it.id == id }
        if (pos >= 0) select(id)
        else Catalog.numberedChannels().firstOrNull { it.id == id }?.let { selectNumberedChannel(it) }
    }
    private fun selectNumberedChannel(ch: Channel) {
        if (filtered.none { it.id == ch.id }) {
            universalMode = true; category = -1; selectedId = ch.id; refresh()
            val position = filtered.indexOfFirst { it.id == ch.id }
            if (position >= 0) channelList.smoothScrollToPosition(position)
        } else select(ch.id, immediate = true)
    }
    private fun stepPreview(delta: Int) {
        if (filtered.isEmpty()) return
        val current = filtered.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)
        select(filtered[(current + delta + filtered.size) % filtered.size].id, immediate = true)
    }
    fun select(id: Long, immediate: Boolean = false) {
        val position = filtered.indexOfFirst { it.id == id }
        if (position >= 0) { selectedId = id; channelAdapter.notifyDataSetChanged(); selected()?.let { bindPreview(it, immediate) }; channelList.smoothScrollToPosition(position) }
    }
    private fun bindPreview(ch: Channel, immediate: Boolean = false) {
        SelectedChannel.id = ch.id
        previewJob?.cancel(); snapshotJob?.cancel(); image.setImageDrawable(null); previewLogo.bind(ch)
        if (active && (previewChannelId != ch.id || immediate)) { previewChannelId = ch.id; livePreview.show(ch, immediate) }
        previewName.text = "${Catalog.numberOf(ch.id)} · ${Catalog.label(ch)}"
        previewTag.text = listOfNotNull(if (ch.id < 0) "TV" else "Jio TV", langName(ch.lang), if (ch.hd) "HD" else null).joinToString(" · ")
        previewShow.text = ""; previewTime.text = ""; previewDesc.text = ""; bar.progress = 0
        previewJob = scope.launch {
            try {
                val dao = withContext(Dispatchers.IO) { XmltvDatabase.get(activity).programmes() }
                dao.observe(ch.id).collect { rows ->
                    if (selectedId != ch.id) return@collect
                    val now = System.currentTimeMillis()
                    val p = selectXmltvWindow(rows.map { Program(0, it.title, "", it.startTimeMs, it.stopTimeMs, it.description) }, now).current
                    previewShow.text = p?.title.orEmpty(); previewTime.text = p?.let { "${fmt(it.start)} – ${fmt(it.end)}" }.orEmpty()
                    previewDesc.text = p?.desc.orEmpty(); bar.progress = p?.let { ((now - it.start) * 100 / (it.end - it.start).coerceAtLeast(1)).toInt().coerceIn(0, 100) } ?: 0
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
        }
    }
    private fun clearPreview() { previewChannelId = null; livePreview.stop(); previewJob?.cancel(); snapshotJob?.cancel(); image.setImageDrawable(null); previewName.text = ""; previewShow.text = ""; previewTime.text = ""; previewDesc.text = ""; previewTag.text = ""; bar.progress = 0 }
    private fun play(ch: Channel, fullscreen: Boolean = false) { previewChannelId = null; livePreview.release(); activity.startActivityForResult(Intent(activity, PlayerActivity::class.java).putExtra("id", ch.id).putExtra("fullscreen", fullscreen).putExtra("inline_origin", fullscreen).putExtra("home_rotation", fullscreen).putExtra("ids", filtered.map { it.id }.toLongArray()), 1) }
    private fun schedule(ch: Channel) { activity.startActivity(Intent(activity, ScheduleActivity::class.java).putExtra("id", ch.id).putExtra("name", ch.name).putExtra("display_name", Catalog.label(ch)).putExtra("logo", ch.logo)
                        .putExtra("epg_id", ch.epgId.ifEmpty { ch.tvgId }).putExtra("slug", ch.slug).putExtra("channel_number", ch.order).putExtra("language", ch.lang).putExtra("hd", ch.hd).putExtra("category", ch.cat).putExtra("ids", filtered.map { it.id }.toLongArray())) }

    private inner class CategoryAdapter : RecyclerView.Adapter<CategoryAdapter.Holder>() {
        var items = listOf<Triple<Int, String, Int>>()
        inner class Holder(val row: LinearLayout) : RecyclerView.ViewHolder(row)
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder = Holder(activity.splitCategoryRow().apply {
            layoutParams = RecyclerView.LayoutParams(-1, dp(46)).apply { bottomMargin = dp(4) }
        })
        override fun onBindViewHolder(h: Holder, pos: Int) {
            val c = items[pos]
            h.row.bindSplitCategory(c.second, c.third.toString(), category == c.first)
            h.row.setOnClickListener { channelTaps.reset(); universalMode = false; category = c.first; refresh(); channelList.scrollToPosition(0) }
        }
    }
    private inner class ChannelAdapter : RecyclerView.Adapter<ChannelAdapter.Holder>() {
        inner class Holder(val row: LinearLayout, val num: TextView, val logo: LogoBox, val name: TextView, val programme: TextView, val progress: android.widget.ProgressBar, val bell: android.widget.ImageView) : RecyclerView.ViewHolder(row) { var job: Job? = null }
        override fun getItemCount() = filtered.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val num = text("", 11, N.MUTED); val logo = LogoBox(activity, 34, 8, N.SURFACE)
            val name = text("", 12, Color.WHITE, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
            val programme = text("", 10, N.MUTED).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            val progress = android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progressTintList = android.content.res.ColorStateList.valueOf(N.LIVE) }
            val bell = android.widget.ImageView(activity).apply { setImageResource(R.drawable.ic_reminder); setColorFilter(N.MUTED); setPadding(dp(7), dp(7), dp(7), dp(7)); contentDescription = "Remind me" }
            val row = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(7), dp(5), dp(7), dp(5)); minimumHeight = dp(58)
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = dp(5) }
                addView(num, LinearLayout.LayoutParams(dp(26), -2)); addView(logo, LinearLayout.LayoutParams(dp(34), dp(34)))
                addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(programme); addView(progress, LinearLayout.LayoutParams(-1, dp(2)).apply { topMargin = dp(3) }) },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
                addView(bell, LinearLayout.LayoutParams(dp(34), dp(34)))
                addView(text("LIVE", 8, Color.WHITE, true).apply { setPadding(dp(3), dp(2), dp(3), dp(2)); background = rr(N.LIVE, dp(4)) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(2) })
            }
            return Holder(row, num, logo, name, programme, progress, bell)
        }
        override fun onBindViewHolder(h: Holder, pos: Int) {
            h.job?.cancel(); val ch = filtered[pos]
            h.num.text = Catalog.numberOf(ch.id).toString(); h.logo.bindCached(ch); h.name.text = Catalog.label(ch); h.programme.text = listOfNotNull(langName(ch.lang), if (ch.hd) "HD" else null).joinToString(" · "); h.progress.progress = 0
            h.row.background = rr(if (ch.id == selectedId) N.SEL else N.SURFACE2, dp(10), N.HAIR, dp(1))
            h.row.setOnClickListener { select(ch.id, immediate = true) }
            h.bell.contentDescription = "Remind me about ${Catalog.label(ch)}"; h.bell.setOnClickListener { ReminderUi.chooseNext(activity, ch) }
            h.job = scope.launch {
                try {
                    val dao = withContext(Dispatchers.IO) { XmltvDatabase.get(activity).programmes() }
                    dao.observe(ch.id).collect { rows ->
                        if (h.bindingAdapterPosition == RecyclerView.NO_POSITION || filtered.getOrNull(h.bindingAdapterPosition)?.id != ch.id) return@collect
                        val now = System.currentTimeMillis()
                        val show = selectXmltvWindow(rows.map { Program(0, it.title, "", it.startTimeMs, it.stopTimeMs, it.description) }, now).current
                        h.programme.text = listOfNotNull(langName(ch.lang), if (ch.hd) "HD" else null, show?.title).joinToString(" · "); h.progress.progress = show?.let { ((now - it.start) * 100 / (it.end - it.start).coerceAtLeast(1)).toInt().coerceIn(0, 100) } ?: 0
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
            }
        }
        override fun onViewRecycled(holder: Holder) { holder.job?.cancel(); super.onViewRecycled(holder) }
    }
}
