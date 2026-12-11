package org.repod.app.spotify

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** A playlist or album of the user's Spotify account, held only in memory. */
data class SpotifyItem(val id: String, val uri: String, val title: String, val subtitle: String?, val imageRef: String?,
    val playable: Boolean = true, val hasChildren: Boolean = false,
    /** Release date of an album as Spotify gives it ("2019", "2019-03" or "2019-03-08"); null for playlists. */
    val releaseDate: String? = null)

/** One entry of a playlist or album; [index] is its position in that context, as App Remote's skipToIndex expects. */
data class SpotifyTrack(val uri: String, val title: String, val artist: String?, val durationMs: Long, val index: Int,
    /** The track's own album artwork (playlists only); album tracks share the album's cover. */
    val imageRef: String? = null)

data class SpotifyPlayback(val trackUri: String, val title: String, val artist: String?, val imageRef: String?,
    val isPaused: Boolean, val positionMs: Long, val durationMs: Long, val canSkipNext: Boolean, val canSkipPrevious: Boolean,
    /** Spotify reports the position only on changes; the screen advances it from this moment while playing. */
    val receivedAt: Long = android.os.SystemClock.elapsedRealtime()) {
    fun positionAt(now: Long) = if (isPaused) positionMs else (positionMs + now - receivedAt).coerceIn(0, durationMs)
}

sealed interface SpotifyConnection {
    data object Off : SpotifyConnection
    data object Connecting : SpotifyConnection
    data object Connected : SpotifyConnection
    data class Failed(val reason: Reason) : SpotifyConnection
    enum class Reason { NOT_INSTALLED, NOT_LOGGED_IN, NOT_AUTHORIZED, OFFLINE, OUTDATED, OTHER }
}

/** Playback through the installed Spotify app. The real implementation is App Remote; tests use a local fake without Spotify content. */
interface SpotifyBackend {
    fun isInstalled(context: Context): Boolean
    fun connect(context: Context, clientId: String, authorize: Boolean, listener: Listener)
    fun disconnect()
    /** Artwork by App Remote image URI ("spotify:image:…"). */
    fun image(ref: String, result: (Bitmap?) -> Unit)
    fun play(uri: String)
    /** Plays [uri] (a playlist or album) from the entry at [index]. */
    fun playAt(uri: String, index: Int) = play(uri)
    /**
     * Each entry's own artwork as the Spotify app lists it (track URI to image reference), or null. The Web API gives
     * every track of an album its album cover; the app also knows covers of single episodes collected in one album.
     */
    fun entryArtwork(uri: String, result: (Map<String, String>?) -> Unit) = result(null)
    fun pause()
    fun resume()
    fun next()
    fun previous()

    interface Listener {
        fun connected()
        fun failed(reason: SpotifyConnection.Reason)
        fun playback(state: SpotifyPlayback?)
    }
}

/**
 * Process-wide Spotify state. The user's library and names/artwork come from the Web API ([catalog]);
 * playback happens in the Spotify app ([backend]). rePod only shows approved content and sends commands.
 * Titles and artwork live in memory only and disappear with the process.
 */
object Spotify {
    const val PACKAGE = "com.spotify.music"
    @Volatile var backend: SpotifyBackend = AppRemoteBackend()
    @Volatile var catalog: SpotifyCatalog = WebCatalog

