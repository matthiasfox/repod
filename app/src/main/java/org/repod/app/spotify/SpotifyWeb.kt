package org.repod.app.spotify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

/**
 * The user's own Spotify library (saved playlists and albums) and metadata of approved items. The App Remote
 * SDK only offers Spotify's suggestions, so this comes from the Web API. Tests replace it with a local fake.
 */
interface SpotifyCatalog {
    /** Whether a Spotify sign-in from the consent step exists (rePod keeps only Spotify's refresh token). */
    fun signedIn(context: Context): Boolean
    /** The user's saved playlists and albums, or null if they could not be loaded. */
    fun library(context: Context, result: (List<SpotifyItem>?) -> Unit)
    /** Current names and artwork of the given URIs (playlists and albums); unknown or failed ones are left out. */
    fun lookup(context: Context, uris: List<String>, result: (List<SpotifyItem>) -> Unit)
    /** Artwork by https URL from Spotify's image host. */
    fun image(url: String, result: (Bitmap?) -> Unit)
    /** Entries of a playlist or album, or null where Spotify does not list them. */
    fun tracks(context: Context, uri: String, result: (List<SpotifyTrack>?) -> Unit) = result(null)
}

/**
 * Spotify Web API over HTTPS, using the administrator's own developer app (PKCE, no client secret).
 * It talks only to Spotify's API, accounts and image hosts. The access token lives in memory; the refresh
 * token is the only credential kept, and "Disconnect Spotify" deletes it. Names and artwork are never stored.
 */
object WebCatalog : SpotifyCatalog {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var accessToken: String? = null
    @Volatile private var expiresAt = 0L

    /** Called with the result of Spotify's consent screen. */
    fun signIn(context: Context, token: String?, expiresInSeconds: Int, refreshToken: String?) {
        accessToken = token
        expiresAt = SystemClock.elapsedRealtime() + expiresInSeconds.coerceAtLeast(0) * 1000L - 60_000
        refreshToken?.let { SpotifySettings(context).setRefreshToken(it) }
    }

    fun signOut() { accessToken = null; expiresAt = 0 }

    override fun signedIn(context: Context) = SpotifySettings(context).refreshToken != null || validToken() != null

    override fun library(context: Context, result: (List<SpotifyItem>?) -> Unit) = background(result) {
        val token = token(context) ?: return@background null
        val playlists = pages(token, "/v1/me/playlists?limit=50") { it.toItem("playlist") }
        val albums = runCatching { pages(token, "/v1/me/albums?limit=50") { it.optJSONObject("album")?.toItem("album") } }.getOrDefault(emptyList())
        playlists + albums
    }

    override fun lookup(context: Context, uris: List<String>, result: (List<SpotifyItem>) -> Unit) = background({ result(it.orEmpty()) }) {
        val token = token(context) ?: return@background emptyList()
        uris.mapNotNull { uri ->
            val parts = uri.split(':')
            if (parts.size != 3 || !ID.matches(parts[2])) return@mapNotNull null
            val path = when (parts[1]) {
                "playlist" -> "/v1/playlists/${parts[2]}?fields=${URLEncoder.encode("id,uri,name,images,owner(display_name)", "UTF-8")}"
                "album" -> "/v1/albums/${parts[2]}"
                else -> return@mapNotNull null
            }
            runCatching { get(token, path).toItem(parts[1]) }.getOrNull()
        }
    }

    /**
     * Playlist entries come only for the user's own (or collaborative) playlists since Spotify's February 2026
     * Web API changes; other playlists answer 403 and are then played as a whole. Album tracks are always listed.
     * Each entry keeps its position in the context, so skipToIndex starts the right one even if some are hidden.
     */
    override fun tracks(context: Context, uri: String, result: (List<SpotifyTrack>?) -> Unit) {
        val parts = uri.split(':')
        if (parts.size != 3 || !ID.matches(parts[2]) || parts[1] !in setOf("playlist", "album")) return result(null)
        background(result, "${parts[1]} tracks") {
            val token = token(context) ?: return@background null
            if (parts[1] == "playlist") {
                var position = 0
                pages(token, "/v1/playlists/${parts[2]}/items?limit=50") { entry ->
                    val index = position++
                    (entry.optJSONObject("item") ?: entry.optJSONObject("track"))?.toTrack(index)
                }
            } else albumTracks(token, parts[2])
        }
    }

    /**
     * Album tracks come with the album itself (the same request that already gives names and artwork); longer
     * albums continue with the "next" link Spotify gives. The separate tracks endpoint is the fallback.
     */
    private fun albumTracks(token: String, id: String): List<SpotifyTrack> {
        val album = get(token, "/v1/albums/$id")
        val first = album.optJSONObject("tracks") ?: return pagesFrom(token, "/v1/albums/$id/tracks?limit=50")
        val tracks = mutableListOf<SpotifyTrack>()
        fun add(page: JSONObject) {
            val items = page.optJSONArray("items") ?: return
            for (i in 0 until items.length()) items.optJSONObject(i)?.toTrack(tracks.size)?.let(tracks::add)
        }
        add(first)
        var next = first.optString("next").takeIf { it.startsWith(API) }
        while (next != null && tracks.size < MAX_ITEMS) {
            val page = get(token, next.removePrefix(API))
            add(page)
            next = page.optString("next").takeIf { it.startsWith(API) }
        }
        return tracks
    }

    private fun pagesFrom(token: String, first: String): List<SpotifyTrack> {
        var position = 0
        return pages(token, first) { it.toTrack(position++) }
    }

