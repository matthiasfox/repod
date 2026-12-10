package org.repod.app.playback

import android.app.PendingIntent
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import org.repod.app.MainActivity
import org.repod.app.settings.VolumeControl
import org.repod.app.library.LibraryStore

@OptIn(UnstableApi::class)
class AudioService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private val volumeControl by lazy { VolumeControl.get(this) }
    private lateinit var library: LibraryStore
    private var session: MediaSession? = null
    private val handler = Handler(Looper.getMainLooper())
    private val grantsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        if (player.currentMediaItem?.mediaId?.let(library::playable) == null) {
            player.stop(); player.clearMediaItems()
        } else {
            for (index in player.mediaItemCount - 1 downTo 0) {
                if (library.playable(player.getMediaItemAt(index).mediaId) == null) player.removeMediaItem(index)
            }
        }
    }
    private val saveProgress = object : Runnable {
        override fun run() { persist(); handler.postDelayed(this, 5_000) }
    }

    override fun onCreate() {
        super.onCreate()
        library = LibraryStore(this)
        player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            setHandleAudioBecomingNoisy(true)
            setWakeMode(C.WAKE_MODE_LOCAL)
            addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) {
                    if (events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED)) {
                        volumeControl.playbackActive(player.playWhenReady && player.playbackState in setOf(Player.STATE_BUFFERING, Player.STATE_READY))
                    }
                    if (events.containsAny(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED,
                            Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY)) persist()
                }
            })
        }
        volumeControl.bindGain(this) { gain -> if (player.volume != gain) player.volume = gain }
        val policyPlayer = object : ForwardingPlayer(player) {
            override fun play() { volumeControl.playbackActive(true); super.play() }
            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (playWhenReady) volumeControl.playbackActive(true)
                super.setPlayWhenReady(playWhenReady)
            }
            // Session controllers cannot overwrite the fine gain or ceiling; VolumeControl owns it.
            override fun setVolume(volume: Float) = Unit
        }
        val launch = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, policyPlayer).setSessionActivity(launch).setCallback(object : MediaSession.Callback {
            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
                if (controller.packageName == packageName || controller.isTrusted) {
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session).setAvailablePlayerCommands(
                        MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                            .remove(Player.COMMAND_SET_VOLUME).remove(Player.COMMAND_SET_AUDIO_ATTRIBUTES)
                            .remove(Player.COMMAND_SET_DEVICE_VOLUME).remove(Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS)
                            .remove(Player.COMMAND_ADJUST_DEVICE_VOLUME).remove(Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS)
                            .build()).build()
                } else MediaSession.ConnectionResult.reject()

            override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> {
                val canonical = mediaItems.mapNotNull { requested ->
                    library.playable(requested.mediaId)?.let { (collection, track) ->
                        MediaItem.Builder().setMediaId(track.id).setUri(Uri.fromFile(File(checkNotNull(track.audioPath))))
                            .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setAlbumTitle(collection.title)
                                .setArtworkUri(collection.artworkPath?.let { Uri.fromFile(File(it)) }).build()).build()
                    }
                }
                return Futures.immediateFuture(canonical)
            }
        }).build()
        library.addListener(grantsChanged)
        handler.post(saveProgress)
    }

    private fun persist() {
        if (!::player.isInitialized) return
        val id = player.currentMediaItem?.mediaId ?: return
        if (library.playable(id) == null) return
        getSharedPreferences("repod_progress", MODE_PRIVATE).edit().putString("active", id)
            .putLong(id, player.currentPosition.coerceAtLeast(0)).apply()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        persist()
        handler.removeCallbacksAndMessages(null)
        library.removeListener(grantsChanged)
        volumeControl.unbindGain(this)
        volumeControl.playbackActive(false)
        session?.release()
        player.release()
        super.onDestroy()
    }
}
