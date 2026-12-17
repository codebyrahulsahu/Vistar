package com.vistaar.tv

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** Scrollable phone guide: programme rows are populated from the existing EPG cache. */
internal class MobileGuide(private val activity: Activity) {
    private fun dp(n: Int) = activity.mobileDp(n)
    private var day = 0
    private var channels: List<Channel> = emptyList()
    private val dayLabel = activity.mobileText("Today", 15, Color.WHITE, true).apply { gravity = Gravity.CENTER }
    private val adapter = Rows()
    private val empty = activity.mobileText("Loading channels…", 14, N.MUTED).apply { gravity = Gravity.CENTER }
    private val list = RecyclerView(activity).apply {
        layoutManager = LinearLayoutManager(activity); adapter = this@MobileGuide.adapter
        itemAnimator = null; setPadding(dp(10), 0, dp(10), dp(8)); clipToPadding = false
    }
    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(12), 0)
            addView(activity.mobileText("Guide", 20, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
            fun button(text: String, description: String, action: () -> Unit) = activity.mobileText(text, 18, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; contentDescription = description; setOnClickListener { action() }
            }
            addView(button("‹", "Previous day") { setDay(day - 1) }, LinearLayout.LayoutParams(dp(44), dp(48)))
            addView(dayLabel, LinearLayout.LayoutParams(dp(92), dp(48)))
            addView(button("›", "Next day") { setDay(day + 1) }, LinearLayout.LayoutParams(dp(44), dp(48)))
        }, LinearLayout.LayoutParams(-1, dp(56)))
        addView(android.widget.FrameLayout(context).apply {
            addView(list, android.widget.FrameLayout.LayoutParams(-1, -1))
            addView(empty, android.widget.FrameLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(MobileTabBar(activity, GuideActivity::class.java), LinearLayout.LayoutParams(-1, dp(72)).apply { setMargins(dp(12), 0, dp(12), dp(6)) })
    }
    private fun setDay(value: Int) {
        val next = value.coerceIn(0, 6)
        if (next == day) return
        day = next; dayLabel.text = when (day) { 0 -> "Today"; 1 -> "Tomorrow"; else -> "+$day days" }
        adapter.notifyDataSetChanged()
    }
    fun refresh() {
        val newChannels = (Catalog.playableChannels() + Catalog.freeChannels()).distinctBy { it.id }
        if (channels != newChannels) { channels = newChannels; adapter.notifyDataSetChanged() }
        empty.visibility = if (channels.isEmpty()) View.VISIBLE else View.GONE
        empty.text = if (Catalog.scanning) "Loading channels…" else "No channels available"
    }
    private inner class Rows : RecyclerView.Adapter<Rows.Holder>() {
        inner class Holder(val row: LinearLayout) : RecyclerView.ViewHolder(row) { var channelId = Long.MIN_VALUE; var loadedDay = -1 }
        override fun getItemCount() = channels.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder = Holder(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(8), dp(10), dp(8))
            background = rr(N.SURFACE, dp(12), N.HAIR, dp(1))
            layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = dp(8) }
        })
        override fun onBindViewHolder(holder: Holder, position: Int) {
            val ch = channels[position]; val requestDay = day
            holder.channelId = ch.id; holder.loadedDay = requestDay
            val row = holder.row; row.removeAllViews()
            val channelLine = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
            channelLine.addView(activity.mobileText("${Catalog.numberOf(ch.id)}  ·  ${Catalog.label(ch)}", 14, Color.WHITE, true).apply {
                maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                setOnClickListener { open(ch, null) }
            }, LinearLayout.LayoutParams(0, dp(40), 1f))
            val channelBell = android.widget.ImageView(activity).apply {
                setImageResource(R.drawable.ic_reminder); setColorFilter(N.MUTED); setPadding(dp(10), dp(10), dp(10), dp(10))
                contentDescription = "Remind me about the next programme on ${Catalog.label(ch)}"
                setOnClickListener {
                    ReminderUi.chooseNext(activity, ch)
                }
            }
            channelLine.addView(channelBell, LinearLayout.LayoutParams(dp(40), dp(40)))
            row.addView(channelLine, LinearLayout.LayoutParams(-1, dp(40)))
            val programs = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
            row.addView(HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false; addView(programs) }, LinearLayout.LayoutParams(-1, -2))
            programs.addView(activity.mobileText("Loading guide…", 12, N.MUTED))
            Epg.load(ch.id, requestDay) { items ->
                if (holder.channelId != ch.id || holder.loadedDay != requestDay || activity.isFinishing || activity.isDestroyed) return@load
                programs.removeAllViews()
                if (items.isEmpty()) programs.addView(activity.mobileText("No programme information", 12, N.MUTED))
                items.forEach { program ->
                    programs.addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(7), dp(10), dp(7))
                        background = rr(N.SURFACE2, dp(8), N.HAIR, dp(1))
                        addView(LinearLayout(activity).apply {
                            gravity = Gravity.CENTER_VERTICAL
                            addView(activity.mobileText(program.title, 13, Color.WHITE, true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
                            if (program.start > System.currentTimeMillis()) addView(android.widget.ImageView(activity).apply {
                                setImageResource(R.drawable.ic_reminder)
                                setColorFilter(if (ShowReminders.contains(activity, ch.id, program.start)) Color.WHITE else N.MUTED)
                                contentDescription = "Remind me about ${program.title}"
                                setPadding(dp(7), dp(7), dp(7), dp(7))
                                setOnClickListener { ReminderUi.choose(activity, ch.id, Catalog.label(ch), program) { adapter.notifyDataSetChanged() } }
                            }, LinearLayout.LayoutParams(dp(36), dp(36)))
                        }, LinearLayout.LayoutParams(-1, 0, 1f))
                        addView(activity.mobileText("${fmt(program.start)} – ${fmt(program.end)}", 11, N.MUTED))
                        setOnClickListener { open(ch, program) }
                    }, LinearLayout.LayoutParams(dp(180), dp(72)).apply { marginEnd = dp(6) })
                }
            }
        }
    }
    private fun open(ch: Channel, program: Program?) {
        val now = System.currentTimeMillis()
        if (program != null && program.start > now) return
        if (program != null && program.end <= now && !program.catchup) return
        val intent = Intent(activity, PlayerActivity::class.java).putExtra("id", ch.id).putExtra("ids", channels.map { it.id }.toLongArray())
        if (program != null && program.end <= now) intent.putExtra("replaySrno", program.srno).putExtra("replayTitle", program.title)
            .putExtra("replayShowtime", program.showtime).putExtra("replayStart", program.start).putExtra("replayEnd", program.end).putExtra("replayDesc", program.desc)
        activity.startActivity(intent)
    }
}
