package com.vistaar.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Build
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.content.pm.PackageManager
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.Observer
import androidx.lifecycle.LiveData
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** Search keeps the existing catalogue and history, using a native editable field. */
class SearchActivity : Activity(), RemoteText {
    private lateinit var input: EditText
    private lateinit var clearQuery: View
    private lateinit var results: RecyclerView
    private lateinit var adapter: Results
    private var query = ""
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private val voicePermissionRequest = 312

    private var openKeyboard = true
    private var downloadInfo: LiveData<WorkInfo?>? = null
    private var downloadObserver: Observer<WorkInfo?>? = null
    private var lastDownloadState: WorkInfo.State? = null
    private fun dp(n: Int) = (n * resources.displayMetrics.density + .5f).toInt()
    private fun label(value: String, size: Int, color: Int = N.TEXT) = TextView(this).apply {
        text = value; textSize = size.toFloat(); setTextColor(color)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Store.init(this)
        if (!Store.hasAccess) { startActivity(Intent(this, SplashActivity::class.java)); finish(); return }
        query = state?.getString("query").orEmpty()
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(N.BG) }
        val brand = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), 0, dp(12), 0)
            addView(icon(R.drawable.ic_left, 24, N.TEXT).apply {
                setPadding(dp(9), dp(9), dp(9), dp(9)); contentDescription = "Back"; setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            addView(BrandMark(context), LinearLayout.LayoutParams(dp(27), dp(27)))
            addView(label("Vistaar", 20).apply { setPadding(dp(8), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(icon(R.drawable.ic_settings, 24, N.TEXT).apply {
                val pad = dp(9); setPadding(pad, pad, pad, pad)
                background = rr(N.SURFACE, dp(12)); contentDescription = "Settings"
                setOnClickListener { navigate(SettingsActivity::class.java) }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
        }
        root.addView(brand, LinearLayout.LayoutParams(-1, dp(58)))
        val tabs = LinearLayout(this).apply {
            setPadding(dp(3), dp(3), dp(3), dp(3)); background = rr(N.SURFACE2, dp(14), N.HAIR, dp(1))
            for ((name, res, dest) in listOf(
                Triple("Search", R.drawable.ic_search, SearchActivity::class.java),
                Triple("Jio TV", R.drawable.ic_channels, LiveTvActivity::class.java),
                Triple("TV", R.drawable.ic_channels, FreeTvActivity::class.java),
                Triple("Favourites", R.drawable.ic_star, FavoritesActivity::class.java)
            )) {
                val selected = dest == SearchActivity::class.java
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER
                    background = rr(if (selected) N.SEL else N.SURFACE2, dp(11))
                    isSelected = selected; isFocusable = true; contentDescription = name
                    addView(icon(res, 18, if (selected) N.TEXT else N.TEXT2), LinearLayout.LayoutParams(dp(17), dp(17)))
                    addView(label(name, 13, if (selected) N.TEXT else N.TEXT2).apply { isSingleLine = true }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(6) })
                    setOnClickListener { if (selected) showKeyboard() else navigate(dest) }
                }, LinearLayout.LayoutParams(0, dp(44), 1f))
            }
        }
        root.addView(tabs, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), 0, dp(12), 0) })
        input = EditText(this).apply {
            setSingleLine(); setTextColor(N.TEXT); setHintTextColor(N.MUTED); textSize = 16f
            hint = "Search channels, shows, sports…"; background = null
            inputType = android.text.InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_ACTION_SEARCH
            filters = arrayOf(InputFilter.LengthFilter(40)); setText(query); setSelection(length())
            setPadding(0, 0, 0, 0)
            setOnEditorActionListener { _, action, _ -> if (action == EditorInfo.IME_ACTION_SEARCH) { hideKeyboard(); true } else false }
        }
        clearQuery = icon(R.drawable.ic_close, 18, N.MUTED).apply {
            val pad = dp(12); setPadding(pad, pad, pad, pad); contentDescription = "Clear search text"
            setOnClickListener { setQuery(""); showKeyboard() }
        }
        val box = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, dp(3), 0)
            background = rr(N.SURFACE, dp(14), N.HAIR, dp(1))
            addView(icon(R.drawable.ic_search, 20, N.MUTED), LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) })
            addView(input, LinearLayout.LayoutParams(0, -1, 1f))
            addView(clearQuery, LinearLayout.LayoutParams(dp(44), -1))
            addView(icon(R.drawable.ic_mic, 24, N.TEXT).apply {
                setPadding(dp(10), dp(10), dp(10), dp(10)); contentDescription = "Voice search"
                setOnClickListener { startVoiceSearch() }
            }, LinearLayout.LayoutParams(dp(44), -1))
            addView(label("Guide", 13, N.TEXT).apply {
                gravity = Gravity.CENTER; setPadding(dp(10), 0, dp(10), 0); background = rr(N.SURFACE2, dp(10))
                contentDescription = "Open Guide"
                setOnClickListener { hideKeyboard(); startActivity(Intent(this@SearchActivity, GuideActivity::class.java)) }
            }, LinearLayout.LayoutParams(-2, dp(40)))
            setOnClickListener { showKeyboard() }
        }
        root.addView(box, LinearLayout.LayoutParams(-1, dp(54)).apply { setMargins(dp(12), dp(14), dp(12), dp(8)) })
        adapter = Results()
        val columns = if (resources.configuration.screenWidthDp >= 640) 3 else 2
        results = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(context, columns).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() { override fun getSpanSize(position: Int) = if (position == 0) columns else 1 }
            }
            this.adapter = this@SearchActivity.adapter; itemAnimator = null; clipToPadding = false
            setPadding(dp(8), 0, dp(8), dp(14))
        }
        root.addView(results, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                query = s?.toString().orEmpty(); update(); results.scrollToPosition(0)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        input.requestFocus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && openKeyboard && ::input.isInitialized) { openKeyboard = false; showKeyboard() }
    }
    override fun onResume() {
        super.onResume()
        if (!::input.isInitialized) return
        Catalog.onChange = { update() }; Catalog.start(false); update()
    }
    override fun onPause() { super.onPause(); Catalog.onChange = null; stopVoiceSearch(); if (::input.isInitialized) hideKeyboard() }
    override fun onSaveInstanceState(out: Bundle) { out.putString("query", query); super.onSaveInstanceState(out) }
    override fun onRemoteText(s: String) { if (::input.isInitialized) setQuery(s.take(40)) }

    private fun openSchedule() {
        val channels = (Catalog.all + Catalog.freeChannels()).distinctBy { it.id }
        val selected = channels.firstOrNull { it.id == SelectedChannel.id }
            ?: Catalog.recents().firstOrNull() ?: Catalog.playableChannels().firstOrNull() ?: Catalog.freeChannels().firstOrNull()
        if (selected == null) Toast.makeText(this, "No channel available", Toast.LENGTH_SHORT).show()
        else startActivity(scheduleIntent(this, selected, channels.map { it.id }).putExtra("from_search", true))
    }

    private fun downloadSchedule() {
        downloadObserver?.let { observer -> downloadInfo?.removeObserver(observer) }
        lastDownloadState = null
        val info = WorkManager.getInstance(this).getWorkInfoByIdLiveData(EpgSync.download(applicationContext))
        val observer = Observer<WorkInfo?> { work ->
            if (work != null && work.state != lastDownloadState) {
                lastDownloadState = work.state
                val message = when (work.state) {
                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> "Schedule download queued; waiting for network if needed"
                    WorkInfo.State.RUNNING -> "Downloading schedule…"
                    WorkInfo.State.SUCCEEDED -> "Schedule downloaded"
                    WorkInfo.State.FAILED -> "Schedule download failed"
                    WorkInfo.State.CANCELLED -> "Schedule download cancelled"
                }
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }
        downloadInfo = info; downloadObserver = observer; info.observeForever(observer)
    }

    override fun onDestroy() {
        stopVoiceSearch()
        downloadObserver?.let { downloadInfo?.removeObserver(it) }
        downloadObserver = null; downloadInfo = null
        super.onDestroy()
    }

    private fun stopVoiceSearch() {
        listening = false
        recognizer?.cancel(); recognizer?.destroy(); recognizer = null
        if (::input.isInitialized) input.hint = "Search channels, shows, sports…"
    }

    private fun startVoiceSearch() {
        showKeyboard()
        if (listening) { stopVoiceSearch(); return }
        if (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            Toast.makeText(this, "On-device voice search is unavailable", Toast.LENGTH_SHORT).show(); return
        }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), voicePermissionRequest); return
        }
        try {
            val speech = SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
            recognizer = speech; listening = true; input.hint = "Listening…"
            speech.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onError(error: Int) {
                    if (!listening) return
                    stopVoiceSearch(); Toast.makeText(this@SearchActivity, "Voice search unavailable or no speech heard", Toast.LENGTH_SHORT).show()
                }
                override fun onResults(results: Bundle?) {
                    if (!listening) return
                    val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                    stopVoiceSearch(); if (!text.isNullOrBlank()) setQuery(normalizeVoiceNumber(text).take(40))
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    if (!listening) return
                    partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        ?.takeIf { it.isNotBlank() }?.let { setQuery(normalizeVoiceNumber(it).take(40)) }
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            speech.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true))
        } catch (_: Exception) { stopVoiceSearch(); Toast.makeText(this, "On-device voice search is unavailable", Toast.LENGTH_SHORT).show() }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == voicePermissionRequest && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) startVoiceSearch()
    }

    private fun showKeyboard() {
        input.requestFocus()
        input.post { if (input.hasFocus() && input.hasWindowFocus()) (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
    }
    private fun hideKeyboard() { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0) }
    private fun navigate(to: Class<*>) { hideKeyboard(); goTo(to) }
    private fun setQuery(value: String) { input.setText(value); input.setSelection(input.length()) }
    private fun recentQueries() = Store.prefs.getString("queries", "").orEmpty().split("|").filter { it.isNotBlank() }
    private fun setHistory(history: List<String>) { Store.prefs.edit().putString("queries", history.joinToString("|")).apply() }
    private fun open(ch: Channel) {
        if (query.isNotBlank()) setHistory((listOf(query.trim()) + recentQueries().filter { it != query.trim() }).take(5))
        hideKeyboard()
        startActivity(Intent(this, PlayerActivity::class.java).putExtra("id", ch.id))
    }
    private fun update() {
        if (!::adapter.isInitialized) return
        clearQuery.visibility = if (query.isEmpty()) View.INVISIBLE else View.VISIBLE
        val playable = Catalog.playableChannels()
        // Precompute the displayed numbers once rather than scanning the catalogue for every row.
        val numberQuery = query.trim().takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }
        val numberById = if (numberQuery == null) emptyMap() else
            Catalog.numberedChannels().mapIndexed { i, ch -> ch.id to i + 1 }.toMap()
        // Keep existing matching and suggestion order; the Trending heading is a display label only.
        adapter.items = if (query.isBlank()) Catalog.recents()
            else (playable + Catalog.freeChannels()).filter { it.name.contains(query.trim(), ignoreCase = true) || Catalog.label(it).contains(query.trim(), ignoreCase = true) || (numberQuery != null && searchMatchesChannelNumber(numberQuery, numberById[it.id] ?: 0)) }
        adapter.notifyDataSetChanged()
    }

    private inner class Results : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var items: List<Channel> = emptyList()
        override fun getItemCount() = items.size + 1
        override fun getItemViewType(position: Int) = if (position == 0) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val layout = LinearLayout(this@SearchActivity).apply {
                orientation = if (type == 0) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                layoutParams = RecyclerView.LayoutParams(-1, -2).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
            }
            return object : RecyclerView.ViewHolder(layout) {}
        }
        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val row = holder.itemView as LinearLayout
            row.removeAllViews()
            if (position == 0) { bindHeader(row); return }
            val c = items[position - 1]
            row.gravity = Gravity.CENTER_VERTICAL; row.minimumHeight = dp(64)
            row.setPadding(dp(8), dp(9), dp(8), dp(9)); row.background = rr(N.SURFACE, dp(13), N.HAIR, dp(1))
            row.addView(LogoBox(this@SearchActivity, dp(36), dp(7), N.SURFACE2).apply { bind(c) }, LinearLayout.LayoutParams(dp(36), dp(36)))
            row.addView(LinearLayout(this@SearchActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(Catalog.label(c), 13).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
                addView(label((if (c.id < 0) "TV" else "Jio TV") + (if (c.hd) " · HD" else "") + " · LIVE", 11, N.MUTED).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(7); marginEnd = dp(3) })
            if (query.isBlank()) row.addView(icon(R.drawable.ic_close, 18, N.MUTED).apply {
                setPadding(dp(8), dp(8), dp(8), dp(8)); contentDescription = "Remove ${Catalog.label(c)} from recently watched"
                setOnClickListener { Catalog.removeRecent(c.id); update() }
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            else row.addView(icon(R.drawable.ic_right, 14, N.MUTED), LinearLayout.LayoutParams(dp(13), dp(13)))
            row.isFocusable = true; row.setOnClickListener { open(c) }; row.setOnLongClickListener { Catalog.toggleFav(c.id); update(); true }
        }
    }

    private fun bindHeader(root: LinearLayout) {
        val history = recentQueries()
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(icon(R.drawable.ic_history, 20, N.TEXT2), LinearLayout.LayoutParams(dp(20), dp(20)))
            addView(label("Recent Searches", 16).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(7) })
            addView(label("Clear All", 13, N.TEXT2).apply {
                gravity = Gravity.CENTER; minHeight = dp(44); setPadding(dp(8), 0, dp(4), 0); isEnabled = history.isNotEmpty()
                setOnClickListener { setHistory(emptyList()); update() }
            }, LinearLayout.LayoutParams(-2, dp(44)))
        })
        if (history.isNotEmpty()) {
            val columns = if (resources.configuration.screenWidthDp >= 420) 3 else 2
            history.chunked(columns).forEach { terms ->
                root.addView(LinearLayout(this).apply {
                    for (term in terms) addView(LinearLayout(context).apply {
                        gravity = Gravity.CENTER_VERTICAL; background = rr(N.SURFACE, dp(20), N.HAIR, dp(1)); setPadding(dp(8), 0, 0, 0)
                        addView(icon(R.drawable.ic_search, 14, N.MUTED), LinearLayout.LayoutParams(dp(14), dp(14)))
                        addView(label(term, 12).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(5) })
                        addView(icon(R.drawable.ic_close, 16, N.MUTED).apply {
                            val pad = dp(10); setPadding(pad, pad, pad, pad); contentDescription = "Remove $term from recent searches"
                            setOnClickListener { setHistory(recentQueries().filter { it != term }); update() }
                        }, LinearLayout.LayoutParams(dp(38), dp(42)))
                        setOnClickListener { setQuery(term); showKeyboard() }
                    }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(6) })
                    repeat(columns - terms.size) { addView(View(context), LinearLayout.LayoutParams(0, dp(42), 1f)) }
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            }
        }
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(label(if (query.isBlank()) "Recently Watched" else "Channels  ·  ${adapter.items.size}", 16).apply {
                setTypeface(typeface, android.graphics.Typeface.BOLD)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            if (query.isBlank() && adapter.items.isNotEmpty()) addView(label("Clear All", 13, N.TEXT2).apply {
                gravity = Gravity.CENTER; minHeight = dp(44); contentDescription = "Clear recently watched"
                setOnClickListener { Catalog.clearRecents(); update() }
            }, LinearLayout.LayoutParams(-2, dp(44)))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12); bottomMargin = dp(4) })
        if (query.isBlank() && adapter.items.isEmpty()) root.addView(label("No recently watched channels", 14, N.MUTED))
        if (query.isNotBlank() && adapter.items.isEmpty()) root.addView(label(
            if (Catalog.scanning) "No match yet. Still checking which channels your plan includes." else "No matches for “${query.trim()}”. Try a channel name.", 14, N.MUTED))
    }
}
