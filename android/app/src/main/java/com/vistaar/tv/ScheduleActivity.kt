package com.vistaar.tv

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.text.TextWatcher
import android.text.Editable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Portrait schedule, backed only by the local XMLTV cache and local reminders. */
class ScheduleActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var channel: Channel
    private lateinit var days: LinearLayout
    private lateinit var empty: TextView
    private lateinit var adapter: ScheduleAdapter
    private lateinit var selectedList: RecyclerView
    private lateinit var searchList: RecyclerView
    private val searchAdapter = GlobalScheduleAdapter()
    private var searchJob: Job? = null
    private var searchQuery = ""
    private var all: List<Program> = emptyList()
    private val jioToday = MutableStateFlow<List<Program>?>(null)
    private var selectedDay = 0L
    private var pending: Program? = null
    private val permissionCode = 821
    private fun dp(n: Int) = mobileDp(n)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Store.init(this)
        val id = intent.getLongExtra("id", 0L)
        if (id == 0L) { finish(); return }
        channel = Channel(id, intent.getStringExtra("name").orEmpty(), 0, intent.getIntExtra("language", 0),
            intent.getBooleanExtra("hd", false), intent.getStringExtra("logo").orEmpty(), cat = intent.getIntExtra("category", 0))
        selectedDay = state?.getLong("day") ?: dayStart(System.currentTimeMillis())
        adapter = ScheduleAdapter()
        days = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        empty = mobileText("No schedule available for ${intent.getStringExtra("display_name") ?: channel.name}", 14, N.MUTED).apply {
            gravity = Gravity.CENTER; visibility = View.GONE; setPadding(dp(16), dp(30), dp(16), dp(30))
        }
        selectedList = RecyclerView(this).apply { layoutManager = LinearLayoutManager(context); adapter = this@ScheduleActivity.adapter; itemAnimator = null }
        searchList = RecyclerView(this).apply { layoutManager = LinearLayoutManager(context); adapter = searchAdapter; itemAnimator = null; visibility = View.GONE }
        val search = EditText(this).apply {
            hint = "Search shows across channels"; setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(N.MUTED)
            textSize = 14f; setPadding(dp(12), 0, dp(12), 0); background = rr(N.SURFACE, dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { updateSearch(s?.toString().orEmpty()) }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
            addView(header(), LinearLayout.LayoutParams(-1, dp(54)))
            addView(nav(), LinearLayout.LayoutParams(-1, dp(48)))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(10), dp(12), dp(10)); background = rr(N.SURFACE2, dp(12))
                addView(LogoBox(context, 42, 12, N.SURFACE).apply { bindCached(channel) }, LinearLayout.LayoutParams(dp(42), dp(42)))
                addView(mobileText("${Catalog.label(channel)} · Schedule", 16, Color.WHITE, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10); marginEnd = dp(6) })
                addView(mobileText("← Jio TV", 12, N.TEXT2, true).apply {
                    gravity = Gravity.CENTER; setPadding(dp(8), dp(8), dp(8), dp(8)); background = rr(N.SURFACE, dp(16)); setOnClickListener { finish() }
                })
            }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(12), dp(12), 0) })
            addView(search, LinearLayout.LayoutParams(-1, dp(44)).apply { setMargins(dp(12), dp(8), dp(12), 0) })
            addView(HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false; addView(days)
            }, LinearLayout.LayoutParams(-1, dp(56)).apply { setMargins(dp(12), dp(4), dp(12), 0) })
            addView(FrameLayout(context).apply {
                addView(selectedList, FrameLayout.LayoutParams(-1, -1)); addView(searchList, FrameLayout.LayoutParams(-1, -1)); addView(empty, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            }, LinearLayout.LayoutParams(-1, 0, 1f).apply { setMargins(dp(12), 0, dp(12), 0) })
        })
        observeSchedule()
    }

    private fun header() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(10), 0)
        addView(BrandMark(context), LinearLayout.LayoutParams(dp(28), dp(28)))
        addView(mobileText("Vistaar", 20, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(9) })
        fun icon(res: Int, label: String, action: () -> Unit) = ImageView(context).apply {
            setImageResource(res); setColorFilter(Color.WHITE); setPadding(dp(10), dp(10), dp(10), dp(10)); contentDescription = label; setOnClickListener { action() }
        }
        addView(icon(R.drawable.ic_search, "Search") { startActivity(Intent(this@ScheduleActivity, SearchActivity::class.java)) }, LinearLayout.LayoutParams(dp(44), dp(44)))
        addView(icon(R.drawable.ic_settings, "Settings") { startActivity(Intent(this@ScheduleActivity, SettingsActivity::class.java)) }, LinearLayout.LayoutParams(dp(44), dp(44)))
    }

    private fun nav() = HorizontalScrollView(this).apply {
        isHorizontalScrollBarEnabled = false
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(10), 0)
            val entries = listOf("Home" to HomeActivity::class.java, "Jio TV" to LiveTvActivity::class.java,
                "TV" to FreeTvActivity::class.java, "Favourites" to FavoritesActivity::class.java, "Schedule" to ScheduleActivity::class.java)
            entries.forEach { (label, target) ->
                addView(mobileText(label, 12, if (label == "Schedule") Color.WHITE else N.TEXT2, true).apply {
                    gravity = Gravity.CENTER; setPadding(dp(12), 0, dp(12), 0); background = rr(if (label == "Schedule") N.SEL else N.SURFACE2, dp(14))
                    setOnClickListener {
                        if (label == "Jio TV") finish()
                        else if (label != "Schedule") startActivity(Intent(this@ScheduleActivity, target))
                    }
                }, LinearLayout.LayoutParams(-2, dp(38)).apply { marginEnd = dp(5) })
            }
        })
        post { fullScroll(View.FOCUS_RIGHT) }
    }

    private fun observeSchedule() {
        scope.launch {
            val selected = ScheduleChannel(channel.id, intent.getStringExtra("epg_id").orEmpty(),
                intent.getStringExtra("slug").orEmpty(), intent.getIntExtra("channel_number", 0), channel.name)
            jioToday.value = withContext(Dispatchers.IO) { Api.scheduleEpg(selected, dayStart(System.currentTimeMillis())) }
        }
        scope.launch {
            try {
                val dao = withContext(Dispatchers.IO) { XmltvDatabase.get(applicationContext).programmes() }
                val clock = flow { while (true) { emit(System.currentTimeMillis()); delay(30_000) } }
                dao.observe(channel.id).combine(clock) { entries, _ -> entries }.combine(jioToday) { entries, remote ->
                    val today = dayStart(System.currentTimeMillis())
                    val tomorrow = Calendar.getInstance().apply { timeInMillis = today; add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
                    val local = entries.map { Program(0, it.title, "", it.startTimeMs, it.stopTimeMs, it.description) }
                    if (remote == null) local else local.filter { it.start >= tomorrow || it.end <= today } + remote
                }.flowOn(Dispatchers.Default).collect { programmes -> all = programmes; render() }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { all = emptyList(); render() }
        }
    }

    private fun render() {
        val today = dayStart(System.currentTimeMillis())
        val available = (listOf(today) + all.filter { it.end > System.currentTimeMillis() }.map { dayStart(it.start) }.filter { it >= today }).distinct().sorted()
        if (selectedDay !in available) selectedDay = today
        days.removeAllViews()
        available.forEach { day ->
            days.addView(mobileText(if (day == today) "Today" else SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(day), 13,
                if (day == selectedDay) Color.WHITE else N.TEXT2, true).apply {
                gravity = Gravity.CENTER; setPadding(dp(14), 0, dp(14), 0); background = rr(if (day == selectedDay) N.SEL else N.SURFACE, dp(18))
                setOnClickListener { selectedDay = day; render() }
            }, LinearLayout.LayoutParams(-2, dp(38)).apply { marginEnd = dp(8) })
        }
        val end = Calendar.getInstance().apply { timeInMillis = selectedDay; add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
        val shown = all.filter { it.start < end && it.end > selectedDay }.sortedBy { it.start }
        adapter.items = shown; adapter.notifyDataSetChanged()
        if (searchQuery.isBlank()) empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateSearch(value: String) {
        searchQuery = value.trim(); searchJob?.cancel()
        selectedList.visibility = if (searchQuery.isEmpty()) View.VISIBLE else View.GONE
        searchList.visibility = if (searchQuery.isEmpty()) View.GONE else View.VISIBLE
        if (searchQuery.isEmpty()) {
            empty.text = "No schedule available for ${intent.getStringExtra("display_name") ?: channel.name}"
            render(); return
        }
        empty.text = "No matching shows"
        searchAdapter.items = emptyList(); searchAdapter.notifyDataSetChanged(); empty.visibility = View.GONE
        val query = searchQuery
        searchJob = scope.launch {
            try {
                val dao = withContext(Dispatchers.IO) { XmltvDatabase.get(applicationContext).programmes() }
                dao.searchTitles(query).collect { entries ->
                    if (query != searchQuery) return@collect
                    val byId = (Catalog.all + Free.shown).associateBy { it.id }
                    searchAdapter.items = entries.mapNotNull { entry -> byId[entry.channelId]?.let { ch -> ch to entry } }
                    searchAdapter.notifyDataSetChanged()
                    empty.visibility = if (searchAdapter.items.isEmpty()) View.VISIBLE else View.GONE
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { if (query == searchQuery) empty.visibility = View.VISIBLE }
        }
    }

    private inner class GlobalScheduleAdapter : RecyclerView.Adapter<GlobalScheduleAdapter.Holder>() {
        var items: List<Pair<Channel, XmltvEntry>> = emptyList()
        inner class Holder(val row: LinearLayout, val title: TextView, val info: TextView) : RecyclerView.ViewHolder(row)
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val title = mobileText("", 15, Color.WHITE, true)
            val info = mobileText("", 12, N.MUTED)
            val row = LinearLayout(this@ScheduleActivity).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(12), dp(12), dp(12)); background = rr(N.SURFACE, dp(12))
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                addView(title); addView(info, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            }
            return Holder(row, title, info)
        }
        override fun onBindViewHolder(h: Holder, position: Int) {
            val (ch, show) = items[position]
            val time = DateFormat.getTimeInstance(DateFormat.SHORT)
            h.title.text = show.title
            h.info.text = "${Catalog.label(ch)} · ${time.format(show.startTimeMs)} – ${time.format(show.stopTimeMs)}"
            h.row.setOnClickListener {
                val ids = (listOf(ch.id) + (Catalog.playableChannels() + Catalog.freeChannels()).map { it.id }).distinct().toLongArray()
                startActivity(Intent(this@ScheduleActivity, PlayerActivity::class.java).putExtra("id", ch.id).putExtra("ids", ids))
            }
        }
    }

    private fun dayStart(time: Long) = Calendar.getInstance().apply {
        timeInMillis = time; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun toggleReminder(show: Program) {
        if (ShowReminders.contains(this, channel.id, show.start)) { ShowReminders.cancel(this, channel.id, show.start); adapter.notifyDataSetChanged(); return }
        if (reminderFireAt(show.start, System.currentTimeMillis()) == null) { Toast.makeText(this, "Too late to set a five-minute reminder", Toast.LENGTH_SHORT).show(); return }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pending = show; requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), permissionCode)
        } else saveReminder(show)
    }
    private fun saveReminder(show: Program) {
        if (!ShowReminders.schedule(this, channel.id, Catalog.label(channel), show)) Toast.makeText(this, "Could not set reminder", Toast.LENGTH_SHORT).show()
        adapter.notifyDataSetChanged()
    }
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionCode) {
            val show = pending; pending = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && show != null && all.any { it.start == show.start && it.title == show.title }) saveReminder(show)
        }
    }
    override fun onSaveInstanceState(state: Bundle) { state.putLong("day", selectedDay); super.onSaveInstanceState(state) }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private inner class ScheduleAdapter : RecyclerView.Adapter<ScheduleAdapter.Holder>() {
        var items: List<Program> = emptyList()
        inner class Holder(val row: LinearLayout, val time: TextView, val title: TextView, val detail: TextView, val status: TextView, val bell: ImageView) : RecyclerView.ViewHolder(row)
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val time = mobileText("", 13, N.TEXT2, true)
            val title = mobileText("", 15, Color.WHITE, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
            val detail = mobileText("", 12, N.MUTED).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
            val live = mobileText("LIVE", 10, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(dp(6), dp(3), dp(6), dp(3)); background = rr(N.LIVE, dp(6)) }
            val bell = ImageView(this@ScheduleActivity).apply { setImageResource(R.drawable.ic_reminder); setPadding(dp(10), dp(10), dp(10), dp(10)) }
            val row = LinearLayout(this@ScheduleActivity).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(12), dp(8), dp(12)); background = rr(N.SURFACE, dp(12))
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
                addView(time, LinearLayout.LayoutParams(dp(68), -2))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; addView(title); addView(detail, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(live, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
                addView(bell, LinearLayout.LayoutParams(dp(44), dp(44)))
            }
            return Holder(row, time, title, detail, live, bell)
        }
        override fun onBindViewHolder(h: Holder, position: Int) {
            val show = items[position]; val now = System.currentTimeMillis(); val live = show.start <= now && now < show.end
            h.time.text = DateFormat.getTimeInstance(DateFormat.SHORT).format(show.start)
            h.title.text = show.title
            h.detail.text = listOf("${DateFormat.getTimeInstance(DateFormat.SHORT).format(show.start)} – ${DateFormat.getTimeInstance(DateFormat.SHORT).format(show.end)}", show.desc.takeIf { it.isNotBlank() }).filterNotNull().joinToString(" · ")
            h.status.visibility = if (live) View.VISIBLE else View.GONE
            h.bell.visibility = if (show.start > now) View.VISIBLE else View.GONE
            val saved = ShowReminders.contains(this@ScheduleActivity, channel.id, show.start)
            h.bell.setColorFilter(if (saved) Color.WHITE else N.MUTED); h.bell.contentDescription = if (saved) "Cancel show reminder" else "Set show reminder"
            h.bell.setOnClickListener { toggleReminder(show) }
            h.row.setOnClickListener {
                if (System.currentTimeMillis() in show.start until show.end) startActivity(Intent(this@ScheduleActivity, PlayerActivity::class.java)
                    .putExtra("id", channel.id).putExtra("ids", intent.getLongArrayExtra("ids")))
            }
        }
    }
}