    private val connectionState = MutableStateFlow<SpotifyConnection>(SpotifyConnection.Off)
    val connection: StateFlow<SpotifyConnection> = connectionState.asStateFlow()
    private val playbackState = MutableStateFlow<SpotifyPlayback?>(null)
    val playback: StateFlow<SpotifyPlayback?> = playbackState.asStateFlow()
    private val knownState = MutableStateFlow<Map<String, SpotifyItem>>(emptyMap())
    /** Names and artwork of items seen in this process, by URI (memory only). */
    val known: StateFlow<Map<String, SpotifyItem>> = knownState.asStateFlow()
    private val images = LruCache<String, Bitmap>(40)
    @Volatile private var resolving = false
    /** An approved item tapped while App Remote was disconnected; played as soon as the connection is back. */
    @Volatile private var pendingPlay: Pair<String, Int?>? = null
    /** Track lists of approved items seen in this process (memory only, like names and artwork). */
    private val trackLists = LruCache<String, List<SpotifyTrack>>(20)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun connect(context: Context, authorize: Boolean) {
        val clientId = SpotifySettings(context).clientId ?: return
        if (!backend.isInstalled(context)) { connectionState.value = SpotifyConnection.Failed(SpotifyConnection.Reason.NOT_INSTALLED); return }
        if (connectionState.value is SpotifyConnection.Connected || connectionState.value == SpotifyConnection.Connecting) {
            if (!authorize) { resolveApproved(context.applicationContext); return }
            backend.disconnect()
        }
        connectionState.value = SpotifyConnection.Connecting
        backend.connect(context.applicationContext, clientId, authorize, object : SpotifyBackend.Listener {
            override fun connected() {
                connectionState.value = SpotifyConnection.Connected
                resolveApproved(context.applicationContext)
                pendingPlay?.let { (uri, index) ->
                    pendingPlay = null
                    if (uri in SpotifySettings(context).approved) { if (index == null) backend.play(uri) else backend.playAt(uri, index) }
                }
            }
            override fun failed(reason: SpotifyConnection.Reason) {
                // Spotify drops App Remote connections when it idles or restarts. A connection that was
                // working reconnects once by itself, quietly; a failed attempt does not loop.
                val wasConnected = connectionState.value is SpotifyConnection.Connected
                connectionState.value = SpotifyConnection.Failed(reason)
                playbackState.value = null
                if (wasConnected && reason == SpotifyConnection.Reason.OTHER) {
                    main.postDelayed({ if (connectionState.value is SpotifyConnection.Failed) connect(context, authorize = false) }, 2_000)
                }
            }
            override fun playback(state: SpotifyPlayback?) { playbackState.value = state }
        })
    }

    /** Spotify's consent screen is open (started by the activity, see MainActivity.authorizeSpotify). */
    fun consentStarted() { connectionState.value = SpotifyConnection.Connecting }

    /**
     * Result of Spotify's consent screen: on success Spotify returns tokens for the Web API, and the App
     * Remote connection follows. [detail] is only the response type/error code, never content.
     */
    fun consentFinished(context: Context, accessToken: String?, expiresInSeconds: Int, refreshToken: String?, detail: String) {
        if (accessToken != null) {
            WebCatalog.signIn(context, accessToken, expiresInSeconds, refreshToken)
            connect(context, authorize = true)
            return
        }
        android.util.Log.w("RePodSpotify", "Spotify consent not granted: $detail")
        connectionState.value = SpotifyConnection.Failed(SpotifyConnection.Reason.NOT_AUTHORIZED)
    }

    /** Disconnects and deletes every Spotify setting, token and in-memory copy (Developer Terms V.8). */
    fun forget(context: Context) {
        runCatching { if (connectionState.value is SpotifyConnection.Connected) backend.pause() }
        backend.disconnect()
        WebCatalog.signOut()
        SpotifySettings(context).clear()
        connectionState.value = SpotifyConnection.Off
        playbackState.value = null
        pendingPlay = null
        knownState.value = emptyMap()
        images.evictAll()
        trackLists.evictAll()
        lastResolve = 0L
    }

    /** The user's own saved playlists and albums, for approval in the options. */
    fun library(context: Context, result: (List<SpotifyItem>?) -> Unit) = catalog.library(context.applicationContext) { items ->
        items?.let(::remember)
        result(items)
    }

    fun signedIn(context: Context) = catalog.signedIn(context)

