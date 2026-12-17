package com.vistaar.tv

import android.app.Activity
import android.app.AlertDialog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.SystemClock
import android.media.projection.MediaProjectionManager
import android.widget.Toast
import android.app.PictureInPictureParams
import android.app.PendingIntent
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.TransitionDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.GestureDetector
import android.view.SurfaceView
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.ViewConfiguration
import android.media.AudioManager
import kotlin.math.roundToInt
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** The live player: playback logic unchanged, with an overlay for info, controls, a side sheet and an error card. */
class PlayerActivity : Activity() {
    private data class Item(val label: String, val sub: String = "", val checked: Boolean = false)
    private data class Track(val group: TrackGroup, val index: Int, val format: Format)

    private lateinit var touchControls: LinearLayout
    private lateinit var touchControlStack: LinearLayout
    private lateinit var mobileSeek: android.widget.SeekBar
    private lateinit var mobileSeekTime: TextView
    private lateinit var mobileSeekEnd: TextView
    private lateinit var mobileGoLive: TextView
    private lateinit var seekIndicator: TextView
    private var seekingMobile = false
    private lateinit var mobileHeader: LinearLayout
    private lateinit var centerControls: LinearLayout
    private lateinit var mobileTitle: TextView
    private lateinit var unlockControl: View
    private var controlsLocked = false
    private var touchVisible = true
    private lateinit var numberHud: TextView
    private var numberPad: View? = null
    private var numberPadToggle: View? = null
    private var numberPadExpanded = false
    private var numberInput = ""
    private var numberedChannels: List<Channel> = emptyList()
    private val finishNumberEntry = Runnable { tuneEnteredNumber() }
    private val hideNumberHud = Runnable { if (::numberHud.isInitialized) numberHud.visibility = View.GONE }

