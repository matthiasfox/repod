package org.repod.app.playback

import androidx.lifecycle.SavedStateHandle
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import org.repod.app.library.AudioCollection
import org.repod.app.library.LibraryStore
import org.repod.app.R

/** Real local playback only; with nothing selected the state is null and no player is shown. */
class PreviewViewModel(application: Application, @Suppress("unused") private val savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val library = LibraryStore(application)
    private val progress = application.getSharedPreferences("repod_progress", Context.MODE_PRIVATE)
    private var controller: MediaController? = null
    private var pendingPlay: (() -> Unit)? = null
    private val mutableState = MutableStateFlow<PlaybackViewState?>(null)
    val state = mutableState.asStateFlow()
    private val mutableCollections = MutableStateFlow(library.visibleCollections())
    val collections = mutableCollections.asStateFlow()
    private val mutableLocal = MutableStateFlow(library.localCollections())
    val localCollections = mutableLocal.asStateFlow()
    private val mutableCategories = MutableStateFlow(library.categories())
    val categories = mutableCategories.asStateFlow()
    private val mutableMessage = MutableStateFlow<Int?>(null)
    val message = mutableMessage.asStateFlow()
    private val connection = MediaController.Builder(application, SessionToken(application, ComponentName(application, AudioService::class.java))).buildAsync()
    private val libraryChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }
    private val playerChanged = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) { updateRealState() }
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) { mutableMessage.value = R.string.audio_playback_error }
    }

    init {
        progress.getString("active", null)?.let(library::playable)?.let { (collection, track) ->
            mutableState.value = PlaybackViewState(collection, collection.tracks.indexOf(track), (progress.getLong(track.id, 0) / 1000).toInt().coerceIn(0, track.durationSeconds))
        }
        library.addListener(libraryChanged)
        connection.addListener({
            try {
                controller = connection.get().also { it.addListener(playerChanged) }
                val pending = pendingPlay
                pendingPlay = null
                if (pending != null) pending() else updateRealState()
            } catch (_: Exception) { mutableMessage.value = R.string.audio_playback_error }
        }, androidx.core.content.ContextCompat.getMainExecutor(application))
        viewModelScope.launch {
            while (true) { delay(1_000); updateRealState() }
        }
    }

    fun select(collectionId: String, trackIndex: Int? = null) {
        val collection = library.find(collectionId) ?: return
        val current = state.value
        val index = trackIndex ?: if (current?.collectionId == collectionId) current.trackIndex else 0
        if (index !in collection.tracks.indices || library.playable(collection.tracks[index].id) == null) {
            mutableMessage.value = R.string.audio_playback_error
            return
        }
        val seconds = if (current?.collectionId == collectionId && current.trackIndex == index) current.positionSeconds
            else (progress.getLong(collection.tracks[index].id, 0) / 1000).toInt().coerceIn(0, collection.tracks[index].durationSeconds)
        mutableState.value = PlaybackViewState(collection, index, seconds)
        playReal()
    }

    fun toggle() { if (controller?.isPlaying == true) controller?.pause() else playReal() }

    private fun playReal() {
        val active = state.value ?: return
        if (library.playable(active.track.id) == null) return
        val player = controller
        if (player == null) { pendingPlay = ::playReal; return }
        if (player.currentMediaItem?.mediaId != active.track.id) {
            player.setMediaItems(active.collection.tracks.map { MediaItem.Builder().setMediaId(it.id).build() }, active.trackIndex, active.positionSeconds * 1000L)
            player.prepare()
        } else if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()
    }

    fun seek(seconds: Int) {
        val active = state.value ?: return
        val bounded = seconds.coerceIn(0, active.track.durationSeconds)
        mutableState.value = active.copy(positionSeconds = bounded)
        if (controller?.currentMediaItem?.mediaId == active.track.id) controller?.seekTo(bounded * 1000L)
        else progress.edit().putLong(active.track.id, bounded * 1000L).apply()
    }
    fun skip(seconds: Int) { state.value?.let { seek(it.positionSeconds + seconds) } }
    fun next() { controller?.seekToNextMediaItem() }
    fun previous() { controller?.seekToPrevious() }
    fun pause() { pendingPlay = null; controller?.pause() }
    fun clearMessage() { mutableMessage.value = null }
    fun setApproved(id: String, approved: Boolean) { library.setApproved(id, approved); refresh() }
    fun setCover(id: String, index: Int?) { library.setCover(id, index); refresh() }
    fun setCategoryCover(id: String, index: Int?) { library.setCategoryCover(id, index); refresh() }
    fun addCategory(name: String, parentId: String? = null): Boolean = library.addCategory(name, parentId).also { refresh() }
    fun moveCategory(id: String, parentId: String?): Boolean = library.moveCategory(id, parentId).also { refresh() }
    fun removeCategory(id: String) { library.removeCategory(id); org.repod.app.spotify.SpotifySettings(getApplication()).removeCategory(id); refresh() }
    fun setCategory(collectionId: String, categoryId: String, assigned: Boolean) { library.setCategory(collectionId, categoryId, assigned); refresh() }

    fun importFiles(uris: List<Uri>) {
        viewModelScope.launch {
            val failed = withContext(Dispatchers.IO) { uris.map { runCatching { library.importFile(it) }.isFailure }.any { it } }
            refresh()
            mutableMessage.value = if (failed) R.string.import_error else R.string.import_finished
        }
    }

    private fun updateRealState() {
        val player = controller ?: return
        val current = player.currentMediaItem?.mediaId ?: return
        val (collection, track) = library.playable(current) ?: return
        mutableState.value = PlaybackViewState(collection, collection.tracks.indexOf(track),
            (player.currentPosition / 1000).toInt().coerceIn(0, track.durationSeconds), player.isPlaying)
    }

    private fun refresh() {
        mutableCollections.value = library.visibleCollections()
        mutableLocal.value = library.localCollections()
        mutableCategories.value = library.categories()
        val active = state.value ?: return
        val current = library.find(active.collectionId)
        if (current == null || current.tracks.none { it.id == active.track.id }) {
            // Withdrawn or removed content stops and disappears from the player.
            pendingPlay = null
            controller?.pause()
            controller?.clearMediaItems()
            mutableState.value = null
        } else mutableState.value = active.copy(collection = current, trackIndex = current.tracks.indexOfFirst { it.id == active.track.id })
    }

    override fun onCleared() {
        pendingPlay = null
        library.removeListener(libraryChanged)
        controller?.removeListener(playerChanged)
        MediaController.releaseFuture(connection)
        super.onCleared()
    }
}
