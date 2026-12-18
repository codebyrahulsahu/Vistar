package com.vistaar.tv

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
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
import java.io.File

/** Portrait three-column Jio TV browser. Data and preview artwork are read from local caches only. */
internal class MobileJioTv(private val activity: LiveTvActivity, state: Bundle?) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val livePreview = PreviewPlayer(activity, releaseOnError = true)
    private var previewChannelId: Long? = null
    private var previewMuted = SharedPlayback.previewMuted
    private var active = false
    private var foreground = false
    private val signIn = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(24), dp(24), dp(24), dp(24))
        setBackgroundColor(N.BG)
        addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(22), dp(22), dp(22), dp(22))
            background = rr(N.SURFACE, dp(16), N.HAIR, dp(1))
            addView(activity.mobileText("Jio TV", 22, Color.WHITE, true))
            addView(activity.mobileText("Sign in to watch Jio TV", 14, N.MUTED), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            addView(activity.mobileText("Sign In", 15, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(N.ACCENT, N.CYAN)).apply { cornerRadius = dp(12).toFloat() }
                setOnClickListener { activity.startActivityForResult(Intent(activity, LoginActivity::class.java).putExtra("add", true), 72) }
            }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(18) })
        }, LinearLayout.LayoutParams(-1, -2))
    }
    private fun syncSignIn() { signIn.visibility = if (Store.loggedIn) View.GONE else View.VISIBLE }
    private var previewJob: Job? = null
    private var snapshotJob: Job? = null
    private var all: List<Channel> = emptyList()
    private var filtered: List<Channel> = emptyList()
    private var genre = state?.getBoolean("mobileGenre") ?: Store.prefs.getBoolean("liveByGenre", true)
    private var category = state?.getInt("mobileCategory") ?: -1
    private var selectedId = state?.getLong("mobileSelected") ?: -1L
    private val categoryList = RecyclerView(activity)
    private val channelList = RecyclerView(activity)
    private val categories = CategoryAdapter()
    private val channelAdapter = ChannelAdapter()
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
    private val nav = listOf("Home" to HomeActivity::class.java, "Jio TV" to LiveTvActivity::class.java, "Free TV" to FreeTvActivity::class.java,
        "HD" to HdTvActivity::class.java, "Guide" to GuideActivity::class.java, "Favourites" to FavoritesActivity::class.java)

    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundColor(N.BG)
        addView(activity.mobileTopBar(), LinearLayout.LayoutParams(-1, dp(54)))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(5), dp(12), dp(5)); background = rr(N.SURFACE2, dp(12))
            genreTab.gravity = Gravity.CENTER; languageTab.gravity = Gravity.CENTER
            genreTab.setOnClickListener { switchMode(true) }; languageTab.setOnClickListener { switchMode(false) }
            addView(genreTab, LinearLayout.LayoutParams(0, dp(38), 1f)); addView(languageTab, LinearLayout.LayoutParams(0, dp(38), 1f))
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { setMargins(dp(12), dp(5), dp(12), 0) })
        categoryList.layoutManager = LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
        categoryList.adapter = categories; categoryList.itemAnimator = null
        categoryList.setPadding(dp(8), dp(4), dp(8), dp(4))
        addView(categoryList, LinearLayout.LayoutParams(-1, dp(48)))
        addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(previewPanel())
        }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(4), dp(12), dp(6)) })
        channelList.layoutManager = LinearLayoutManager(context); channelList.adapter = channelAdapter; channelList.itemAnimator = null
        channelList.setPadding(dp(8), dp(4), dp(8), dp(8))
        addView(FrameLayout(context).apply {
            addView(channelList, FrameLayout.LayoutParams(-1, -1))
            addView(signIn, FrameLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(activity.mobileNav(LiveTvActivity::class.java), LinearLayout.LayoutParams(-1, -2))
    }

    private fun previewPanel() = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(4), dp(4), dp(4), dp(8)); background = rr(N.SURFACE2, dp(10))
        val watchOverlay = text("▶  Watch", 13, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; setPadding(dp(22), dp(12), dp(22), dp(12))
            background = rr(0xAA090C14.toInt(), dp(18), 0x55FFFFFF, dp(1)); elevation = dp(4).toFloat()
            setOnClickListener { selected()?.let(::play) }
        }
        val art = object : FrameLayout(context) {
            override fun onMeasure(w: Int, h: Int) { val width = View.MeasureSpec.getSize(w); super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(width * 9 / 16, View.MeasureSpec.EXACTLY)) }
        }.apply {
            background = rr(N.SURFACE, dp(8)); clipRound(dp(8))
            addView(previewLogo, FrameLayout.LayoutParams(dp(48), dp(40), Gravity.CENTER))
            addView(livePreview.view, FrameLayout.LayoutParams(-1, -1))
            addView(watchOverlay, FrameLayout.LayoutParams(dp(142), dp(48), Gravity.CENTER))
            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_audio); setColorFilter(Color.WHITE)
                setPadding(dp(6), dp(6), dp(6), dp(6)); background = rr(0xAA16191F.toInt(), dp(14))
                alpha = if (previewMuted) .65f else 1f; contentDescription = if (previewMuted) "Unmute preview" else "Mute preview"
                setOnClickListener {
                    previewMuted = !previewMuted; livePreview.setMuted(previewMuted)
                    alpha = if (previewMuted) .65f else 1f
                    contentDescription = if (previewMuted) "Unmute preview" else "Mute preview"
                    setImageResource(if (previewMuted) R.drawable.ic_preview_muted else R.drawable.ic_audio)
                }
                setImageResource(if (previewMuted) R.drawable.ic_preview_muted else R.drawable.ic_audio)
            }, FrameLayout.LayoutParams(dp(28), dp(28), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(4), dp(4)) })
            addView(text("LIVE", 9, Color.WHITE, true).apply { setPadding(dp(4), dp(2), dp(4), dp(2)); background = rr(N.LIVE, dp(4)) },
                FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(4), dp(4), 0) })
        }
        addView(art, LinearLayout.LayoutParams(-1, -2))
        addView(previewTag, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        addView(previewName, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        addView(previewShow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        addView(previewTime, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        addView(bar, LinearLayout.LayoutParams(-1, dp(3)).apply { topMargin = dp(5) })
        addView(previewDesc, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        addView(LinearLayout(context).apply {
            fun button(label: String, action: () -> Unit) = text(label, 10, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; background = rr(N.SURFACE, dp(8)); setOnClickListener { action() }
            }
            addView(button("Schedule") { selected()?.let(::schedule) }, LinearLayout.LayoutParams(-1, dp(40)))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    fun resume() {
        foreground = true
        syncSignIn()
        if (!Store.loggedIn) { active = false; livePreview.release(); return }
        active = true
        Catalog.onChange = { updateChannels() }
        Catalog.start(false)
        updateChannels()
    }
    fun pause() { foreground = false; active = false; previewChannelId = null; livePreview.release(); Catalog.onChange = null; previewJob?.cancel(); snapshotJob?.cancel() }
    private fun updateChannels() { all = Catalog.playableChannels(); refresh() }
    fun save(out: Bundle) { out.putBoolean("mobileGenre", genre); out.putInt("mobileCategory", category); out.putLong("mobileSelected", selectedId) }
    fun close() { active = false; livePreview.close(); previewJob?.cancel(); snapshotJob?.cancel(); scope.cancel() }
    private fun selected() = filtered.firstOrNull { it.id == selectedId }
    private fun switchMode(value: Boolean) { if (genre != value) { genre = value; category = -1; Store.prefs.edit().putBoolean("liveByGenre", value).apply(); refresh() } }
    private fun key(ch: Channel) = if (genre) (if (ch.cat in GENRES) ch.cat else 0) else ch.lang
    private fun refresh() {
        genreTab.background = rr(if (genre) N.SEL else N.SURFACE, dp(8)); languageTab.background = rr(if (!genre) N.SEL else N.SURFACE, dp(8))
        val grouped = all.groupBy(::key)
        val keys = if (genre) (GENRES.keys + 0).filter { it in grouped } else grouped.keys.sorted()
        categories.items = listOf(Triple(-1, "All channels", all.size)) + keys.map { Triple(it, if (genre) GENRES[it] ?: "Other" else langName(it), grouped[it]?.size ?: 0) }
        if (categories.items.none { it.first == category } && !Catalog.scanning) category = -1
        categories.notifyDataSetChanged()
        filtered = if (category == -1) all else all.filter { key(it) == category }
        channelAdapter.notifyDataSetChanged()
        if (selectedId !in filtered.map { it.id } && !Catalog.scanning) selectedId = filtered.firstOrNull()?.id ?: -1L
        else if (selectedId == -1L && filtered.isNotEmpty()) selectedId = filtered.first().id
        selected()?.let { bindPreview(it) } ?: clearPreview()
    }
    fun select(id: Long) { if (filtered.any { it.id == id }) { selectedId = id; channelAdapter.notifyDataSetChanged(); selected()?.let(::bindPreview) } }
    private fun bindPreview(ch: Channel) {
        previewJob?.cancel(); snapshotJob?.cancel(); image.setImageDrawable(null); previewLogo.bind(ch)
        if (active && previewChannelId != ch.id) { previewChannelId = ch.id; livePreview.show(ch) }
        previewName.text = "${Catalog.numberOf(ch.id)} · ${Catalog.label(ch)}"
        previewTag.text = listOfNotNull(langName(ch.lang), if (ch.hd) "HD" else null).joinToString(" · ")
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
    private fun play(ch: Channel) { previewChannelId = null; livePreview.release(); activity.startActivityForResult(Intent(activity, PlayerActivity::class.java).putExtra("id", ch.id).putExtra("ids", filtered.map { it.id }.toLongArray()), 1) }
    private fun schedule(ch: Channel) { activity.startActivity(Intent(activity, ScheduleActivity::class.java).putExtra("id", ch.id).putExtra("name", ch.name).putExtra("display_name", Catalog.label(ch)).putExtra("logo", ch.logo)
                        .putExtra("epg_id", ch.epgId.ifEmpty { ch.tvgId }).putExtra("slug", ch.slug).putExtra("channel_number", ch.order).putExtra("language", ch.lang).putExtra("hd", ch.hd).putExtra("category", ch.cat).putExtra("ids", filtered.map { it.id }.toLongArray())) }

    private inner class CategoryAdapter : RecyclerView.Adapter<CategoryAdapter.Holder>() {
        var items = listOf<Triple<Int, String, Int>>()
        inner class Holder(val label: TextView) : RecyclerView.ViewHolder(label)
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder = Holder(text("", 11, N.TEXT2).apply { minHeight = dp(38); gravity = Gravity.CENTER; setPadding(dp(10), dp(4), dp(10), dp(4)); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; background = rr(N.SURFACE, dp(8)); layoutParams = RecyclerView.LayoutParams(-2, dp(36)).apply { marginEnd = dp(6) } })
        override fun onBindViewHolder(h: Holder, pos: Int) {
            val c = items[pos]; h.label.text = "${c.second}  ${c.third}"; h.label.background = rr(if (category == c.first) N.SEL else Color.TRANSPARENT, dp(8))
            h.label.setOnClickListener { category = c.first; refresh(); channelList.scrollToPosition(0) }
        }
    }
    private inner class ChannelAdapter : RecyclerView.Adapter<ChannelAdapter.Holder>() {
        inner class Holder(val row: LinearLayout, val num: TextView, val logo: LogoBox, val name: TextView, val programme: TextView, val progress: android.widget.ProgressBar, val watch: TextView) : RecyclerView.ViewHolder(row) { var job: Job? = null }
        override fun getItemCount() = filtered.size
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder {
            val num = text("", 9, N.MUTED); val logo = LogoBox(activity, 24, 6, N.SURFACE)
            val name = text("", 11, Color.WHITE, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
            val programme = text("", 9, N.MUTED).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
            val progress = android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; progressTintList = android.content.res.ColorStateList.valueOf(N.LIVE) }
            val watch = text("Watch", 9, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(7), dp(6), dp(7), dp(6))
                background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(N.ACCENT, N.CYAN)).apply { cornerRadius = dp(7).toFloat() }
                isFocusable = true
            }
            val row = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(3), dp(5), dp(3), dp(5)); minimumHeight = dp(56)
                addView(num, LinearLayout.LayoutParams(dp(22), -2)); addView(logo, LinearLayout.LayoutParams(dp(24), dp(24)))
                addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(name); addView(programme); addView(progress, LinearLayout.LayoutParams(-1, dp(2)).apply { topMargin = dp(3) }) },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) })
                addView(text("LIVE", 8, Color.WHITE, true).apply { setPadding(dp(3), dp(2), dp(3), dp(2)); background = rr(N.LIVE, dp(4)) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(2) })
                addView(watch, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(5) })
            }
            return Holder(row, num, logo, name, programme, progress, watch)
        }
        override fun onBindViewHolder(h: Holder, pos: Int) {
            h.job?.cancel(); val ch = filtered[pos]
            h.num.text = Catalog.numberOf(ch.id).toString(); h.logo.bindCached(ch); h.name.text = Catalog.label(ch); h.programme.text = ""; h.progress.progress = 0
            h.row.background = rr(if (ch.id == selectedId) N.SEL else Color.TRANSPARENT, dp(8))
            h.row.installChannelRowGestures(onPreview = { select(ch.id) }, onWatch = { play(ch) })
            h.watch.setOnClickListener { play(ch) }
            h.job = scope.launch {
                try {
                    val dao = withContext(Dispatchers.IO) { XmltvDatabase.get(activity).programmes() }
                    dao.observe(ch.id).collect { rows ->
                        if (h.bindingAdapterPosition == RecyclerView.NO_POSITION || filtered.getOrNull(h.bindingAdapterPosition)?.id != ch.id) return@collect
                        val now = System.currentTimeMillis()
                        val show = selectXmltvWindow(rows.map { Program(0, it.title, "", it.startTimeMs, it.stopTimeMs, it.description) }, now).current
                        h.programme.text = show?.title.orEmpty(); h.progress.progress = show?.let { ((now - it.start) * 100 / (it.end - it.start).coerceAtLeast(1)).toInt().coerceIn(0, 100) } ?: 0
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
            }
        }
        override fun onViewRecycled(holder: Holder) { holder.job?.cancel(); super.onViewRecycled(holder) }
    }
}