    /**
     * Artwork: Spotify's image host URLs are first asked from the Spotify app (same image id, no download),
     * then fetched directly; App Remote image URIs only from the app.
     */
    fun image(ref: String, result: (Bitmap?) -> Unit) {
        images.get(ref)?.let { result(it); return }
        val done: (Bitmap?) -> Unit = { bitmap ->
            if (bitmap == null) android.util.Log.w("RePodSpotify", "Artwork could not be loaded")
            bitmap?.let { images.put(ref, it) }; result(bitmap)
        }
        val imageId = IMAGE_URL.matchEntire(ref)?.groupValues?.get(1)
        when {
            imageId != null -> backend.image("spotify:image:$imageId") { fromApp -> if (fromApp != null) done(fromApp) else catalog.image(ref, done) }
            ref.startsWith("https://") -> catalog.image(ref, done)
            else -> backend.image(ref, done)
        }
    }

    /** Plays only approved content: the kiosk must not become a route to the whole catalogue. */
    fun play(context: Context, uri: String) = start(context, uri, null)

    /** Plays an approved playlist or album from one of its entries. */
    fun playAt(context: Context, uri: String, index: Int) = start(context, uri, index)

    private fun start(context: Context, uri: String, index: Int?) {
        if (uri !in SpotifySettings(context).approved) return
        if (connectionState.value is SpotifyConnection.Connected) { if (index == null) backend.play(uri) else backend.playAt(uri, index) }
        else { pendingPlay = uri to index; connect(context, authorize = false) }
    }

    /**
     * The entries of an approved playlist or album, or null if Spotify does not list them (it only lists the
     * user's own playlists and albums) or they could not be loaded. Kept in memory only.
     */
    fun tracks(context: Context, uri: String, result: (List<SpotifyTrack>?) -> Unit) {
        if (uri !in SpotifySettings(context).approved) return result(null)
        trackLists.get(uri)?.let { return result(it) }
        catalog.tracks(context.applicationContext, uri) { tracks ->
            tracks?.let { trackLists.put(uri, it) }; result(tracks)
            // All entries with one cover: ask the Spotify app for their own covers, then answer again with them.
            if (tracks != null && tracks.size > 1 && tracks.mapNotNullTo(HashSet()) { it.imageRef }.size <= 1) backend.entryArtwork(uri) { covers ->
                val merged = tracks.map { track -> covers?.get(track.uri)?.let { track.copy(imageRef = it) } ?: track }
                if (merged.mapNotNullTo(HashSet()) { it.imageRef }.size > 1) { trackLists.put(uri, merged); result(merged) }
            }
        }
    }

    /** Reconnects App Remote quietly if it was lost (e.g. when returning to rePod or opening the Spotify options). */
    fun reconnectIfNeeded(context: Context) {
        val state = connectionState.value
        if (state is SpotifyConnection.Connected || state == SpotifyConnection.Connecting) return
        if (SpotifySettings(context).clientId != null) connect(context, authorize = false)
    }
    fun pause() = backend.pause()
    fun resume() = backend.resume()
    fun next() = backend.next()
    fun previous() = backend.previous()

    /**
     * Loads names and artwork of approved URIs again after a restart (nothing about them is stored). Approved items
     * come from the user's own library, so one paged library request names them all; single lookups are only for
     * the few that left the library. Spotify limits developer apps to few requests, so this runs at most every
     * few minutes and never as one request per item.
     */
    fun resolveApproved(context: Context) {
        val app = context.applicationContext
        if (SpotifySettings(app).approved.none { it !in knownState.value } || resolving) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastResolve != 0L && now - lastResolve < RESOLVE_INTERVAL_MS) return
        resolving = true; lastResolve = now
        catalog.library(app) { items ->
            items?.let(::remember)
            val rest = SpotifySettings(app).approved.filter { it !in knownState.value }
            if (items == null || rest.isEmpty()) { resolving = false; return@library }
            catalog.lookup(app, rest.take(MAX_LOOKUPS)) { found -> resolving = false; remember(found) }
        }
    }

    private fun remember(items: List<SpotifyItem>) { knownState.update { it + items.associateBy(SpotifyItem::uri) } }

    @Volatile private var lastResolve = 0L
    private const val RESOLVE_INTERVAL_MS = 5 * 60_000L
    private const val MAX_LOOKUPS = 10

    private val IMAGE_URL = Regex("https://i\\.scdn\\.co/image/([0-9a-f]{20,64})")
}
