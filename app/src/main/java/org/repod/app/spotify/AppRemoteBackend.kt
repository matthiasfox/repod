package org.repod.app.spotify

import android.content.Context
import android.graphics.Bitmap
import com.spotify.android.appremote.api.ConnectionParams
import com.spotify.android.appremote.api.Connector
import com.spotify.android.appremote.api.SpotifyAppRemote
import com.spotify.android.appremote.api.error.AuthenticationFailedException
import com.spotify.android.appremote.api.error.CouldNotFindSpotifyApp
import com.spotify.android.appremote.api.error.NotLoggedInException
import com.spotify.android.appremote.api.error.OfflineModeException
import com.spotify.android.appremote.api.error.UnsupportedFeatureVersionException
import com.spotify.android.appremote.api.error.UserNotAuthorizedException
import com.spotify.protocol.client.Subscription
import com.spotify.protocol.types.Image
import com.spotify.protocol.types.ImageUri
import com.spotify.protocol.types.PlayerState

/** Official Spotify App Remote SDK: commands go to the installed Spotify app, which does the playback. */
class AppRemoteBackend : SpotifyBackend {
    private var remote: SpotifyAppRemote? = null
    private var subscription: Subscription<PlayerState>? = null

    override fun isInstalled(context: Context) = SpotifyAppRemote.isSpotifyInstalled(context)

    override fun connect(context: Context, clientId: String, authorize: Boolean, listener: SpotifyBackend.Listener) {
        val params = ConnectionParams.Builder(clientId).setRedirectUri(SpotifySettings.REDIRECT_URI).showAuthView(authorize).build()
        SpotifyAppRemote.connect(context, params, object : Connector.ConnectionListener {
            override fun onConnected(appRemote: SpotifyAppRemote) {
                disconnect()
                android.util.Log.i(TAG, "Spotify connected")
                remote = appRemote
                subscription = appRemote.playerApi.subscribeToPlayerState().setEventCallback { state -> listener.playback(state.toPlayback()) }
                listener.connected()
            }
            override fun onFailure(error: Throwable) {
                remote = null
                // Only the SDK's error type and message (no Spotify content), for diagnosing setup problems.
                android.util.Log.w(TAG, "Spotify connection failed: ${error.javaClass.simpleName}: ${error.message}")
                listener.failed(when (error) {
                    is CouldNotFindSpotifyApp -> SpotifyConnection.Reason.NOT_INSTALLED
                    is NotLoggedInException -> SpotifyConnection.Reason.NOT_LOGGED_IN
                    is UserNotAuthorizedException, is AuthenticationFailedException -> SpotifyConnection.Reason.NOT_AUTHORIZED
                    is OfflineModeException -> SpotifyConnection.Reason.OFFLINE
                    is UnsupportedFeatureVersionException -> SpotifyConnection.Reason.OUTDATED
                    else -> SpotifyConnection.Reason.OTHER
                })
            }
        })
    }

    override fun disconnect() {
        subscription?.cancel(); subscription = null
        remote?.let(SpotifyAppRemote::disconnect); remote = null
    }

    override fun image(ref: String, result: (Bitmap?) -> Unit) {
        val images = remote?.imagesApi ?: return result(null)
        images.getImage(ImageUri(ref), Image.Dimension.MEDIUM).setResultCallback { result(it) }.setErrorCallback { result(null) }
    }

    override fun entryArtwork(uri: String, result: (Map<String, String>?) -> Unit) {
        val content = remote?.contentApi ?: return result(null)
        val parent = com.spotify.protocol.types.ListItem(uri, uri, null, "", "", true, true)
        val covers = HashMap<String, String>()
        // The app answers in pages of at most 50; memory only, like all Spotify artwork in rePod.
        fun page(offset: Int) {
            content.getChildrenOfItem(parent, PAGE, offset).setResultCallback { list ->
                val items = list?.items.orEmpty()
                items.forEach { item -> val image = item.imageUri?.raw; if (item.uri != null && image != null) covers[item.uri] = image }
                val next = offset + items.size
                if (items.isNotEmpty() && next < minOf(list.total, MAX_ENTRIES)) page(next) else result(covers)
            }.setErrorCallback { result(covers.takeIf { it.isNotEmpty() }) }
        }
        page(0)
    }

    override fun play(uri: String) { remote?.playerApi?.play(uri) }
    override fun playAt(uri: String, index: Int) { remote?.playerApi?.skipToIndex(uri, index) }
    override fun pause() { remote?.playerApi?.pause() }
    override fun resume() { remote?.playerApi?.resume() }
    override fun next() { remote?.playerApi?.skipNext() }
    override fun previous() { remote?.playerApi?.skipPrevious() }

    private fun PlayerState.toPlayback(): SpotifyPlayback? = track?.let { track ->
        SpotifyPlayback(track.uri.orEmpty(), track.name.orEmpty(), track.artist?.name, track.imageUri?.raw, isPaused, playbackPosition, track.duration,
            playbackRestrictions?.canSkipNext ?: false, playbackRestrictions?.canSkipPrev ?: false)
    }

    private companion object {
        const val TAG = "RePodSpotify"
        const val PAGE = 50
        const val MAX_ENTRIES = 500
    }
}
