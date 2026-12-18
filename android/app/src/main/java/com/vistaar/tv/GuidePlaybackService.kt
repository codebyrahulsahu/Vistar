package com.vistaar.tv

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executors

/** One player and session for both orientations of the Guide. */
class GuidePlaybackService : MediaSessionService() {
    companion object { const val PLAY_CHANNEL = "com.vistaar.tv.GUIDE_PLAY_CHANNEL"; const val STOP = "com.vistaar.tv.GUIDE_STOP" }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private var generation = 0
    override fun onCreate() {
        super.onCreate(); Store.init(this)
        player = ExoPlayer.Builder(this).build()
        session = MediaSession.Builder(this, player).setCallback(object : MediaSession.Callback {
            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(SessionCommand(PLAY_CHANNEL, Bundle.EMPTY)).add(SessionCommand(STOP, Bundle.EMPTY)).build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailableSessionCommands(commands).build()
            }
            override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo, command: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                if (command.customAction == STOP) { generation++; player.stop(); player.clearMediaItems(); return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS)) }
                if (command.customAction != PLAY_CHANNEL) return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
                val id = args.getLong("id", 0)
                val ch = (Catalog.playableChannels() + Catalog.freeChannels() + Catalog.loadSaved()).firstOrNull { it.id == id }
                    ?: return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_BAD_VALUE))
                val requested = ++generation
                player.stop(); player.clearMediaItems()
                worker.execute {
                    val resolved = runCatching { Streams.resolve(ch) }.getOrNull()
                    main.post {
                        if (requested == generation && resolved != null) {
                            runCatching { player.setMediaSource(Streams.source(ch, resolved.play, resolved.cur?.srno ?: 0, forceL3 = true)); player.prepare(); player.play() }
                        }
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }).build()
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session
    override fun onDestroy() { generation++; worker.shutdownNow(); session.release(); player.release(); super.onDestroy() }
}