    private fun clearNumberEntry() {
        ui.removeCallbacks(finishNumberEntry); ui.removeCallbacks(hideNumberHud); numberInput = ""
        if (::numberHud.isInitialized) numberHud.visibility = View.GONE
        numberPadExpanded = false; numberPad?.animate()?.cancel(); numberPad?.visibility = View.GONE
    }
    private fun appendChannelDigit(digit: Int) {
        if (digit !in 0..9 || !::numberHud.isInitialized || controlsLocked || isFinishing ||
            (Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode)) return
        if (numberInput.length >= 9) return
        ui.removeCallbacks(hideNumberHud); ui.removeCallbacks(finishNumberEntry)
        numberInput += digit.toString()
        renderNumberInput()
        ui.postDelayed(finishNumberEntry, 1_250)
        resetMobileAutoHide()
    }
    private fun eraseChannelDigit() {
        if (numberInput.isEmpty()) return
        ui.removeCallbacks(finishNumberEntry); ui.removeCallbacks(hideNumberHud)
        numberInput = numberInput.dropLast(1)
        if (numberInput.isEmpty()) numberHud.visibility = View.GONE
        else { renderNumberInput(); ui.postDelayed(finishNumberEntry, 1_250) }
        resetMobileAutoHide()
    }
    private fun renderNumberInput() {
        val match = universalChannelIndex(numberInput, numberedChannels.size)?.let { numberedChannels.getOrNull(it) }
        numberHud.text = if (match != null) "$numberInput · ${Catalog.label(match)} · ${if (match.id < 0) "TV" else "Jio TV"}${if (match.hd) " HD" else ""}" else numberInput
        numberHud.visibility = View.VISIBLE
    }
    private fun tuneEnteredNumber() {
        ui.removeCallbacks(finishNumberEntry)
        if (numberInput.isEmpty() || isFinishing || isDestroyed ||
            (Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode)) return
        val entered = numberInput
        val channel = universalChannelIndex(entered, numberedChannels.size)?.let { numberedChannels.getOrNull(it) }
        numberInput = ""
        if (channel == null) numberHud.text = "$entered · Channel not found"
        else {
            numberHud.text = "$entered · ${Catalog.label(channel)}"
            var target = channels.indexOfFirst { it.id == channel.id }
            if (target < 0) {
                val currentId = channels[index].id
                channels = numberedChannels
                index = channels.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
                target = channels.indexOfFirst { it.id == channel.id }
            }
            if (target != index || replay != null) switchToChannel(target)
        }
        numberHud.visibility = View.VISIBLE
        ui.removeCallbacks(hideNumberHud); ui.postDelayed(hideNumberHud, 1_600)
        resetMobileAutoHide()
    }
    private fun makeNumberHud() = mobileText("", 14, Color.WHITE, true).apply {
        gravity = Gravity.CENTER; visibility = View.GONE; maxLines = 2; ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(10), dp(6), dp(10), dp(6)); background = rr(0xD916191F.toInt(), dp(10), 0x33FFFFFF, dp(1))
        contentDescription = "Channel number"
        numberHud = this
    }
    private fun createNumberPad(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; visibility = View.GONE
        setPadding(dp(3), dp(3), dp(3), dp(3)); background = rr(0xE016191F.toInt(), dp(10), 0x33FFFFFF, dp(1))
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "OK"), listOf("Clear", "Close")).forEach { entries ->
            addView(LinearLayout(context).apply {
                entries.forEach { label ->
                    addView(mobileText(label, 12, Color.WHITE, true).apply {
                        gravity = Gravity.CENTER; contentDescription = when (label) { "⌫" -> "Delete digit"; "OK" -> "Tune channel"; "Clear" -> "Clear digits"; "Close" -> "Close keypad"; else -> "Digit $label" }
                        setOnClickListener {
                            when (label) {
                                "⌫" -> eraseChannelDigit()
                                "OK" -> tuneEnteredNumber()
                                "Clear" -> { numberInput = ""; ui.removeCallbacks(finishNumberEntry); ui.removeCallbacks(hideNumberHud); numberHud.visibility = View.GONE; resetMobileAutoHide() }
                                "Close" -> { clearNumberEntry(); resetMobileAutoHide() }
                                else -> appendChannelDigit(label.toInt())
                            }
                        }
                    }, LinearLayout.LayoutParams(0, dp(38), 1f))
                }
            }, LinearLayout.LayoutParams(-1, dp(38)))
        }
    }

    private fun setNumberPadVisible(show: Boolean) {
        val pad = numberPad ?: return
        numberPadExpanded = show
        pad.animate().cancel()
        if (show) {
            pad.visibility = View.VISIBLE; pad.alpha = 0f; pad.scaleX = .9f; pad.scaleY = .9f; pad.translationY = dp(10).toFloat()
            pad.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(180).start()
        } else {
            pad.animate().alpha(0f).scaleX(.9f).scaleY(.9f).translationY(dp(10).toFloat()).setDuration(150)
                .withEndAction { if (!numberPadExpanded) pad.visibility = View.GONE }.start()
        }
    }

    private var interactingWithControls = false
    private val autoHideMobile = Runnable {
        if (canAutoHideMobile()) showMobileControls(false)
    }
    private fun canAutoHideMobile(): Boolean = phone && ::touchControls.isInitialized && touchVisible &&
        !controlsLocked && !interactingWithControls && !seekingMobile && !numberPadExpanded && playerScreenStarted && window.decorView.hasWindowFocus() &&
        ::player.isInitialized && player.playWhenReady && player.playbackState == Player.STATE_READY &&
        !resolvingLive && !panelOpen && (qualityPopup?.isShowing != true) &&
        (!::errorCard.isInitialized || !errorShown) &&
        (Build.VERSION.SDK_INT < 26 || !isInPictureInPictureMode)
    private fun resetMobileAutoHide() {
        ui.removeCallbacks(autoHideMobile)
        if (canAutoHideMobile()) ui.postDelayed(autoHideMobile, 1_500)
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (phone) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) { interactingWithControls = true; ui.removeCallbacks(autoHideMobile) }
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) interactingWithControls = false
        }
        val handled = super.dispatchTouchEvent(event)
        if (phone && (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL)) resetMobileAutoHide()
        return handled
    }
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) ui.removeCallbacks(autoHideMobile) else resetMobileAutoHide()
    }
    private lateinit var playPauseButton: TextView
    private lateinit var playPauseIcon: ImageView
    private lateinit var liveBadgeMobile: TextView
    private var recordCard: LinearLayout? = null
    private var recordStatus: TextView? = null
    private var recordRequestPending = false
    private var recordChannel = -1L
    private var pendingResume = C.TIME_UNSET
    private var resolvedGeneration = -1
    private var lastSaveAt = 0L
    private val audioRequestCode = 805
    private val recordRequestCode = 804
    private var resumeAfterBackground = false
    private val pipAction = "com.vistaar.mobile.PIP_TOGGLE"
    private var pipReceiverRegistered = false
    private var wasInPip = false
    private var leavingForChannels = false
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != pipAction || !::player.isInitialized || Build.VERSION.SDK_INT < 26 || !isInPictureInPictureMode) return
            when (pipCommand(intent.getStringExtra("command"))) {
                PipCommand.PREVIOUS -> switchAdjacentChannel(-1)
                PipCommand.NEXT -> switchAdjacentChannel(1)
                PipCommand.TOGGLE -> if (player.playWhenReady) player.pause() else player.play()
                null -> return
            }
            updatePipParams()
        }
    }
    private var sleepDeadline = 0L
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val dataSaverEnabled get() = Store.prefs.getBoolean("mobileDataSaver", false)
    private val sleepExpiry = Runnable {
        if (sleepDeadline != 0L && SystemClock.elapsedRealtime() >= sleepDeadline) {
            sleepDeadline = 0L
            ++gen // invalidate in-flight resolution and delayed reconnects
            browseSnapshots?.pause()
            stopVideoRecording()
            if (::player.isInitialized) player.pause()
            finish()
        }
    }
    private var immersive = false
    private var homeLandscapeArmed = false
    private val homeOrientation by lazy {
        object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                if (isPhysicalLandscape(orientation)) homeLandscapeArmed = true
                else if (homeLandscapeArmed && isPhysicalPortrait(orientation) && !isFinishing &&
                    !(Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode)) {
                    homeLandscapeArmed = false; finish()
                }
            }
        }
    }
    private var landscapeFullscreen = false
    private val portraitPlayer get() = phone && portraitMode && !intent.getBooleanExtra("inline_origin", false)
    private lateinit var phoneRoot: LinearLayout
    private lateinit var videoStage: FrameLayout
    private lateinit var bufferingOverlay: SignalBufferingOverlay
    private var loadCountdown: LoadCountdown? = null
    private var waitingForFirstFrame = false
    private var playerScreenStarted = false
    private lateinit var slowStreamPill: TextView
    private val showSlowStream = Runnable {
        if (shouldShowBuffering() && ::slowStreamPill.isInitialized && nextSameCategory() != null) {
            slowStreamPill.visibility = View.VISIBLE
            slowStreamPill.alpha = 0f
            slowStreamPill.animate().alpha(1f).setDuration(220).start()
        }
    }
    private fun nextSameCategory(): Int? {
        if (index !in channels.indices) return null
        val allowed = browseChannels(channels, channels[index], Free.cats, GENRES).map { it.id }.toSet()
        return (1 until channels.size).map { (index + it) % channels.size }.firstOrNull { channels[it].id in allowed }
    }
    private var bufferingRequested = false
    private var resolvingLive = false
    private val showBuffering = Runnable {
        if (shouldShowBuffering()) bufferingOverlay.show()
    }
    private lateinit var landscapeControls: FrameLayout
    private lateinit var portraitControls: FrameLayout
    private lateinit var portraitDetails: android.widget.ScrollView
    private lateinit var detailTitle: TextView
    private lateinit var detailMeta: TextView
    private lateinit var detailEpgRow: LinearLayout
    private lateinit var detailEpgText: TextView
    private lateinit var reminderBell: ImageView
    private val xmltvScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var xmltvJob: Job? = null
    private var xmltvWindow = XmltvWindow(null, null)
    private var lastEpgUiState = ""
    private var pendingShowReminder: Pair<Long, Program>? = null
    private val reminderPermissionCode = 806
    private lateinit var detailDescription: TextView
    private lateinit var browseChannelList: LinearLayout
    private lateinit var browseArrow: TextView
    private var browseExpanded = true
    private var browseAnimation: ValueAnimator? = null
    private var previewScreenResumed = false
    private data class BrowseCard(val channel: Channel, val thumbnail: FrameLayout, val image: ImageView, var bitmap: Bitmap? = null)
    private val browseCards = mutableListOf<BrowseCard>()
    private var browseMatches: List<Channel> = emptyList()
    private var browseSnapshots: BrowseSnapshots? = null
    private var thumbnailReadyGeneration = -1
    private lateinit var audioShortcut: ImageView
    private var qualityPopup: android.widget.PopupWindow? = null
    private val phone get() = resources.configuration.smallestScreenWidthDp < 600
    private val canFloat get() = Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private val touchTick = object : Runnable {
        override fun run() { updateTouchControls(); saveLivePosition(false); ui.postDelayed(this, 1000) }
    }

    private lateinit var player: ExoPlayer
    private lateinit var pv: PlayerView
    private lateinit var hud: FrameLayout
    private lateinit var logo: LogoBox
    private lateinit var chName: TextView
    private lateinit var chNum: TextView
    private lateinit var star: ImageView
    private lateinit var title: TextView
    private lateinit var meta: TextView
    private lateinit var liveTag: View
    private lateinit var tStart: TextView
    private lateinit var tEnd: TextView
    private lateinit var bar: Bar
    private lateinit var qualityBtn: View
    private lateinit var guideBtn: View
    private lateinit var watchLiveBtn: View
    private lateinit var qualityLabel: TextView
    private lateinit var aspectLabel: TextView
    private lateinit var favIcon: ImageView
    private lateinit var favLabel: TextView
    private lateinit var panel: LinearLayout
    private lateinit var panelTitle: TextView
    private lateinit var panelList: RecyclerView
    private lateinit var errorCard: FrameLayout
    private lateinit var noAudio: TextView
    private lateinit var errTitle: TextView
    private lateinit var errMsg: TextView
    private lateinit var retryBtn: View

    private var channels: List<Channel> = emptyList()
    private var index = 0
    private var gen = 0 // discards results from superseded zaps
    private var retries = 0
    private var lastId = -1L
    private var tuneAt = 0L
    private var audit = false // debug: zap through the list and log one audio line per channel (adb shell am start ... --ez audit true)
    private val auditNext = Runnable { logAudio(); if (index + 1 < channels.size) tune(index + 1) else RemoteLog.i("audio audit done") }
    private var audioDone = -1L // channel whose remembered audio language has been applied
    private var program: Program? = null
    private var upcoming: Program? = null
    private var replay: Program? = null // non-null while watching a past programme's catch-up stream instead of this channel's live feed
    private var panelItems: List<Item> = emptyList()
    private var panelPick: (Int) -> Unit = {}
    private val ui = Handler(Looper.getMainLooper())
    /** Stream URL + guide for a channel, resolved ahead of time for the neighbouring channels so zapping starts at once. */
    private val ready = ConcurrentHashMap<Long, Streams.Resolved>()
    private val prefetcher = Executors.newSingleThreadExecutor()
    private val modes = listOf(AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit", AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom", AspectRatioFrameLayout.RESIZE_MODE_FILL to "Stretch")
    private var mode = 0

    private val barVisible get() = hud.visibility == View.VISIBLE
    private val panelOpen get() = panel.visibility == View.VISIBLE
    private val errorShown get() = errorCard.visibility == View.VISIBLE
    private val hide = Runnable { if (!panelOpen && !errorShown) hud.animate().alpha(0f).setDuration(300).withEndAction { hud.visibility = View.GONE }.start() }
    private val tick = object : Runnable { override fun run() { if (barVisible) { refreshProgress(); ui.postDelayed(this, 15_000) } } }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Store.init(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val want = intent.getLongExtra("id", -1)
        val ids = intent.getLongArrayExtra("ids") // the list the user was browsing (a category, Free TV, favourites): zap inside it
        channels = if (ids != null) { val byId = (Catalog.all + Catalog.freeChannels()).associateBy { it.id }; ids.toList().mapNotNull { byId[it] } }
            else (if (want < 0) Catalog.freeChannels() else Catalog.playableChannels()) // free channels zap among themselves
                .filter { !intent.getBooleanExtra("hd", false) || it.hd } // opened from the HD tab: zap through HD only
        index = channels.indexOfFirst { it.id == want }
        if (index < 0) return finish()
        numberedChannels = Catalog.numberedChannels()
        if (!phone && intent.getBooleanExtra("inline_origin", false)) requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (phone) {
            landscapeFullscreen = b?.getBoolean("landscapeFullscreen") ?: intent.getBooleanExtra("fullscreen", false)
            browseExpanded = b?.getBoolean("browseExpanded", true) ?: true
            requestedOrientation = if (landscapeFullscreen) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        val replaySrno = intent.getLongExtra("replaySrno", -1)

        player = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            // start playing after 1s of media instead of the 2.5s default
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 50_000, 1_000, 2_000).build()).build().apply {
            playWhenReady = true
            addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) {
                    thumbnailReadyGeneration = -1; browseSnapshots?.pause()
                    val http = e.cause as? HttpDataSource.InvalidResponseCodeException
                    RemoteLog.e("player error ${e.errorCodeName}: ${e.cause} uri=${http?.dataSpec?.uri?.let { it.host + it.path }}")
                    val replaying = replay
                    if (replaying != null) { // a catch-up stream that "resolved" OK but won't actually play: retry it, then give up on catch-up, not on live
                        if (retries++ < 2) scheduleReconnect { tuneReplay(replaying, retry = true) }
                        else showError("Catch-up unavailable", "${replaying.title} can't be played back right now. Try watching live instead.")
                        return
                    }
                    // Keep the same buffering episode across errors and re-resolution attempts.
                    ready.remove(channels[index].id)
                    resolvingLive = true
                    updateBuffering()
                    retries = (retries + 1).coerceAtMost(10)
                    scheduleReconnect { tune(index, retry = true) }
                }
                override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                    if (tracks.groups.any { group -> (0 until group.length).any { group.getTrackFormat(it).drmInitData != null } }) stopVideoRecording()
                    updateLabels(); applySavedAudio(); if (audioStatus() != "NO_AUDIO_TRACK") noAudio.visibility = View.GONE }
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (!playWhenReady) loadCountdown?.cancel()
                    else if (waitingForFirstFrame && playerScreenStarted && !isInPictureInMode() && loadCountdown?.isActive() == false) loadCountdown?.start()
                    if (!playWhenReady && replay == null && resolvingLive) {
                        cancelReconnect(); ++gen; resolvingLive = false; resumeRetryNeeded = true
                    } else if (playWhenReady && replay == null && ::player.isInitialized && (resumeRetryNeeded || player.playerError != null)) {
                        resumeRetryNeeded = false; resolvingLive = true; retries = 0
                        updateBuffering(); scheduleReconnect { tune(index, retry = true) }
                    }
                    updateTouchControls(); updateBuffering(); syncBrowseSnapshots(); updatePipParams()
                    if (!playWhenReady && playerScreenStarted && ::touchControls.isInitialized && !controlsLocked) showMobileControls(true)
                    resetMobileAutoHide()
                }
                override fun onRenderedFirstFrame() {
                    if (resolvedGeneration == gen) {
                        waitingForFirstFrame = false; loadCountdown?.cancel()
                        if (replay == null) { thumbnailReadyGeneration = gen; syncBrowseSnapshots() }
                    }
                }
                override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                    if (pendingResume == C.TIME_UNSET || resolvedGeneration != gen || timeline.isEmpty || !this@PlayerActivity.player.isCurrentMediaItemLive) return
                    val w = timeline.getWindow(this@PlayerActivity.player.currentMediaItemIndex, androidx.media3.common.Timeline.Window())
                    liveResumeOffset(pendingResume, w.windowStartTimeMs, w.durationMs)?.let { this@PlayerActivity.player.seekTo(it) }
                    if (w.windowStartTimeMs > 0 && w.durationMs > 0) pendingResume = C.TIME_UNSET
                }
                override fun onPlaybackStateChanged(s: Int) {
                    if (s == Player.STATE_READY && !resolvingLive) { cancelReconnect(); retries = 0 }
                    updateTouchControls(); updateBuffering(); updatePipParams(); resetMobileAutoHide()
                    if (s == Player.STATE_READY) { Catalog.clearBad(channels[index].id); ui.removeCallbacks(audioCheck); ui.postDelayed(audioCheck, 3_000) }
                    if (s == Player.STATE_READY && tuneAt != 0L) { RemoteLog.d("first frame ready ${System.currentTimeMillis() - tuneAt} ms after tune"); tuneAt = 0L }
                }
            })
        }
        StreamCaptions.apply(player)
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioCodecError(t: AnalyticsListener.EventTime, e: Exception) { RemoteLog.w("audio codec error on ${channels[index].name}: $e") }
            override fun onAudioSinkError(t: AnalyticsListener.EventTime, e: Exception) { RemoteLog.w("audio sink error on ${channels[index].name}: $e") }
        })
        if (Build.VERSION.SDK_INT >= 26 && canFloat) {
            val filter = IntentFilter(pipAction)
            androidx.core.content.ContextCompat.registerReceiver(this, pipReceiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
            pipReceiverRegistered = true
        }
        if (phone) registerDataSaverNetwork()
        audit = intent.getBooleanExtra("audit", false)
        pv = PlayerView(this).apply {
            useController = false; setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER); player = this@PlayerActivity.player
            subtitleView?.setBottomPaddingFraction(.18f)
        }
        buildOverlay(); buildPanel(); buildError()
        if (phone) {
            buildTouchControls()
            installVideoSwipes()
            pv.setOnClickListener {
                if (!controlsLocked && !panelOpen && !errorShown) showMobileControls(true)
            }
        }
        noAudio = txt("This stream has no audio", 22, N.TEXT, 500).apply {
            visibility = View.GONE; setPadding(px(26), px(14), px(26), px(14)); background = rr(0xDB16191F.toInt(), px(28), 0x24FFFFFF, px(1))
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK); noClip()
            if (!phone) addView(pv, FrameLayout.LayoutParams(-1, -1))
            addView(hud, FrameLayout.LayoutParams(-1, -1))
            if (phone) addView(buildPhonePlayer(), FrameLayout.LayoutParams(-1, -1))
            addView(panel, FrameLayout.LayoutParams(if (phone) minOf(dp(330), resources.displayMetrics.widthPixels) else px(600), -1, Gravity.END).apply {
                setMargins(0, if (phone) dp(12) else px(54), if (phone) 0 else px(96), if (phone) dp(12) else px(54))
            })
            if (!phone) addView(noAudio, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, px(54), px(96), 0) })
            addView(errorCard, FrameLayout.LayoutParams(-1, -1))
            if (!phone) {
                addView(makeNumberHud(), FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(16), dp(16), 0, 0) })
                loadCountdown = makeLoadCountdown().also { addView(it, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = dp(12) }) }
            }
        })
        if (phone) updatePhoneLayout()
        if (replaySrno >= 0) tuneReplay(Program(replaySrno, intent.getStringExtra("replayTitle") ?: "",
            intent.getStringExtra("replayShowtime") ?: "", intent.getLongExtra("replayStart", 0),
            intent.getLongExtra("replayEnd", 0), intent.getStringExtra("replayDesc") ?: "", catchup = true))
        else tune(index)
    }

    private fun shouldShowBuffering(): Boolean = phone && ::bufferingOverlay.isInitialized &&
        ::player.isInitialized && playerScreenStarted && !isFinishing &&
        !(Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode) &&
        replay == null && player.playWhenReady && (resolvingLive || player.playbackState == Player.STATE_BUFFERING) &&
        (resolvingLive || player.playerError == null) && (!::errorCard.isInitialized || !errorShown)

    private fun updateBuffering() {
        if (shouldShowBuffering()) {
            if (!bufferingRequested) {
                // A new buffering episode supersedes any KO still finishing.
                bufferingOverlay.hide(true)
                bufferingRequested = true
                ui.postDelayed(showBuffering, 1200)
                ui.postDelayed(showSlowStream, 11_000)
            }
        } else {
            val resumed = ::player.isInitialized && playerScreenStarted && !isFinishing &&
                replay == null && !resolvingLive && player.playWhenReady && player.playbackState == Player.STATE_READY &&
                player.playerError == null && (!::errorCard.isInitialized || !errorShown) &&
                !(Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode)
            hideBuffering(!resumed)
        }
    }

    private fun hideBuffering(immediate: Boolean) {
        bufferingRequested = false
        ui.removeCallbacks(showBuffering)
        ui.removeCallbacks(showSlowStream)
        if (::slowStreamPill.isInitialized) { slowStreamPill.animate().cancel(); slowStreamPill.visibility = View.GONE }
        if (::bufferingOverlay.isInitialized) bufferingOverlay.hide(immediate)
    }

    private fun onMeteredCellular(): Boolean {
        val manager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) && manager.isActiveNetworkMetered
    }

    private fun applyDataSaver() {
        if (!::player.isInitialized) return
        val capped = dataSaverEnabled && onMeteredCellular()
        val builder = player.trackSelectionParameters.buildUpon()
        if (capped) {
            builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO).setMaxVideoSize(854, 480).setMaxVideoBitrate(1_200_000)
        } else builder.setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE).setMaxVideoBitrate(Int.MAX_VALUE)
        player.trackSelectionParameters = builder.build()
    }

    private fun registerDataSaverNetwork() {
        val manager = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { runOnUiThread { if (!isFinishing && !isDestroyed) applyDataSaver() } }
            override fun onLost(network: Network) { runOnUiThread { if (!isFinishing && !isDestroyed) applyDataSaver() } }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { runOnUiThread { if (!isFinishing && !isDestroyed) applyDataSaver() } }
        }
        try {
            if (Build.VERSION.SDK_INT >= 24) manager.registerDefaultNetworkCallback(callback)
            else manager.registerNetworkCallback(NetworkRequest.Builder().build(), callback)
            networkCallback = callback
        } catch (_: RuntimeException) { }
        applyDataSaver()
    }

    private fun setSleepTimer(minutes: Int) {
        ui.removeCallbacks(sleepExpiry)
        sleepDeadline = if (minutes == 0) 0L else SystemClock.elapsedRealtime() + minutes * 60_000L
        if (sleepDeadline != 0L) ui.postDelayed(sleepExpiry, minutes * 60_000L)
    }

    private fun sleepTimerLabel(): String {
        if (sleepDeadline == 0L) return "Off"
        val remaining = ((sleepDeadline - SystemClock.elapsedRealtime()).coerceAtLeast(0) + 59_999) / 60_000
        return "$remaining min"
    }

    private fun chooseSleepTimer() {
        val options = arrayOf("Off", "15 min", "30 min", "60 min")
        AlertDialog.Builder(this).setTitle("Sleep Timer").setItems(options) { _, which ->
            setSleepTimer(intArrayOf(0, 15, 30, 60)[which])
        }.show()
    }

    private var resumeRetryNeeded = false
    private var reconnectTask: Runnable? = null
    private fun cancelReconnect() { reconnectTask?.let { ui.removeCallbacks(it) }; reconnectTask = null }
    private fun scheduleReconnect(restart: () -> Unit) {
        cancelReconnect()
        val generation = gen
        val task = Runnable {
            reconnectTask = null
            if (generation == gen && !isFinishing && !isDestroyed && ::player.isInitialized && player.playWhenReady) restart()
        }
        reconnectTask = task
        ui.postDelayed(task, 1000L * retries.coerceIn(1, 10))
    }

    private fun touchLabel(text: String, size: Float = 13f) = TextView(this).apply {
        this.text = text; setTextColor(Color.WHITE); textSize = size; gravity = Gravity.CENTER
        isSingleLine = true; includeFontPadding = false
    }

    private fun touchButton(label: String, iconId: Int, action: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER; orientation = LinearLayout.VERTICAL; contentDescription = label
        focusSkin(dp(16), 0xE52A2D34.toInt(), 1f)
        val image = ImageView(context).apply { setImageResource(iconId); setColorFilter(Color.WHITE) }
        addView(image, LinearLayout.LayoutParams(dp(24), dp(24)))
        addView(touchLabel(label, 11f), LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        setOnClickListener { action() }
    }

    private fun buildTouchControls() {
        val playPause = touchButton("Pause", R.drawable.ic_pause) { if (player.playWhenReady) player.pause() else player.play() }
        playPauseIcon = playPause.getChildAt(0) as ImageView
        playPauseButton = playPause.getChildAt(1) as TextView
        liveBadgeMobile = touchLabel("●  LIVE", 14f).apply { setPadding(dp(6), 0, dp(10), 0) }
        fun glass(radius: Int = 18) = rr(0x650E1014, dp(radius), 0x55FFFFFF, dp(1))
        fun headerIcon(res: Int, desc: String, run: (View) -> Unit) = ImageView(this).apply {
            setImageResource(res); setColorFilter(Color.WHITE); val pad = dp(10); setPadding(pad, pad, pad, pad)
            contentDescription = desc; background = glass(16); isFocusable = true; setOnClickListener { run(it) }
        }
        mobileTitle = mobileText("", 14, bold = true).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        val back = headerIcon(R.drawable.ic_left, "Back to channels") { finish() }
        val brand = BrandMark(this)
        val brandName = mobileText("Vistaar", 11, N.TEXT2)
        if (Build.VERSION.SDK_INT >= 29) {
            recordStatus = mobileText("", 10, Color.WHITE, true).apply {
                visibility = View.GONE; gravity = Gravity.CENTER
                setPadding(dp(6), dp(3), dp(6), dp(3)); background = rr(0xCC8E2025.toInt(), dp(8))
            }
            recordCard = touchButton("Record", R.drawable.ic_record) { toggleRecording() }.also {
                (it.getChildAt(0) as ImageView).setColorFilter(N.LIVE)
                it.getChildAt(1).visibility = View.GONE
                it.background = glass(16)
            }
        }
        val pipButton = headerIcon(R.drawable.ic_pip, "Picture in picture") { enterFloatingPlayer() }
        mobileHeader = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(5), dp(4), dp(5), dp(4))
            addView(back, LinearLayout.LayoutParams(dp(42), dp(42)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; addView(mobileTitle)
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(brand, LinearLayout.LayoutParams(dp(13), dp(13)))
                    addView(brandName, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4); marginEnd = dp(7) })
                    addView(liveBadgeMobile)
                    mobileGoLive = mobileText("", 10, Color.WHITE, true).apply {
                        visibility = View.GONE; setPadding(dp(6), dp(3), dp(6), dp(3)); background = glass(8)
                        setOnClickListener { if (replay != null) tune(index) else if (player.isCurrentMediaItemLive) player.seekToDefaultPosition() }
                    }
                    addView(mobileGoLive, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4) })
                })
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8); marginEnd = dp(6) })
            if (canFloat) addView(pipButton, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(4) })
            recordStatus?.let { addView(it, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(4) }) }
            recordCard?.let { addView(it, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(4) }) }
            addView(touchLabel("⋮", 24f).apply {
                contentDescription = "Quality"; background = glass(16); isFocusable = true
                setOnClickListener { showQualityPopup(it) }
            }, LinearLayout.LayoutParams(dp(42), dp(42)))
        }
        audioShortcut = headerIcon(R.drawable.ic_audio, "Mute") { toggleMute() }
        numberPadToggle = headerIcon(R.drawable.ic_player_keypad, "Toggle channel keypad") {
            setNumberPadVisible(!numberPadExpanded)
            resetMobileAutoHide()
        }
        playPauseButton.visibility = View.GONE
        centerControls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            fun channelButton(icon: Int, desc: String, direction: Int) = ImageView(context).apply {
                setImageResource(icon); setColorFilter(Color.WHITE); setPadding(dp(7), dp(7), dp(7), dp(7))
                background = glass(16); contentDescription = desc; isFocusable = true
                isEnabled = channels.size > 1; alpha = if (isEnabled) 1f else .4f
                setOnClickListener { switchAdjacentChannel(direction) }
            }
            playPause.background = glass(36)
            addView(channelButton(R.drawable.ic_channel_previous, "Previous channel", -1), LinearLayout.LayoutParams(dp(32), dp(32)))
            addView(playPause, LinearLayout.LayoutParams(dp(72), dp(72)).apply { marginStart = dp(24) })
            addView(channelButton(R.drawable.ic_channel_next, "Next channel", 1), LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginStart = dp(24) })
        }
        val lock = touchButton("Lock", R.drawable.ic_lock) { controlsLocked = true; showMobileControls(false) }
        unlockControl = mobileText("Unlock", 14, bold = true).apply {
            gravity = Gravity.CENTER; background = glass(14); visibility = View.GONE
            setOnClickListener { controlsLocked = false; showMobileControls(true) }
        }
        val goLive = touchButton("Go Live", R.drawable.ic_live) { if (replay != null) tune(index) else if (player.isCurrentMediaItemLive) player.seekToDefaultPosition() }
        val portraitGoLive = mobileText("GO LIVE", 11, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; contentDescription = "Jump to live"; background = rr(0xD9000000.toInt(), dp(8))
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setOnClickListener { if (replay != null) tune(index) else if (player.isCurrentMediaItemLive) player.seekToDefaultPosition() }
        }
        val portraitLiveRow = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(portraitGoLive, FrameLayout.LayoutParams(-2, dp(28), Gravity.CENTER))
        }
        val fit = touchButton("Fit / Zoom", R.drawable.ic_aspect) { cycleAspect() }
        val fullscreen = touchButton("Fullscreen", R.drawable.ic_fullscreen) { togglePhoneFullscreen() }
        touchControls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(7), dp(10), dp(5)); elevation = dp(8).toFloat()
        }
        mobileSeekTime = mobileText("0:00", 10, Color.WHITE)
        mobileSeekEnd = mobileText("LIVE", 10, Color.WHITE, true)
        mobileSeek = android.widget.SeekBar(this).apply {
            max = 1000; contentDescription = "Seek playback"
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: android.widget.SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser && player.duration > 0 && player.duration != C.TIME_UNSET) mobileSeekTime.text = seekClock(player.duration * value / 1000)
                }
                override fun onStartTrackingTouch(bar: android.widget.SeekBar) { seekingMobile = true; ui.removeCallbacks(autoHideMobile) }
                override fun onStopTrackingTouch(bar: android.widget.SeekBar) {
                    val duration = player.duration
                    if (player.isCurrentMediaItemSeekable && duration > 0 && duration != C.TIME_UNSET) player.seekTo(duration * bar.progress / 1000)
                    seekingMobile = false; resetMobileAutoHide()
                }
            })
        }
        touchControlStack = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(portraitLiveRow, LinearLayout.LayoutParams(-1, dp(32)))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0)
                addView(mobileSeekTime); addView(mobileSeek, LinearLayout.LayoutParams(0, dp(30), 1f)); addView(mobileSeekEnd)
            }, LinearLayout.LayoutParams(-1, dp(32)))
            addView(touchControls, LinearLayout.LayoutParams(-1, -2))
        }
        arrangeControls = {
            val portrait = portraitPlayer
            portraitLiveRow.visibility = if (portrait) View.VISIBLE else View.GONE
            mobileHeader.background = if (portrait) null else glass()
            back.setImageResource(if (portrait) R.drawable.ic_down else R.drawable.ic_left)
            brand.visibility = if (portrait) View.GONE else View.VISIBLE
            brandName.visibility = if (portrait) View.GONE else View.VISIBLE
            liveBadgeMobile.background = if (portrait) rr(N.LIVE, dp(9)) else null
            liveBadgeMobile.textSize = if (portrait) 10f else 14f
            liveBadgeMobile.setPadding(dp(6), if (portrait) dp(3) else 0, dp(if (portrait) 6 else 10), if (portrait) dp(3) else 0)
            touchControls.background = if (portrait) null else glass(22)
            touchControls.removeAllViews()
            fun addAction(card: LinearLayout, width: Int, iconOnly: Boolean = false, gap: Int = 4) {
                card.background = if (portrait) rr(0xE52A2D34.toInt(), dp(if (iconOnly) 12 else 20)) else glass(16)
                card.getChildAt(1).visibility = if (iconOnly) View.GONE else View.VISIBLE
                touchControls.addView(card, LinearLayout.LayoutParams(dp(width), dp(if (portrait) 44 else 60)).apply { marginEnd = dp(gap) })
            }
            addAction(lock, 42, iconOnly = true)
            if (!portrait) addAction(goLive, 64)
            addAction(fit, if (portrait) 42 else 64, iconOnly = portrait)
            touchControls.addView(numberPadToggle, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(4) })
            touchControls.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            touchControls.addView(audioShortcut, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(4) })
            addAction(fullscreen, 42, iconOnly = true, gap = 0)
        }
        updateTouchControls()
    }

    private var arrangeControls: () -> Unit = {}
    private var unmutedVolume = 1f

    private fun toggleMute() {
        if (player.volume > 0f) { unmutedVolume = player.volume; player.volume = 0f }
        else player.volume = unmutedVolume
        audioShortcut.contentDescription = if (player.volume == 0f) "Unmute" else "Mute"
        audioShortcut.alpha = if (player.volume == 0f) .55f else 1f
        audioShortcut.setImageResource(if (player.volume == 0f) R.drawable.ic_preview_muted else R.drawable.ic_audio)
    }

    @Suppress("DEPRECATION")
    private fun buildPhonePlayer(): View {
        videoStage = object : FrameLayout(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val width = View.MeasureSpec.getSize(widthMeasureSpec)
                val inPip = Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode
                super.onMeasure(widthMeasureSpec, if (portraitPlayer && !inPip) View.MeasureSpec.makeMeasureSpec(width * 9 / 16, View.MeasureSpec.EXACTLY) else heightMeasureSpec)
            }
        }.apply {
            addView(pv, FrameLayout.LayoutParams(-1, -1))
            bufferingOverlay = SignalBufferingOverlay(context)
            addView(bufferingOverlay, FrameLayout.LayoutParams(-1, -1))
            slowStreamPill = mobileText("Slow stream — Next try karein →", 12, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; visibility = View.GONE
                setPadding(dp(12), dp(7), dp(12), dp(7))
                background = rr(0xD91B1F27.toInt(), dp(18), 0x33FFFFFF, dp(1))
                setOnClickListener {
                    val next = nextSameCategory()
                    if (next != null) { ++gen; hideBuffering(true); retries = 0; tune(next) }
                }
            }
            addView(slowStreamPill, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(12) })
            addView(swipeIndicator, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            seekIndicator = mobileText("", 16, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; visibility = View.GONE; background = rr(0xCC16191F.toInt(), dp(28)); elevation = dp(14).toFloat()
                setPadding(dp(14), dp(10), dp(14), dp(10))
            }
            addView(seekIndicator, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            addView(mobileHeader, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply { setMargins(dp(8), dp(8), dp(8), 0) })
            addView(centerControls, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            landscapeControls = FrameLayout(context)
            addView(landscapeControls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(8), 0, dp(8), dp(8)) })
            addView(unlockControl, FrameLayout.LayoutParams(dp(82), dp(46), Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(12), 0, 0, dp(12)) })
            addView(makeNumberHud(), FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(54), 0, 0) })
            numberPad = createNumberPad()
            addView(numberPad, FrameLayout.LayoutParams(dp(132), -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(8), dp(60)) })
            loadCountdown = makeLoadCountdown().also { addView(it, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = dp(8) }) }
        }
        portraitControls = FrameLayout(this)
        detailTitle = mobileText("", 23, bold = true)
        detailMeta = mobileText("", 14, N.TEXT2)
        detailEpgText = mobileText("", 12, N.TEXT2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        reminderBell = ImageView(this).apply {
            setImageResource(R.drawable.ic_reminder); setColorFilter(N.TEXT2); setPadding(dp(8), dp(8), dp(8), dp(8))
            contentDescription = "Set show reminder"; isFocusable = true
            setOnClickListener { toggleShowReminder() }
        }
        detailEpgRow = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
            addView(detailEpgText, LinearLayout.LayoutParams(0, -2, 1f))
            addView(reminderBell, LinearLayout.LayoutParams(dp(36), dp(36)))
        }
        detailDescription = mobileText("", 15, N.TEXT2)
        portraitDetails = android.widget.ScrollView(this).apply {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(20))
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL; addView(detailTitle, LinearLayout.LayoutParams(0, -2, 1f)); addView(mobileBadge())
                })
                addView(detailMeta, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
                addView(detailEpgRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
                addView(detailDescription, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL; isClickable = true; isFocusable = true
                    addView(mobileText("Browse Channels", 19, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
                    browseArrow = mobileText("⌃", 23, Color.WHITE).apply {
                        gravity = Gravity.CENTER; background = rr(0xCC292C33.toInt(), dp(22))
                        rotation = if (browseExpanded) 0f else 180f
                        contentDescription = if (browseExpanded) "Collapse Browse Channels" else "Expand Browse Channels"
                        setOnClickListener { toggleBrowseChannels() }
                    }
                    addView(browseArrow, LinearLayout.LayoutParams(dp(40), dp(40)))
                    setOnClickListener { toggleBrowseChannels() }
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })
                browseChannelList = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    visibility = if (browseExpanded) View.VISIBLE else View.GONE
                    alpha = if (browseExpanded) 1f else 0f
                }
                addView(browseChannelList, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) })
            })
        }
        portraitDetails.setOnScrollChangeListener { _, _, _, _, _ ->
            if (browseExpanded && browseCards.size < browseMatches.size &&
                portraitDetails.scrollY + portraitDetails.height >= portraitDetails.getChildAt(0).height - dp(300)) appendBrowseCards()
            updateVisibleBrowseSnapshots()
        }
        refreshBrowseChannels()
        return LinearLayout(this).apply {
            phoneRoot = this; orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.BLACK)
            setOnApplyWindowInsetsListener { _, insets ->
                val top = if (portraitPlayer) 0 else insets.stableInsetTop
                val bottom = if (portraitPlayer) 0 else insets.stableInsetBottom
                val left = if (portraitPlayer) 0 else insets.stableInsetLeft
                val right = if (portraitPlayer) 0 else insets.stableInsetRight
                mobileHeader.layoutParams = (mobileHeader.layoutParams as FrameLayout.LayoutParams).apply { setMargins(dp(8) + left, dp(8) + top, dp(8) + right, 0) }
                landscapeControls.layoutParams = (landscapeControls.layoutParams as FrameLayout.LayoutParams).apply { setMargins(dp(8) + left, 0, dp(8) + right, dp(8) + bottom) }
                unlockControl.layoutParams = (unlockControl.layoutParams as FrameLayout.LayoutParams).apply { setMargins(dp(12) + left, 0, 0, dp(12) + bottom) }
                insets
            }
            addView(videoStage); addView(portraitControls); addView(portraitDetails, LinearLayout.LayoutParams(-1, 0, 1f))
        }
    }

    private fun refreshBrowseChannels() {
        if (!::browseChannelList.isInitialized) return
        browseAnimation?.cancel(); browseAnimation = null
        browseChannelList.layoutParams = browseChannelList.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
        browseChannelList.visibility = if (browseExpanded) View.VISIBLE else View.GONE
        browseChannelList.alpha = if (browseExpanded) 1f else 0f
        browseChannelList.removeAllViews(); browseCards.clear()
        val current = channels[index]
        val matching = browseChannels(channels, current, Free.cats, GENRES).map { it.id }.toSet()
        browseMatches = channels.filter { it.id == current.id || it.id in matching }.distinctBy { it.id }
        appendBrowseCards()
        browseChannelList.post { updateVisibleBrowseSnapshots() }
    }

    private fun appendBrowseCards() {
        browseMatches.drop(browseCards.size).take(12).forEach { ch ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; isFocusable = true
                isSelected = ch.id == channels[index].id
                if (isSelected) background = rr(Color.TRANSPARENT, dp(14), N.ACCENT, dp(1))
            }
            val image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            val pin = ImageView(this).apply { setImageResource(R.drawable.ic_star); setColorFilter(Color.WHITE); background = rr(0xAA16191F.toInt(), dp(9)); setPadding(dp(4), dp(4), dp(4), dp(4)); visibility = if (Catalog.isFav(ch.id)) View.VISIBLE else View.GONE }
            val thumbnail = object : FrameLayout(this) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val width = View.MeasureSpec.getSize(widthMeasureSpec)
                    super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(width * 9 / 16, View.MeasureSpec.EXACTLY))
                }
            }.apply {
                background = rr(0xFF17191D.toInt(), dp(14)); clipRound(dp(14))
                addView(LogoBox(context, 120, 0, 0xFF17191D.toInt()).apply { bind(ch) },
                    FrameLayout.LayoutParams(dp(150), dp(100), Gravity.CENTER))
                addView(image, FrameLayout.LayoutParams(-1, -1))
                addView(pin, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP or Gravity.START).apply { setMargins(dp(10), dp(10), 0, 0) })
                addView(mobileText("● LIVE", 10, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER; setPadding(dp(8), dp(4), dp(8), dp(4)); background = rr(N.LIVE, dp(6))
                }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(10), dp(10)) })
            }
            card.addView(thumbnail, LinearLayout.LayoutParams(-1, -2))
            val category = if (ch.id < 0) Free.catName(ch.lang) else GENRES[ch.cat].orEmpty()
            card.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(LogoBox(context, 42, 21, N.SURFACE).apply { clipRound(dp(21)); bind(ch) }, LinearLayout.LayoutParams(dp(42), dp(42)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(mobileText(Catalog.label(ch), 15, Color.WHITE, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                    addView(mobileText("$category · V Vistaar · Live Now", 12, N.TEXT2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            card.setOnLongClickListener {
                it.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                val pinned = Catalog.toggleFav(ch.id)
                pin.visibility = if (pinned) View.VISIBLE else View.GONE
                true
            }
            card.setOnClickListener {
                val target = channels.indexOfFirst { it.id == ch.id }
                if (target >= 0) { tune(target); updateTouchControls() }
                portraitDetails.smoothScrollTo(0, 0)
            }
            val browseCard = BrowseCard(ch, thumbnail, image)
            browseCards.add(browseCard)
            browseChannelList.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(22) })
        }
    }

    /** Materialize cards in small batches and reveal the active channel after a manual zap. */
    private fun revealActiveBrowseChannel() {
        if (!phone || !portraitPlayer || !browseExpanded || !::browseChannelList.isInitialized) return
        val id = channels.getOrNull(index)?.id ?: return
        fun step() {
            if (isFinishing || isDestroyed || !browseExpanded || channels.getOrNull(index)?.id != id) return
            val position = browseMatches.indexOfFirst { it.id == id }
            if (position < 0) return
            if (position >= browseCards.size) {
                val before = browseCards.size
                appendBrowseCards()
                if (browseCards.size > before) browseChannelList.post { step() }
            } else {
                val item = browseChannelList.getChildAt(position) ?: return
                item.post {
                    if (!isFinishing && channels.getOrNull(index)?.id == id) {
                        val rect = Rect(); item.getDrawingRect(rect)
                        portraitDetails.offsetDescendantRectToMyCoords(item, rect)
                        portraitDetails.smoothScrollTo(0, rect.top)
                    }
                }
            }
        }
        browseChannelList.post { step() }
    }

    private fun toggleBrowseChannels() {
        if (!::browseChannelList.isInitialized) return
        browseExpanded = !browseExpanded
        syncBrowseSnapshots()
        browseAnimation?.cancel()
        browseArrow.animate().rotation(if (browseExpanded) 0f else 180f).setDuration(250).start()
        browseArrow.contentDescription = if (browseExpanded) "Collapse Browse Channels" else "Expand Browse Channels"
        val list = browseChannelList
        val currentHeight = if (list.visibility == View.VISIBLE) list.height else 0
        list.measure(View.MeasureSpec.makeMeasureSpec((list.parent as View).width - dp(32), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val targetHeight = if (browseExpanded) list.measuredHeight else 0
        list.visibility = View.VISIBLE
        val startAlpha = list.alpha
        browseAnimation = ValueAnimator.ofInt(currentHeight, targetHeight).apply {
            duration = 250
            addUpdateListener { animator ->
                list.layoutParams = list.layoutParams.apply { height = animator.animatedValue as Int }
                val fraction = animator.animatedFraction
                list.alpha = startAlpha + ((if (browseExpanded) 1f else 0f) - startAlpha) * fraction
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (cancelled) return
                    list.visibility = if (browseExpanded) View.VISIBLE else View.GONE
                    list.layoutParams = list.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
                    list.alpha = if (browseExpanded) 1f else 0f
                    if (browseExpanded) { updateVisibleBrowseSnapshots(); syncBrowseSnapshots() }
                }
            })
            start()
        }
    }

    private fun updateVisibleBrowseSnapshots() {
        if (!::browseChannelList.isInitialized) return
        val snapshots = browseSnapshots ?: BrowseSnapshots(applicationContext) { id, bitmap ->
            browseCards.filter { it.channel.id == id && it.thumbnail.getGlobalVisibleRect(Rect()) }
                .forEach { displayBrowseSnapshot(it, bitmap, true) }
        }.also { browseSnapshots = it }
        browseCards.forEach { card ->
            if (browseExpanded && card.thumbnail.getGlobalVisibleRect(Rect())) {
                val cached = snapshots.cached(card.channel.id)
                if (cached != null) displayBrowseSnapshot(card, cached, false) else snapshots.loadCached(card.channel.id)
            } else if (card.bitmap != null) {
                card.image.animate().cancel(); card.image.setImageDrawable(null); card.bitmap = null
            }
        }
    }

    private fun displayBrowseSnapshot(card: BrowseCard, bitmap: Bitmap, animate: Boolean) {
        if (card.bitmap === bitmap) return
        val previous = card.bitmap
        card.bitmap = bitmap
        card.image.animate().cancel()
        if (animate && previous != null) {
            card.image.setImageDrawable(TransitionDrawable(arrayOf(BitmapDrawable(resources, previous), BitmapDrawable(resources, bitmap))).apply {
                isCrossFadeEnabled = true; startTransition(225)
            })
        } else {
            card.image.setImageBitmap(bitmap)
            if (animate) { card.image.alpha = 0f; card.image.animate().alpha(1f).setDuration(225).start() }
            else card.image.alpha = 1f
        }
    }

    private fun syncBrowseSnapshots() {
        val allowed = ::browseChannelList.isInitialized && portraitPlayer && previewScreenResumed &&
            ::player.isInitialized && player.playWhenReady && thumbnailReadyGeneration == gen && replay == null &&
            !(Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode) && !isFinishing
        if (!allowed) { browseSnapshots?.pause(); return }
        val snapshots = browseSnapshots ?: BrowseSnapshots(applicationContext) { id, bitmap ->
            browseCards.filter { it.channel.id == id && it.thumbnail.getGlobalVisibleRect(Rect()) }
                .forEach { displayBrowseSnapshot(it, bitmap, true) }
        }.also { browseSnapshots = it }
        snapshots.start(browseMatches, browseExpanded)
    }

    private fun updatePhoneLayout() {
        if (!::phoneRoot.isInitialized) return
        val portrait = portraitPlayer
        syncBrowseSnapshots()
        videoStage.layoutParams = LinearLayout.LayoutParams(-1, if (portrait) -2 else 0, if (portrait) 0f else 1f)
        portraitControls.visibility = if (portrait) View.VISIBLE else View.GONE
        numberPad?.let { pad ->
            val lp = pad.layoutParams as FrameLayout.LayoutParams
            lp.bottomMargin = dp(if (portrait) 6 else 76); pad.layoutParams = lp
        }
        portraitDetails.visibility = if (portrait) View.VISIBLE else View.GONE
        (touchControlStack.parent as? ViewGroup)?.removeView(touchControlStack)
        (if (portrait) portraitControls else landscapeControls).addView(touchControlStack, FrameLayout.LayoutParams(-1, -2))
        arrangeControls(); showMobileControls(!errorShown, allowUnlock = !errorShown); phoneRoot.requestApplyInsets(); updateTouchControls()
    }

    private fun togglePhoneFullscreen() {
        if (intent.getBooleanExtra("inline_origin", false) && !portraitPlayer) { finish(); return }
        if (portraitPlayer) browseSnapshots?.pause()
        landscapeFullscreen = portraitPlayer
        requestedOrientation = if (landscapeFullscreen) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (intent.getBooleanExtra("inline_origin", false) && newConfig.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT) { finish(); return }
        qualityPopup?.dismiss()
        if (phone && (Build.VERSION.SDK_INT < 26 || !isInPictureInPictureMode)) updatePhoneLayout()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("landscapeFullscreen", landscapeFullscreen)
        outState.putBoolean("browseExpanded", browseExpanded)
        super.onSaveInstanceState(outState)
    }

    private fun showMobileControls(show: Boolean, allowUnlock: Boolean = true) {
        if (!::touchControls.isInitialized) return
        touchVisible = show
        val visibility = if (show && !controlsLocked) View.VISIBLE else View.GONE
        touchControlStack.visibility = visibility; mobileHeader.visibility = visibility; centerControls.visibility = visibility
        unlockControl.visibility = if (controlsLocked && allowUnlock) View.VISIBLE else View.GONE
        numberPadToggle?.visibility = visibility
        if (!show || controlsLocked) { numberPadExpanded = false; numberPad?.animate()?.cancel(); numberPad?.visibility = View.GONE }
        if (!show) { qualityPopup?.dismiss(); ui.removeCallbacks(dismissSwipe); swipeIndicator.visibility = View.GONE }
        immersive = !portraitPlayer && !show && !controlsLocked && allowUnlock
        applyFullscreen()
        resetMobileAutoHide()
    }

    private fun recordingAllowed(): Boolean = replay == null && !errorShown &&
        player.playbackState == Player.STATE_READY && player.currentMediaItem?.localConfiguration?.drmConfiguration == null &&
        player.currentTracks.groups.none { group -> (0 until group.length).any { group.getTrackFormat(it).drmInitData != null } } &&
        (pv.videoSurfaceView as? SurfaceView)?.holder?.surface?.isValid == true

    @Suppress("DEPRECATION")
    private fun toggleRecording() {
        if (PlayerRecordingService.active) { stopVideoRecording(); return }
        if (recordRequestPending) return
        if (!recordingAllowed()) { Toast.makeText(this, "Recording is available only for playing, unprotected live channels.", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this).setTitle("Record live video?")
            .setMessage("Only the live video is saved; player controls, notifications and other apps are not included. Android asks for screen-capture consent to enable eligible playback audio. The microphone is not used.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Continue") { _, _ ->
                if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), audioRequestCode)
                } else requestRecordingConsent()
            }.show()
    }

    @Suppress("DEPRECATION")
    private fun requestRecordingConsent() {
        if (!recordingAllowed()) return
        val manager = getSystemService(MediaProjectionManager::class.java)
        recordChannel = channels[index].id
        recordRequestPending = true
        try { startActivityForResult(manager.createScreenCaptureIntent(), recordRequestCode) }
        catch (_: Exception) { recordRequestPending = false; Toast.makeText(this, "Screen capture is unavailable", Toast.LENGTH_SHORT).show() }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == audioRequestCode) requestRecordingConsent()
        if (requestCode == reminderPermissionCode) {
            val pending = pendingShowReminder; pendingShowReminder = null
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED && pending != null &&
                channels.getOrNull(index)?.id == pending.first && epgNext()?.start == pending.second.start) {
                scheduleShowReminder(pending.first, pending.second)
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != recordRequestCode) return
        recordRequestPending = false
        if (Build.VERSION.SDK_INT < 29 || resultCode != RESULT_OK || data == null || !recordingAllowed() || channels[index].id != recordChannel) return
        val view = pv.videoSurfaceView as? SurfaceView ?: return
        val bounds = view.holder.surfaceFrame
        try {
            startForegroundService(Intent(this, PlayerRecordingService::class.java).setAction(PlayerRecordingService.START)
                .putExtra(PlayerRecordingService.CONSENT, data)
                .putExtra(PlayerRecordingService.AUDIO, checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED).putExtra(PlayerRecordingService.WIDTH, bounds.width())
                .putExtra(PlayerRecordingService.HEIGHT, bounds.height()).putExtra(PlayerRecordingService.SOURCE, view.holder.surface))
        } catch (_: Exception) { Toast.makeText(this, "Could not start video recording", Toast.LENGTH_SHORT).show() }
    }

    private fun stopVideoRecording() {
        if (PlayerRecordingService.active) startService(Intent(this, PlayerRecordingService::class.java).setAction(PlayerRecordingService.STOP))
    }

    private fun animateSeekIndicator(delta: Long) {
        if (!::seekIndicator.isInitialized) return
        val lp = seekIndicator.layoutParams as FrameLayout.LayoutParams
        lp.gravity = Gravity.CENTER_VERTICAL or if (delta < 0) Gravity.START else Gravity.END
        lp.setMargins(dp(24), 0, dp(24), 0); seekIndicator.layoutParams = lp
        seekIndicator.text = if (delta < 0) "−10s" else "+10s"
        seekIndicator.animate().cancel(); seekIndicator.alpha = 1f; seekIndicator.scaleX = .85f; seekIndicator.scaleY = .85f; seekIndicator.visibility = View.VISIBLE
        seekIndicator.animate().setStartDelay(0).scaleX(1f).scaleY(1f).setDuration(160).withEndAction {
            seekIndicator.animate().alpha(0f).setDuration(350).setStartDelay(300).withEndAction { seekIndicator.visibility = View.GONE }.start()
        }.start()
    }

    private fun seekClock(ms: Long): String {
        val seconds = ms.coerceAtLeast(0) / 1000
        return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
            else "%d:%02d".format(seconds / 60, seconds % 60)
    }

    private fun seekBy(delta: Long) {
        val target = seekTarget(player.currentPosition, player.duration, delta, player.isCurrentMediaItemSeekable)
        if (target == null) android.widget.Toast.makeText(this, "This stream does not support seeking.", android.widget.Toast.LENGTH_SHORT).show()
        else player.seekTo(target)
    }

    @Suppress("DEPRECATION")
    private fun applyFullscreen() {
        val stableVideo = if (phone && !portraitPlayer && !errorShown && (Build.VERSION.SDK_INT < 26 || !isInPictureInPictureMode))
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION else 0
        val hiddenBars = if (immersive) View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY else 0
        window.decorView.systemUiVisibility = stableVideo or hiddenBars
    }

    private fun pipAllowed(): Boolean = canFloat && ::player.isInitialized && ::errorCard.isInitialized && !isFinishing && !leavingForChannels && !errorShown &&
        player.playWhenReady && player.playbackState == Player.STATE_READY

    private fun pipParams(): PictureInPictureParams {
        val playing = player.playWhenReady
        fun action(command: String, requestCode: Int, icon: Int, label: String): RemoteAction {
            val pending = PendingIntent.getBroadcast(this, requestCode, Intent(pipAction).setPackage(packageName).putExtra("command", command),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            return RemoteAction(Icon.createWithResource(this, icon), label, label, pending)
        }
        val toggleIcon = if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        val toggleLabel = if (playing) "Pause" else "Play"
        val actions = listOf(
            action("previous", 1, android.R.drawable.ic_media_previous, "Previous channel").apply { isEnabled = channels.size > 1 },
            action("toggle", 0, toggleIcon, toggleLabel),
            action("next", 2, android.R.drawable.ic_media_next, "Next channel").apply { isEnabled = channels.size > 1 }
        )
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).setActions(actions)
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(pipAllowed())
        return builder.build()
    }

    private fun updatePipParams() {
        if (Build.VERSION.SDK_INT >= 26 && canFloat && ::player.isInitialized && !isDestroyed) {
            try { setPictureInPictureParams(pipParams()) } catch (_: IllegalStateException) { }
        }
    }

    private fun enterFloatingPlayer() {
        if (Build.VERSION.SDK_INT >= 26 && pipAllowed()) {
            stopVideoRecording()
            try { enterPictureInPictureMode(pipParams()) } catch (_: IllegalStateException) { }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in 26..30 && pipAllowed()) enterFloatingPlayer()
    }

    override fun onPictureInPictureModeChanged(active: Boolean, config: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(active, config)
        wasInPip = active
        if (active) loadCountdown?.cancel() else if (waitingForFirstFrame && playerScreenStarted) loadCountdown?.start()
        if (active) { clearNumberEntry(); hideBuffering(true); browseSnapshots?.pause(); qualityPopup?.dismiss() } else { updateBuffering(); syncBrowseSnapshots() }
        showMobileControls(!active, allowUnlock = !active)
        if (phone && ::phoneRoot.isInitialized) {
            if (active) {
                portraitControls.visibility = View.GONE; portraitDetails.visibility = View.GONE
                videoStage.layoutParams = LinearLayout.LayoutParams(-1, 0, 1f)
            } else updatePhoneLayout()
        }
        if (active && ::swipeIndicator.isInitialized) { ui.removeCallbacks(dismissSwipe); swipeIndicator.visibility = View.GONE }
        if (active && ::seekIndicator.isInitialized) { seekIndicator.animate().cancel(); seekIndicator.visibility = View.GONE }
        if (active) { ui.removeCallbacks(hide); hud.visibility = View.GONE; panel.visibility = View.GONE; noAudio.visibility = View.GONE; errorCard.visibility = View.GONE }
        updatePipParams()
    }

    private fun observeXmltv(ch: Channel) {
        xmltvJob?.cancel()
        xmltvWindow = XmltvWindow(null, null)
        if (!phone) return
        xmltvJob = xmltvScope.launch {
            try {
                val dao = withContext(Dispatchers.IO) { XmltvDatabase.get(applicationContext).programmes() }
                val clock = flow { while (true) { emit(System.currentTimeMillis()); delay(30_000) } }
                var lastLogged: XmltvWindow? = null
                dao.observe(ch.id).combine(clock) { entries, now ->
                    selectXmltvWindow(entries.map { Program(0, it.title, "", it.startTimeMs, it.stopTimeMs, it.description) }, now)
                }.flowOn(Dispatchers.Default).collect { window ->
                    if (channels.getOrNull(index)?.id == ch.id) {
                        if (lastLogged != window) {
                            android.util.Log.d("EPG_DEBUG", "UI channel=${ch.id} cachedCurrent=${window.current != null} cachedNext=${window.next != null}")
                            lastLogged = window
                        }
                        xmltvWindow = window; updateEpgRow(ch)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { android.util.Log.d("EPG_DEBUG", "UI channel=${ch.id} cache error=${e.javaClass.simpleName}") }
        }
    }

    // Keep native Jio EPG when it is valid, and use XMLTV whenever native data is absent.
    private fun epgCurrent(): Program? = program?.takeIf { System.currentTimeMillis() in it.start until it.end } ?: xmltvWindow.current
    private fun epgNext(): Program? = upcoming?.takeIf { it.start > System.currentTimeMillis() } ?: xmltvWindow.next

    private fun updateEpgRow(ch: Channel) {
        if (!::detailEpgRow.isInitialized) return
        val now = System.currentTimeMillis()
        val current = epgCurrent()?.takeIf { replay == null && now in it.start until it.end }
        val next = epgNext()?.takeIf { replay == null && it.start > now }
        val parts = listOfNotNull(current?.let { "Now: ${it.title}" }, next?.let { "Next: ${it.title} (${fmt(it.start)})" })
        detailEpgRow.visibility = if (parts.isEmpty()) View.GONE else View.VISIBLE
        val state = "channel=${ch.id} visible=${parts.isNotEmpty()} currentStart=${current?.start} nextStart=${next?.start}"
        if (state != lastEpgUiState) { android.util.Log.d("EPG_DEBUG", "UI emitted $state"); lastEpgUiState = state }
        detailEpgText.text = parts.joinToString(" · ")
        reminderBell.visibility = if (next == null) View.GONE else View.VISIBLE
        val saved = next != null && ShowReminders.contains(this, ch.id, next.start)
        reminderBell.setColorFilter(if (saved) Color.WHITE else N.TEXT2)
        reminderBell.contentDescription = if (saved) "Cancel show reminder" else "Set show reminder"
    }

    private fun toggleShowReminder() {
        val ch = channels.getOrNull(index) ?: return
        val show = epgNext()?.takeIf { replay == null } ?: return
        if (ShowReminders.contains(this, ch.id, show.start)) {
            ShowReminders.cancel(this, ch.id, show.start); updateEpgRow(ch); return
        }
        if (reminderFireAt(show.start, System.currentTimeMillis()) == null) {
            Toast.makeText(this, "Too late to set a five-minute reminder", Toast.LENGTH_SHORT).show(); return
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingShowReminder = ch.id to show
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), reminderPermissionCode)
        } else scheduleShowReminder(ch.id, show)
    }

    private fun scheduleShowReminder(id: Long, show: Program) {
        val ch = channels.getOrNull(index)?.takeIf { it.id == id } ?: return
        if (!ShowReminders.schedule(this, id, Catalog.label(ch), show)) {
            Toast.makeText(this, "Could not set reminder", Toast.LENGTH_SHORT).show()
        }
        updateEpgRow(ch)
    }

    private fun updateTouchControls() {
        if (!::playPauseButton.isInitialized || !::player.isInitialized) return
        val playing = player.playWhenReady
        val label = if (playing) "Pause" else "Play"
        if (playPauseButton.text != label) {
            playPauseButton.text = label
            (playPauseButton.parent as View).contentDescription = label
            playPauseIcon.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        }
        if (::mobileSeek.isInitialized && !seekingMobile) {
            val duration = player.duration; val position = player.currentPosition
            val canSeek = player.isCurrentMediaItemSeekable && duration > 0 && duration != C.TIME_UNSET
            mobileSeek.isEnabled = canSeek
            mobileSeek.progress = if (canSeek) ((position.coerceIn(0, duration).toDouble() / duration) * 1000).toInt() else 0
            mobileSeekTime.text = seekClock(position)
            mobileSeekEnd.text = if (player.isCurrentMediaItemLive) "LIVE" else if (canSeek) seekClock(duration) else "--:--"
            val behind = if (replay == null && player.isCurrentMediaItemLive) behindLiveWindow(duration, position, canSeek) else null
            mobileGoLive.visibility = if (!portraitPlayer && behind != null && behind >= 2_000) View.VISIBLE else View.GONE
            if (behind != null && behind >= 2_000) mobileGoLive.text = "GO LIVE (−${behind / 1000}s)"
        }
        val title = replay?.title ?: Catalog.label(channels[index])
        mobileTitle.text = if (portraitPlayer) title else "$title · ${index + 1}/${channels.size}"
        if (::detailTitle.isInitialized) {
            val ch = channels[index]
            detailTitle.text = Catalog.label(ch)
            val kisan = ch.name.equals("DD Kisan", true)
            val category = if (kisan) "Agriculture & Rural Development" else if (ch.id < 0) Free.catName(ch.lang) else GENRES[ch.cat].orEmpty()
            detailMeta.text = listOf("${index + 1}/${channels.size}", category, "V Vistaar").filter { it.isNotEmpty() }.joinToString(" · ")
            updateEpgRow(ch)
            detailDescription.text = if (kisan) "Live broadcast of agricultural news, farming techniques, and rural programs." else ""
            detailDescription.visibility = if (kisan) View.VISIBLE else View.GONE
        }
        val badge = if (replay != null) "CATCH-UP" else "●  LIVE"
        liveBadgeMobile.text = android.text.SpannableString(badge).apply {
            if (replay == null && !portraitPlayer) setSpan(android.text.style.ForegroundColorSpan(0xFFFF3946.toInt()), 0, 1, 0)
        }
        recordStatus?.let { status ->
            val started = PlayerRecordingService.startedAtElapsedMs
            val recording = PlayerRecordingService.active && started > 0L
            status.visibility = if (recording) View.VISIBLE else View.GONE
            if (recording) {
                val seconds = ((SystemClock.elapsedRealtime() - started).coerceAtLeast(0L)) / 1000L
                status.text = "REC %02d:%02d".format(seconds / 60, seconds % 60)
                status.contentDescription = "Recording ${seconds / 60} minutes ${seconds % 60} seconds"
            }
        }
        recordCard?.let { card ->
            val rec = PlayerRecordingService.active
            card.visibility = if (replay == null) View.VISIBLE else View.GONE
            card.contentDescription = if (rec) "Stop recording" else "Record live video"
            (card.getChildAt(1) as TextView).text = if (rec) "Stop REC" else "Record"
            (card.getChildAt(0) as ImageView).setColorFilter(if (rec) 0xFFFF3946.toInt() else N.LIVE)
        }
    }

    private fun control(res: Int, label: String?, desc: String, click: () -> Unit): LinearLayout = LinearLayout(this).apply {
        gravity = Gravity.CENTER; contentDescription = desc; focusSkin(px(14), N.FILL, 1.06f); setPadding(px(if (label == null) 0 else 24), 0, px(if (label == null) 0 else 24), 0)
        addView(icon(res, 24, N.TEXT, "p"), LinearLayout.LayoutParams(px(24), px(24)))
        if (label != null) addView(txt(label, 22, N.TEXT, 500, tag = "p"), LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(12) })
        setOnClickListener { click() }
    }

    private fun buildOverlay() {
        logo = LogoBox(this, 64, 14)
        chName = txt("", 22, N.TEXT, 600); chNum = txt("", 20, N.MUTED, mono = true)
        star = icon(R.drawable.ic_star, 26, N.ACCENT)
        title = txt("", 52, N.TEXT, 600).apply { letterSpacing = -0.02f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        meta = txt("", 22, N.TEXT2); liveTag = liveBadge()
        tStart = txt("", 20, N.TEXT2, mono = true); tEnd = txt("", 20, N.TEXT2, mono = true); bar = Bar(this, px(3))

        val fav = control(R.drawable.ic_star_outline, "Favourite", "Toggle favourite") { toggleFav() }
        favIcon = fav.getChildAt(0) as ImageView; favLabel = fav.getChildAt(1) as TextView
        qualityBtn = control(R.drawable.ic_quality, "Quality", "Quality") { openQuality() }
        qualityLabel = (qualityBtn as LinearLayout).getChildAt(1) as TextView
        val audio = control(R.drawable.ic_audio, "Audio", "Audio") { openAudio() }
        val aspect = control(R.drawable.ic_aspect, "Fit", "Aspect ratio") { cycleAspect() }
        aspectLabel = aspect.getChildAt(1) as TextView
        val guide = control(R.drawable.ic_guide, "Guide", "Programme guide") { startActivity(Intent(this, GuideActivity::class.java).putExtra("id", channels[index].id)) }
        guideBtn = guide
        watchLiveBtn = control(R.drawable.ic_play, "Watch Live", "Watch live") { tune(index) }
        val row = LinearLayout(this).apply {
            noClip(); gravity = Gravity.CENTER_VERTICAL
            listOf(fav, qualityBtn, audio, aspect, guide, watchLiveBtn).forEachIndexed { i, v ->
                addView(v, LinearLayout.LayoutParams(-2, px(64)).apply { if (i > 0) marginStart = px(16) })
            }
        }
        val close = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = rr(0x9907080A.toInt(), px(26)); setPadding(px(16), 0, px(22), 0)
            addView(icon(R.drawable.ic_left, 20, N.TEXT2), LinearLayout.LayoutParams(px(20), px(20)))
            addView(txt("Back to channels", 20, N.TEXT2), LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(8) })
        }
        hud = FrameLayout(this).apply {
            noClip(); visibility = View.GONE
            addView(View(context).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x9E000000.toInt(), 0xE6000000.toInt())) },
                FrameLayout.LayoutParams(-1, px(620), Gravity.BOTTOM))
            addView(close, FrameLayout.LayoutParams(-2, px(52)).apply { setMargins(px(96), px(54), 0, 0) })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; noClip()
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(logo, LinearLayout.LayoutParams(px(64), px(64)))
                    addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(chName); addView(chNum) }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(16) })
                    addView(star, LinearLayout.LayoutParams(px(26), px(26)).apply { marginStart = px(16) })
                })
                addView(title, LinearLayout.LayoutParams(px(1500), -2).apply { topMargin = px(26) })
                addView(LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; addView(liveTag); addView(meta, LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(16) }) },
                    LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(22) })
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(tStart); addView(bar, LinearLayout.LayoutParams(0, px(6), 1f).apply { setMargins(px(20), 0, px(20), 0) }); addView(tEnd)
                }, LinearLayout.LayoutParams(px(1500), -2).apply { topMargin = px(26) })
                addView(row, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(26) })
                addView(txt("▲ ▼ show guide, then change channel   ·   OK controls   ·   Back to leave", 18, N.MUTED), LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(22) })
            }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM).apply { setMargins(px(96), 0, 0, px(54)) })
        }
    }

    private fun buildPanel() {
        panelTitle = txt("", 36, N.TEXT, 600)
        panelList = RecyclerView(this).apply { layoutManager = LinearLayoutManager(context); adapter = PanelAdapter(); itemAnimator = null; noClip(); setPadding(px(6), px(6), px(6), px(6)) }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE; noClip()
            background = rr(0xDB16191F.toInt(), px(24), 0x14FFFFFF, px(1)); setPadding(px(34), px(40), px(34), px(30))
            addView(panelTitle, LinearLayout.LayoutParams(-2, -2).apply { bottomMargin = px(24); marginStart = px(6) })
            addView(panelList, LinearLayout.LayoutParams(-1, 0, 1f))
        }
    }

    private lateinit var swipeIndicator: LinearLayout
    private val dismissSwipe = Runnable { swipeIndicator.visibility = View.GONE }

    private fun installVideoSwipes() {
        val symbol = ImageView(this).apply { setColorFilter(Color.WHITE) }
        val percentage = mobileText("", 20, bold = true)
        swipeIndicator = LinearLayout(this).apply {
            gravity = Gravity.CENTER; visibility = View.GONE; elevation = dp(12).toFloat()
            background = rr(0xDC16191F.toInt(), dp(20), N.HAIR, dp(1))
            setPadding(dp(17), dp(10), dp(17), dp(10))
            addView(symbol, LinearLayout.LayoutParams(dp(24), dp(24)))
            addView(percentage, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(9) })
        }
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        volumeControlStream = AudioManager.STREAM_MUSIC
        val slop = ViewConfiguration.get(this).scaledTouchSlop * 1.5f
        var x = 0f; var y = 0f; var origin = 0f; var initial = 0f
        var volume = false; var maximum = 1; var applied = -1
        var tracking = false; var swiping = false; var cancelled = false
        var firstTapX = 0f
        val taps = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (playerScreenStarted && !isFinishing && !controlsLocked && !panelOpen && !errorShown &&
                    (Build.VERSION.SDK_INT < 26 || !isInPictureInPictureMode)) pv.performClick()
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean { firstTapX = e.x; return true }
            override fun onDoubleTapEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_UP && tracking && !swiping && !cancelled &&
                    !controlsLocked && !panelOpen && !errorShown &&
                    (Build.VERSION.SDK_INT < 26 || !isInPictureInPictureMode)) {
                    videoDoubleTapSeekDelta(firstTapX, e.x, pv.width)?.let { delta ->
                        if (player.isCurrentMediaItemSeekable) { seekBy(delta); animateSeekIndicator(delta) }
                    }
                }
                return true
            }
        }).apply { setIsLongpressEnabled(false) }
        pv.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    tracking = !errorShown && !panelOpen && !controlsLocked &&
                        (Build.VERSION.SDK_INT < 26 || !isInPictureInPictureMode)
                    swiping = false; cancelled = false
                    x = event.x; y = event.y; volume = x < v.width / 2f
                    if (tracking) taps.onTouchEvent(event)
                    tracking
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!tracking) return@setOnTouchListener false
                    taps.onTouchEvent(event)
                    if (event.pointerCount != 1 || errorShown || panelOpen || controlsLocked) cancelled = true
                    if (cancelled) return@setOnTouchListener true
                    val dy = y - event.y; val dx = kotlin.math.abs(event.x - x)
                    if (!swiping) {
                        if (dx > slop && dx >= kotlin.math.abs(dy)) cancelled = true
                        if (cancelled || kotlin.math.abs(dy) <= maxOf(slop, dx * 1.25f)) return@setOnTouchListener true
                        swiping = true; origin = y - kotlin.math.sign(dy) * slop
                        maximum = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        applied = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                        initial = if (volume) applied.toFloat() / maximum else window.attributes.screenBrightness.takeIf { it >= 0f }
                            ?: (android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, 128) / 255f)
                        symbol.setImageResource(if (volume) R.drawable.ic_audio else R.drawable.ic_brightness)
                        swipeIndicator.contentDescription = if (volume) "Volume" else "Brightness"
                        ui.removeCallbacks(dismissSwipe)
                    }
                    val value = (initial + (origin - event.y) / (v.height * .75f).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val actual = if (volume) {
                        val target = (value * maximum).roundToInt()
                        if (target != applied) {
                            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
                            applied = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                        }
                        applied.toFloat() / maximum
                    } else {
                        val brightness = value.coerceAtLeast(.01f)
                        window.attributes = window.attributes.apply { screenBrightness = brightness }
                        value
                    }
                    percentage.text = "${(actual * 100).roundToInt()}%"
                    swipeIndicator.visibility = View.VISIBLE
                    true
                }
                MotionEvent.ACTION_POINTER_DOWN -> { cancelled = true; if (tracking) taps.onTouchEvent(event); tracking }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!tracking) return@setOnTouchListener false
                    taps.onTouchEvent(event)
                    tracking = false
                    if (swiping) ui.postDelayed(dismissSwipe, 450)
                    true
                }
                else -> tracking
            }
        }
    }

    private fun buildMobileError() {
        errTitle = mobileText("", 27, bold = true).apply { gravity = Gravity.CENTER; letterSpacing = .025f }
        errMsg = mobileText("", 16, 0xFFE2E8F0.toInt()).apply { gravity = Gravity.CENTER; setLineSpacing(dp(3).toFloat(), 1f) }
        fun button(label: String, primary: Boolean, action: () -> Unit) = mobileText(label, 15, if (primary) 0xFF0D0E12.toInt() else Color.WHITE, true).apply {
            gravity = Gravity.CENTER; isFocusable = true
            background = rr(if (primary) Color.WHITE else 0xFF1F2430.toInt(), dp(24), N.HAIR, dp(1))
            setOnClickListener { action() }
        }
        retryBtn = button("Try again", true) { hideError(); retries = 0; tune(index) }
        errorCard = FrameLayout(this).apply {
            visibility = View.GONE; setBackgroundColor(0xF207080A.toInt()); isClickable = true
            addView(android.widget.ScrollView(context).apply {
                isFillViewport = true
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(52), dp(8), dp(52), dp(8))
                    addView(FrameLayout(context).apply {
                        background = rr(0xFF1E222D.toInt(), dp(36), N.HAIR, dp(1)); elevation = dp(3).toFloat()
                        addView(ImageView(context).apply { setImageResource(R.drawable.ic_warning); setColorFilter(Color.WHITE) }, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER))
                    }, LinearLayout.LayoutParams(dp(72), dp(72)))
                    addView(errTitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
                    addView(errMsg, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                    addView(LinearLayout(context).apply {
                        addView(retryBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
                        addView(button("Back to channels", false) { finish() }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(12) })
                    }, LinearLayout.LayoutParams(dp(332), -2).apply { topMargin = dp(16) })
                }, FrameLayout.LayoutParams(-1, -2))
            }, FrameLayout.LayoutParams(-1, -1))
            addView(button("‹", false) { finish() }.apply { textSize = 26f; contentDescription = "Back to channels" },
                FrameLayout.LayoutParams(dp(44), dp(44), Gravity.TOP or Gravity.START).apply { setMargins(dp(8), dp(8), 0, 0) })
        }
    }

    private fun buildError() {
        if (phone) { buildMobileError(); return }
        errTitle = txt("", 40, N.TEXT, 600); errMsg = txt("", 22, N.MUTED).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f) }
        retryBtn = LinearLayout(this).apply {
            gravity = Gravity.CENTER; focusSkin(px(14), N.FILL, 1.04f); setPadding(px(32), 0, px(32), 0)
            addView(txt("Try again", 24, N.TEXT, 600, tag = "p")); setOnClickListener { hideError(); retries = 0; tune(index) }
        }
        val close = LinearLayout(this).apply {
            gravity = Gravity.CENTER; focusSkin(px(14), N.FILL, 1.04f); setPadding(px(32), 0, px(32), 0)
            addView(txt("Back to channels", 24, N.TEXT, 500, tag = "p")); setOnClickListener { finish() }
        }
        errorCard = FrameLayout(this).apply {
            visibility = View.GONE; setBackgroundColor(0xF207080A.toInt()); isClickable = true
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; noClip()
                addView(FrameLayout(context).apply { background = rr(N.SURFACE, px(60)); addView(icon(R.drawable.ic_warning, 56, N.MUTED), FrameLayout.LayoutParams(px(56), px(56), Gravity.CENTER)) }, LinearLayout.LayoutParams(px(120), px(120)))
                addView(errTitle, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(32) })
                addView(errMsg, LinearLayout.LayoutParams(px(760), -2).apply { topMargin = px(14) })
                addView(LinearLayout(context).apply {
                    noClip(); addView(retryBtn, LinearLayout.LayoutParams(-2, px(68)))
                    addView(close, LinearLayout.LayoutParams(-2, px(68)).apply { marginStart = px(20) })
                }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(40) })
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
    }

    private fun showError(t: String, m: String) {
        resolvingLive = false
        hideBuffering(true)
        if (::swipeIndicator.isInitialized) { ui.removeCallbacks(dismissSwipe); swipeIndicator.visibility = View.GONE }
        val displayed = if (phone) m.replace(". Check your connection and try again.", ".\nCheck your connection and try again.") else m
        errTitle.text = t; errMsg.text = if (phone && '\n' in displayed) android.text.SpannableString(displayed).apply {
            setSpan(android.text.style.ForegroundColorSpan(0xFF94A3B8.toInt()), displayed.indexOf('\n') + 1, displayed.length, 0)
        } else displayed; errorCard.visibility = View.VISIBLE; showMobileControls(false, allowUnlock = false); retryBtn.requestFocus()
        ui.removeCallbacks(hide); hud.visibility = View.GONE; panel.visibility = View.GONE
    }

    private fun hideError() { val wasShown = errorCard.visibility == View.VISIBLE; errorCard.visibility = View.GONE; if (wasShown) showMobileControls(true) }

    // ---------------------------------------------------------------- info hud

    private fun refreshProgress() {
        if (replay != null) { val d = player.duration; bar.progress = if (d > 0) player.currentPosition.toFloat() / d else 0f; return }
        val p = program ?: return
        bar.progress = (System.currentTimeMillis() - p.start).toFloat() / (p.end - p.start).coerceAtLeast(1)
    }

    private fun setMeta(s: String) { meta.text = s }

    private fun selectedVideoHeight(): Int? {
        val o = player.trackSelectionParameters.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_VIDEO } ?: return null
        return videoTracks().firstOrNull { it.group == o.mediaTrackGroup && o.trackIndices.contains(it.index) }?.format?.height
    }

    private fun updateLabels() {
        if (!::qualityLabel.isInitialized) return
        (liveTag as TextView).text = if (replay != null) "CATCH UP" else "LIVE"
        val h = selectedVideoHeight()
        qualityLabel.text = "Quality: " + (if (h != null && h > 0) "${h}p" else "Auto")
        aspectLabel.text = modes[mode].second
        guideBtn.visibility = if (channels[index].url.isEmpty()) View.VISIBLE else View.GONE // free channels have no guide
        watchLiveBtn.visibility = if (replay != null) View.VISIBLE else View.GONE
        val fav = Catalog.isFav(channels[index].id)
        favIcon.setImageResource(if (fav) R.drawable.ic_star else R.drawable.ic_star_outline); favIcon.tag = if (fav) "a" else "p"; favIcon.setColorFilter(if (fav) N.ACCENT else N.TEXT)
        favLabel.text = if (fav) "Favourited" else "Favourite"; star.visibility = if (fav) View.VISIBLE else View.GONE
    }

    /** Fills and shows the hud, then hides it after 7s. [focus] moves the remote onto the controls. */
    private fun showInfo(focus: Boolean = false) {
        val ch = channels[index]; val p = program
        logo.bind(ch); chName.text = Catalog.label(ch); chNum.text = Catalog.numberOf(ch.id).toString()
        title.text = p?.title ?: Catalog.label(ch)
        meta.text = listOfNotNull(langName(ch.lang), if (ch.hd) "HD" else null, p?.let { "Until ${fmt(it.end)}" }, upcoming?.let { "Next: ${it.title}" }).joinToString("  ·  ")
        tStart.text = p?.let { fmt(it.start) } ?: ""; tEnd.text = p?.let { fmt(it.end) } ?: ""
        bar.visibility = if (p != null) View.VISIBLE else View.INVISIBLE; refreshProgress(); updateLabels(); reveal(false)
        if (focus) qualityBtn.requestFocus()
    }

    private fun showLoading() {
        val ch = channels[index]
        logo.bind(ch); chName.text = Catalog.label(ch); chNum.text = Catalog.numberOf(ch.id).toString(); title.text = Catalog.label(ch); meta.text = "Loading…"
        tStart.text = ""; tEnd.text = ""; bar.progress = 0f; updateLabels(); reveal(true)
    }

    private fun reveal(sticky: Boolean) {
        if (phone) return // mobile uses the dedicated overlay; do not double-paint the TV HUD
        ui.removeCallbacks(hide); ui.removeCallbacks(tick)
        hud.animate().cancel(); hud.alpha = 1f; hud.visibility = View.VISIBLE
        ui.postDelayed(tick, 15_000)
        if (!sticky) ui.postDelayed(hide, 7000)
    }

    private fun bump() { if (barVisible && !panelOpen) { ui.removeCallbacks(hide); ui.postDelayed(hide, 7000) } }

    // ---------------------------------------------------------------- side sheet

    private fun openPanel(heading: String, items: List<Item>, pick: (Int) -> Unit) {
        panelTitle.text = heading; panelItems = items; panelPick = pick
        panelList.adapter?.notifyDataSetChanged()
        ui.removeCallbacks(hide); panel.visibility = View.VISIBLE
        if (::touchControls.isInitialized) touchControls.elevation = 0f
        val sel = items.indexOfFirst { it.checked }.coerceAtLeast(0)
        (panelList.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(sel, px(120))
        panelList.post { panelList.findViewHolderForAdapterPosition(sel)?.itemView?.requestFocus() }
    }

    private fun closePanel() { panel.visibility = View.GONE; if (::touchControls.isInitialized) touchControls.elevation = dp(8).toFloat(); if (barVisible) { qualityBtn.requestFocus(); bump() } }

    private fun videoTracks(): List<Track> = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        .flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) }.map { Track(g.mediaTrackGroup, it, g.getTrackFormat(it)) } }
        .sortedWith(compareByDescending<Track> { it.format.height }.thenByDescending { it.format.bitrate })
        .distinctBy { if (it.format.height > 0) it.format.height else it.format.bitrate }

    private fun showQualityPopup(anchor: View) {
        qualityPopup?.let { if (it.isShowing) { it.dismiss(); return } }
        val tracks = videoTracks()
        val selectedOverride = player.trackSelectionParameters.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
        val blue = 0xFF4A90E2.toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(10), dp(6), dp(10), dp(6))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(context).apply { setImageResource(R.drawable.ic_settings); setColorFilter(Color.WHITE) }, LinearLayout.LayoutParams(dp(19), dp(19)))
                addView(mobileText("Quality", 17, bold = true), LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(9) })
            }, LinearLayout.LayoutParams(-1, dp(36)))
            addView(View(context).apply { setBackgroundColor(N.HAIR) }, LinearLayout.LayoutParams(-1, dp(1)))
            fun row(label: String, tag: String, checked: Boolean, auto: Boolean, select: () -> Unit) {
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL; isFocusable = true; isSelected = checked
                    addView(mobileText(label, 15, bold = true))
                    if (tag.isNotEmpty()) addView(mobileText(tag, 11, if (auto) blue else N.TEXT2, true).apply {
                        setPadding(dp(7), dp(3), dp(7), dp(3)); background = rr(if (auto) 0x214A90E2 else N.SURFACE, dp(10), if (auto) 0x664A90E2 else N.HAIR, dp(1))
                    }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
                    addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                    if (checked) addView(ImageView(context).apply { setImageResource(R.drawable.ic_check); setColorFilter(blue) }, LinearLayout.LayoutParams(dp(20), dp(20)))
                    setOnClickListener { select(); qualityPopup?.dismiss(); updateLabels() }
                }, LinearLayout.LayoutParams(-1, dp(44)))
            }
            row("Captions", "Stream subtitles", false, false) { chooseStreamCaptions() }
            row("Lock", "", false, false) { controlsLocked = true; showMobileControls(false) }
            row("Sleep Timer", sleepTimerLabel(), false, false) { chooseSleepTimer() }
            if (canFloat) row("Picture-in-Picture", "", false, false) { enterFloatingPlayer() }
            row("Auto Data Saver", if (dataSaverEnabled) "On" else "Off", dataSaverEnabled, false) {
                Store.prefs.edit().putBoolean("mobileDataSaver", !dataSaverEnabled).apply(); applyDataSaver()
            }
            row("Auto", "Recommended", selectedOverride == null, true) {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
            }
            tracks.forEach { t ->
                val h = t.format.height
                val label = if (h > 0) "${h}p" else if (t.format.bitrate > 0) "%.1f Mbps".format(t.format.bitrate / 1_000_000.0) else "Default quality"
                val tag = when { h >= 2160 -> "Ultra HD"; h >= 1080 -> "Full HD"; h >= 720 -> "HD"; h >= 480 -> "SD"; h > 0 -> "Data Saver"; else -> "" }
                row(label, tag, selectedOverride?.let { it.mediaTrackGroup == t.group && t.index in it.trackIndices } == true, false) {
                    if (dataSaverEnabled && onMeteredCellular() && (h <= 0 || h > 480 || t.format.bitrate > 1_200_000)) {
                        Toast.makeText(this@PlayerActivity, "Data Saver limits quality on mobile data", Toast.LENGTH_SHORT).show()
                    } else player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(t.group, t.index)).build()
                }
            }
        }
        val shell = android.widget.ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(content) }
        qualityPopup = android.widget.PopupWindow(shell, dp(238), minOf(dp(50 + 44 * (tracks.size + 4)), anchor.rootView.height - dp(65)).coerceAtLeast(dp(64)), true).apply {
            setBackgroundDrawable(rr(0xEB14171F.toInt(), dp(16), 0x32FFFFFF, dp(1))); elevation = dp(8).toFloat(); isOutsideTouchable = true
            setOnDismissListener { resetMobileAutoHide() }
            showAsDropDown(anchor, 0, dp(6), Gravity.END)
        }
    }

    /** Only selects subtitle tracks carried by the stream; no speech recognition or translation is implied. */
    private fun chooseStreamCaptions() {
        AlertDialog.Builder(this).setTitle("Stream captions")
            .setItems(arrayOf("Auto (stream captions)", "Off", "Hindi (if available)", "English (if available)")) { _, which ->
                StreamCaptions.select(player, when (which) { 0 -> "auto"; 2 -> "hi"; 3 -> "en"; else -> null })
            }.show()
    }

    private fun openQuality() {
        val tracks = videoTracks()
        if (tracks.size < 2) {
            openPanel("Quality", listOf(Item(tracks.firstOrNull()?.format?.height?.takeIf { it > 0 }?.let { "${it}p" } ?: "Default quality", "No alternate quality available", true))) { closePanel() }
            return
        }
        val o = player.trackSelectionParameters.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
        val items = listOf(Item("Auto", "Adapts to your connection", o == null)) + tracks.map { t ->
            val mbps = if (t.format.bitrate > 0) "%.1f Mbps".format(t.format.bitrate / 1_000_000.0) else ""
            Item(if (t.format.height > 0) "${t.format.height}p" else mbps, if (t.format.height > 0) mbps else "",
                o != null && o.mediaTrackGroup == t.group && o.trackIndices.contains(t.index))
        }
        openPanel("Quality", items) { i ->
            val params = player.trackSelectionParameters.buildUpon()
            player.trackSelectionParameters = if (i == 0) params.clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
                else params.setOverrideForType(TrackSelectionOverride(tracks[i - 1].group, tracks[i - 1].index)).build()
            closePanel(); updateLabels()
        }
    }

    private fun openAudio() {
        val tracks = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            .flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) }.map { Triple(g.mediaTrackGroup, it, g.getTrackFormat(it)) } }
        val selected = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { g -> (0 until g.length).filter { g.isTrackSelected(it) }.map { g.getTrackFormat(it) } }
        val items = tracks.mapIndexed { n, (_, _, f) ->
            val name = f.language?.takeIf { it.isNotEmpty() && it != "und" }?.let { Locale(it).getDisplayLanguage(Locale.ENGLISH) } ?: f.label ?: "Track ${n + 1}"
            Item(name, listOfNotNull(f.channelCount.takeIf { it > 0 }?.let { "$it ch" }, f.codecs).joinToString("  ·  "), selected.contains(f))
        }
        if (items.isEmpty()) { setMeta("No alternative audio tracks on this channel"); reveal(false); return }
        openPanel("Audio", items) { i ->
            audioKey(tracks[i].third).takeIf { it.isNotEmpty() }?.let { Store.setAudioPref(channels[index].id, it) } // remembered for this channel
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(tracks[i].first, tracks[i].second)).build()
            closePanel()
        }
    }

    private fun audioKey(f: androidx.media3.common.Format) = f.language?.takeIf { it.isNotEmpty() && it != "und" } ?: f.label ?: ""

    /** Re-selects the audio language the user last chose on this channel, once its tracks are known. */
    private fun applySavedAudio() {
        val ch = channels[index]
        if (audioDone == ch.id) return
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (groups.isEmpty()) return
        audioDone = ch.id
        val pref = Store.audioPref(ch.id).ifEmpty { return }
        for (g in groups) for (i in 0 until g.length) {
            if (!g.isTrackSupported(i) || audioKey(g.getTrackFormat(i)) != pref) continue
            if (!g.isTrackSelected(i)) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
            return
        }
    }

    private fun cycleAspect() { mode = (mode + 1) % modes.size; pv.resizeMode = modes[mode].first; updateLabels(); bump() }

    private fun toggleFav() { Catalog.toggleFav(channels[index].id); updateLabels(); bump() }

    private inner class PanelAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = panelItems.size
        override fun onCreateViewHolder(parent: ViewGroup, t: Int): RecyclerView.ViewHolder {
            val c = this@PlayerActivity
            val label = c.txt("", 22, N.TEXT, 600, tag = "p"); val sub = c.txt("", 18, N.MUTED, tag = "s"); val check = c.icon(R.drawable.ic_check, 26, N.ACCENT, "a")
            val row = LinearLayout(c).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(px(20), 0, px(20), 0); focusSkin(px(14), Color.TRANSPARENT, 1.03f)
                layoutParams = RecyclerView.LayoutParams(-1, px(72)).apply { bottomMargin = px(8) }
                addView(LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; addView(label); addView(sub) }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(check, LinearLayout.LayoutParams(px(26), px(26)))
            }
            row.tag = arrayOf<View>(label, sub, check)
            return object : RecyclerView.ViewHolder(row) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, p: Int) {
            val it = panelItems[p]; @Suppress("UNCHECKED_CAST") val v = h.itemView.tag as Array<View>
            (v[0] as TextView).text = it.label
            (v[1] as TextView).apply { text = it.sub; visibility = if (it.sub.isEmpty()) View.GONE else View.VISIBLE }
            v[2].visibility = if (it.checked) View.VISIBLE else View.INVISIBLE
            h.itemView.setOnClickListener { panelPick(h.bindingAdapterPosition) }
        }
    }

    // ---------------------------------------------------------------- playback

    /** Why a channel might be silent: no audio track in the stream, none the device can decode, none selected, or nothing reaching the output. */
    private fun audioStatus(): String {
        val groups = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (groups.isEmpty()) return "NO_AUDIO_TRACK"
        val fmts = groups.flatMap { g -> (0 until g.length).map { g.getTrackFormat(it) to g.isTrackSupported(it) } }
        if (fmts.none { it.second }) return "UNSUPPORTED:" + fmts.joinToString(",") { it.first.sampleMimeType ?: "?" }
        if (groups.none { it.isSelected }) return "NOT_SELECTED"
        val f = player.audioFormat ?: return "NO_AUDIO_OUTPUT"
        return "OK:${f.sampleMimeType}${f.codecs?.let { "/$it" } ?: ""} ${f.channelCount}ch"
    }
    private fun logAudio() { val ch = channels[index]; RemoteLog.i("audio [${index + 1}/${channels.size}] ${ch.name} (${ch.id}${if (ch.url.isNotEmpty()) ", free" else ""}) state=${player.playbackState}: ${audioStatus()}") }

    /** A few seconds after playback starts: a stream that carries no audio track at all says so, instead of just being silent. */
    private val audioCheck = Runnable { noAudio.visibility = if (player.playbackState == Player.STATE_READY && audioStatus() == "NO_AUDIO_TRACK") View.VISIBLE else View.GONE }

    private fun saveLivePosition(force: Boolean) {
        if (!::player.isInitialized || replay != null || resolvedGeneration != gen || !player.isCurrentMediaItemLive || player.currentTimeline.isEmpty) return
        if (pendingResume != C.TIME_UNSET || player.playbackState == Player.STATE_IDLE) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && now - lastSaveAt < 5000) return
        val window = player.currentTimeline.getWindow(player.currentMediaItemIndex, androidx.media3.common.Timeline.Window())
        if (window.windowStartTimeMs <= 0 || player.currentPosition < 0) return
        lastSaveAt = now
        LiveDiskCache.savePosition(channels[index], window.windowStartTimeMs + player.currentPosition)
    }

    private fun refreshStream() {
        val channel = channels[index]
        val past = replay
        LiveDiskCache.refresh(channel)
        ready.remove(channel.id)
        retries = 0
        if (past != null) tuneReplay(past) else tune(index, restore = false)
    }

    private fun makeLoadCountdown() = LoadCountdown(this, onNext = {
        if (!isFinishing && channels.size > 1 && !(Build.VERSION.SDK_INT >= 26 && isInPictureInMode())) switchAdjacentChannel(1)
    }, onRetry = {
        if (!isFinishing) { val currentReplay = replay; if (currentReplay == null) tune(index, restore = false) else tuneReplay(currentReplay) }
    })

    private fun isInPictureInMode() = Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode

    private fun tune(i: Int, restore: Boolean = true, retry: Boolean = false) {
        cancelReconnect()
        resumeRetryNeeded = false
        thumbnailReadyGeneration = -1
        browseSnapshots?.pause()
        if (!retry) hideBuffering(true)
        if (restore) saveLivePosition(true)
        stopVideoRecording()
        ui.removeCallbacks(audioCheck); noAudio.visibility = View.GONE
        index = (i + channels.size) % channels.size
        refreshBrowseChannels()
        val ch = channels[index]; val g = ++gen
        resolvedGeneration = -1
        if (!retry) { waitingForFirstFrame = true; if (!isInPictureInMode()) loadCountdown?.start() }
        SelectedChannel.id = ch.id
        if (!retry) revealActiveBrowseChannel()
        observeXmltv(ch)
        if (ch.id != lastId) {
            retries = 0
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).clearOverridesOfType(C.TRACK_TYPE_AUDIO).build()
        }
        if (ch.lang <= 0) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguages().build() // free channels: drop the previous channel's preference
        if (ch.lang > 0) { // no saved choice: prefer the channel's own language, then the user's chosen ones
            val prefer = (listOfNotNull(LANG_CODES[ch.lang]) + Store.langs.mapNotNull { LANG_CODES[it] }).distinct()
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguages(*prefer.toTypedArray()).build()
        }
        hideError(); lastId = ch.id; program = null; upcoming = null; replay = null
        updateTouchControls()
        resolvingLive = true
        updateBuffering()
        pendingResume = if (restore) LiveDiskCache.position(ch) else C.TIME_UNSET
        tuneAt = System.currentTimeMillis()
        if (audit) { ui.removeCallbacks(auditNext); ui.postDelayed(auditNext, 8_000) }
        showLoading()
        Thread {
            try {
                val free = ch.url.isNotEmpty() // third-party stream: never send Jio tokens to it
                val r = ready.remove(ch.id)?.takeIf { System.currentTimeMillis() - it.at < 90_000 } ?: Streams.resolve(ch)
                val cur = r.cur; val nxt = r.nxt; val play = r.play
                runOnUiThread {
                    if (g != gen) return@runOnUiThread
                    program = cur; upcoming = nxt; Catalog.pushRecent(ch.id)
                    updateTouchControls()
                    resolvedGeneration = g
                    player.setMediaSource(Streams.source(ch, play, cur?.srno ?: 0, persistLive = true))
                    player.prepare()
                    resolvingLive = false
                    updateBuffering(); resetMobileAutoHide()
                    showInfo()
                    prefetch(index + 1); prefetch(index - 1)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (g == gen && player.playWhenReady && !isFinishing && !isDestroyed) {
                        resolvingLive = true
                        updateBuffering()
                        retries = (retries + 1).coerceAtMost(10)
                        scheduleReconnect { tune(index, retry = true) }
                    }
                }
            }
        }.start()
    }

    /** Plays a past programme's catch-up stream on the current channel, instead of resolving what's live. */
    private fun tuneReplay(p: Program, retry: Boolean = false) {
        thumbnailReadyGeneration = -1; browseSnapshots?.pause()
        resolvingLive = false
        hideBuffering(true)
        saveLivePosition(true); pendingResume = C.TIME_UNSET
        stopVideoRecording()
        ui.removeCallbacks(audioCheck); noAudio.visibility = View.GONE
        val ch = channels[index]; val g = ++gen
        resolvedGeneration = -1
        if (!retry) { waitingForFirstFrame = true; if (!isInPictureInMode()) loadCountdown?.start() }
        if (ch.id != lastId) {
            retries = 0
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO).clearOverridesOfType(C.TRACK_TYPE_AUDIO).build()
        }
        if (ch.lang <= 0) player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguages().build()
        if (ch.lang > 0) {
            val prefer = (listOfNotNull(LANG_CODES[ch.lang]) + Store.langs.mapNotNull { LANG_CODES[it] }).distinct()
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredAudioLanguages(*prefer.toTypedArray()).build()
        }
        hideError(); lastId = ch.id; program = p; upcoming = null; replay = p
        tuneAt = System.currentTimeMillis()
        showLoading()
        Thread {
            try {
                val r = Streams.resolveCatchup(ch, p)
                runOnUiThread {
                    if (g != gen) return@runOnUiThread
                    resolvedGeneration = g
                    player.setMediaSource(Streams.source(ch, r.play, p.srno))
                    player.prepare()
                    updateBuffering()
                    showInfo()
                    prefetch(index + 1); prefetch(index - 1)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (g == gen) showError("Catch-up unavailable", "${p.title} can't be played back right now. Try watching live instead.\n(${e.message?.take(90)})")
                }
            }
        }.start()
    }

    /** Warms the next/previous Jio channel so a channel change doesn't wait on two round trips. */
    private fun prefetch(i: Int) {
        val ch = channels[(i + channels.size) % channels.size]
        if (ch.url.isNotEmpty() || ready[ch.id]?.let { System.currentTimeMillis() - it.at < 60_000 } == true) return
        ready.values.removeAll { System.currentTimeMillis() - it.at > 90_000 }
        prefetcher.execute { try { ready[ch.id] = Streams.resolve(ch) } catch (_: Exception) { } }
    }

    private fun switchAdjacentChannel(direction: Int) {
        val target = adjacentChannelIndex(index, channels.size, direction) ?: return
        clearNumberEntry()
        switchToChannel(target)
    }
    private fun switchToChannel(target: Int) {
        if (target !in channels.indices) return
        saveLivePosition(true)
        cancelReconnect(); ++gen
        // stop() retains playWhenReady: a channel change must not override a user pause.
        player.stop()
        tune(target, restore = false)
    }

    /** Zaps to channel index [i]; while watching catch-up, asks first so an accidental press can't lose the viewer's place. */
    private fun zap(i: Int) { clearNumberEntry(); if (replay != null) confirmSwitchToLive { tune(i) } else tune(i) }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (!controlsLocked && !panelOpen && !errorShown && (Build.VERSION.SDK_INT < 26 || !isInPictureInPictureMode)) {
            val digit = when (code) {
                in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> code - KeyEvent.KEYCODE_0
                in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> code - KeyEvent.KEYCODE_NUMPAD_0
                else -> -1
            }
            if (digit >= 0) { if (e.repeatCount == 0) appendChannelDigit(digit); return true }
            if (numberInput.isNotEmpty() && (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_DPAD_CENTER)) { tuneEnteredNumber(); return true }
            if (numberInput.isNotEmpty() && code == KeyEvent.KEYCODE_DEL) { eraseChannelDigit(); return true }
        }
        if (panelOpen || errorShown) return super.onKeyDown(code, e) // let the sheet / error buttons handle focus movement
        val wasBarVisible = barVisible // before bump(): a hidden guide must not count as showing
        bump()
        return when (code) {
            // Up/Down first bring up the guide on the picture; only while it is showing do they change the channel. The remote's CH +/- always change it.
            KeyEvent.KEYCODE_DPAD_UP -> { if (wasBarVisible) zap(index - 1) else showInfo(); true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { if (wasBarVisible) zap(index + 1) else showInfo(); true }
            KeyEvent.KEYCODE_CHANNEL_UP -> { zap(index - 1); true }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(index + 1); true }
            // Reaching here means no focused control took the key: bring the hud up and focus its controls.
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> { showInfo(focus = true); true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (!barVisible) { showInfo(focus = true); true } else super.onKeyDown(code, e)
            KeyEvent.KEYCODE_PROG_RED -> if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0) { audit = true; RemoteLog.i("audio audit started at ${channels[index].name}"); tune(index); true } else super.onKeyDown(code, e) // debug builds only
            else -> super.onKeyDown(code, e)
        }
    }

    // Every exit path (back, "Back to channels", an error screen) ends here, so the caller's list can focus
    // whichever channel was actually left on -- the zapped-to one, not just the one originally tapped to get in.
    override fun finish() {
        clearNumberEntry()
        cancelReconnect()
        leavingForChannels = true
        waitingForFirstFrame = false; loadCountdown?.cancel()
        updatePipParams()
        saveLivePosition(true)
        ++gen
        stopVideoRecording()
        if (index in channels.indices) setResult(RESULT_OK, Intent().putExtra("id", channels[index].id))
        super.finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            numberPadExpanded -> { setNumberPadVisible(false); resetMobileAutoHide() }
            controlsLocked -> { controlsLocked = false; showMobileControls(true) }
            intent.getBooleanExtra("inline_origin", false) -> finish()
            phone && !portraitPlayer -> togglePhoneFullscreen()
            panelOpen -> closePanel()
            errorShown -> finish()
            barVisible -> { ui.removeCallbacks(hide); hud.visibility = View.GONE }
            isTaskRoot && pipAllowed() -> enterFloatingPlayer()
            else -> super.onBackPressed()
        }
    }

    override fun onResume() {
        super.onResume()
        if (sleepDeadline != 0L && SystemClock.elapsedRealtime() >= sleepDeadline) { sleepExpiry.run(); return }
        previewScreenResumed = true
        if (intent.getBooleanExtra("home_rotation", false) && homeOrientation.canDetectOrientation()) homeOrientation.enable()
        syncBrowseSnapshots()
    }
    override fun onPause() {
        previewScreenResumed = false
        if (intent.getBooleanExtra("home_rotation", false)) homeOrientation.disable()
        browseSnapshots?.pause()
        super.onPause()
    }
    override fun onStop() {
        playerScreenStarted = false; loadCountdown?.cancel(); clearNumberEntry(); ui.removeCallbacks(autoHideMobile); hideBuffering(true)
        saveLivePosition(true)
        stopVideoRecording()
        super.onStop(); ui.removeCallbacks(touchTick)
        if (::player.isInitialized && !(Build.VERSION.SDK_INT >= 26 && isInPictureInPictureMode)) {
            resumeAfterBackground = player.playWhenReady; player.pause()
        }
    }
    override fun onStart() {
        super.onStart()
        playerScreenStarted = true
        if (waitingForFirstFrame && !isInPictureInMode() && loadCountdown?.isActive() == false) loadCountdown?.start()
        updatePipParams()
        if (::player.isInitialized && resumeAfterBackground) { resumeAfterBackground = false; player.play() }
        if (::touchControls.isInitialized) { ui.removeCallbacks(touchTick); ui.post(touchTick) }
        updateBuffering(); resetMobileAutoHide()
    }
    override fun onDestroy() { cancelReconnect(); ++gen; if (pipReceiverRegistered) { unregisterReceiver(pipReceiver); pipReceiverRegistered = false }; if (wasInPip) { ++gen; if (::player.isInitialized) player.pause() }; xmltvScope.cancel(); ui.removeCallbacks(sleepExpiry); networkCallback?.let { runCatching { (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) } }; networkCallback = null; browseSnapshots?.close(); browseSnapshots = null; browseAnimation?.cancel(); hideBuffering(true); super.onDestroy(); prefetcher.shutdownNow(); ui.removeCallbacksAndMessages(null); if (::player.isInitialized) player.release() }
}