    private fun JSONObject.toTrack(index: Int): SpotifyTrack? {
        val uri = optString("uri").takeIf { it.startsWith("spotify:") } ?: return null
        val artists = optJSONArray("artists")?.let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("name") }.joinToString(", ") }
        // Spotify lists images largest first; the smallest is enough for a list row.
        val image = optJSONObject("album")?.optJSONArray("images")?.let { images -> images.optJSONObject(images.length() - 1)?.optString("url") }
            ?.takeIf { it.startsWith("https://") }
        return SpotifyTrack(uri, optString("name"), artists?.takeIf(String::isNotBlank), optLong("duration_ms"), index, image)
    }

    override fun image(url: String, result: (Bitmap?) -> Unit) = background(result) {
        val parsed = URL(url)
        require(parsed.protocol == "https" && (parsed.host == "i.scdn.co" || parsed.host.endsWith(".scdn.co") || parsed.host.endsWith(".spotifycdn.com")))
        open(parsed).run { try { inputStream.use(BitmapFactory::decodeStream) } finally { disconnect() } }
    }

    private fun JSONObject.toItem(kind: String): SpotifyItem? {
        val uri = optString("uri").takeIf(SpotifySettings::isValidUri) ?: return null
        val subtitle = when (kind) {
            "album" -> optJSONArray("artists")?.let { artists -> (0 until artists.length()).mapNotNull { artists.optJSONObject(it)?.optString("name") }.joinToString(", ") }
            else -> optJSONObject("owner")?.optString("display_name")
        }?.takeIf(String::isNotBlank)
        val image = optJSONArray("images")?.optJSONObject(0)?.optString("url")?.takeIf(String::isNotBlank)
        val released = optString("release_date").takeIf { kind == "album" && DATE.matches(it) }
        return SpotifyItem(uri, uri, optString("name"), subtitle, image, playable = true, hasChildren = false, releaseDate = released)
    }

    private fun <T : Any> pages(token: String, first: String, map: (JSONObject) -> T?): List<T> {
        val items = mutableListOf<T>()
        var next: String? = API + first
        while (next != null && items.size < MAX_ITEMS) {
            val page = get(token, next.removePrefix(API))
            val entries = page.optJSONArray("items") ?: break
            for (index in 0 until entries.length()) entries.optJSONObject(index)?.let(map)?.let(items::add)
            next = page.optString("next").takeIf { it.startsWith(API) }
        }
        return items
    }

    /**
     * Spotify answers "429 Too Many Requests" with a Retry-After time; until then rePod sends nothing more to the
     * Web API (more requests would only extend the block). Only the waiting time is logged.
     */
    @Volatile private var blockedUntil = 0L

    private fun get(token: String, path: String): JSONObject {
        if (SystemClock.elapsedRealtime() < blockedUntil) throw HttpStatus(429)
        val connection = open(URL(API + path)).apply { setRequestProperty("Authorization", "Bearer $token") }
        try {
            if (connection.responseCode == 429) {
                val seconds = connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull()?.coerceIn(1, 24 * 3600) ?: 30
                blockedUntil = SystemClock.elapsedRealtime() + seconds * 1000
                android.util.Log.w("RePodSpotify", "Web API rate limit: waiting $seconds s")
            }
            if (connection.responseCode == 401) accessToken = null
            if (connection.responseCode != 200) throw HttpStatus(connection.responseCode)
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }

    private fun validToken() = accessToken?.takeIf { SystemClock.elapsedRealtime() < expiresAt }

    /** A valid access token, refreshed with the stored refresh token when needed (PKCE refresh, no secret). */
    @Synchronized private fun token(context: Context): String? {
        validToken()?.let { return it }
        val settings = SpotifySettings(context)
        val refresh = settings.refreshToken ?: return null
        val clientId = settings.clientId ?: return null
        val body = "grant_type=refresh_token&refresh_token=${URLEncoder.encode(refresh, "UTF-8")}&client_id=${URLEncoder.encode(clientId, "UTF-8")}"
        val connection = open(URL("https://accounts.spotify.com/api/token")).apply {
            requestMethod = "POST"; doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        try {
            connection.outputStream.use { it.write(body.toByteArray()) }
            if (connection.responseCode == 400) { settings.setRefreshToken(null); return null } // revoked or expired
            if (connection.responseCode != 200) return null
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            signIn(context, json.optString("access_token").takeIf(String::isNotBlank) ?: return null, json.optInt("expires_in", 3600),
                json.optString("refresh_token").takeIf(String::isNotBlank))
            return accessToken
        } finally { connection.disconnect() }
    }

    private fun open(url: URL): HttpURLConnection = (url.openConnection() as HttpsURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 20_000; instanceFollowRedirects = false
    }

    /** A Web API answer other than 200; only the status code is ever logged, never content or ids. */
    private class HttpStatus(val code: Int) : Exception("HTTP $code")

    private fun <T> background(result: (T?) -> Unit, what: String = "request", work: () -> T?) {
        worker.execute {
            val value = runCatching(work).onFailure {
                android.util.Log.w("RePodSpotify", "Web API $what failed: " + ((it as? HttpStatus)?.let { status -> "HTTP ${status.code}" } ?: it.javaClass.simpleName))
            }.getOrNull()
            main.post { result(value) }
        }
    }

    private const val API = "https://api.spotify.com"
    private const val MAX_ITEMS = 500
    private val ID = Regex("[A-Za-z0-9]{1,64}")
    private val DATE = Regex("\\d{4}(-\\d{2}(-\\d{2})?)?")
}
