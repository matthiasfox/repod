package org.repod.app.spotify

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The only Spotify data rePod keeps: the administrator's own Client ID, Spotify's refresh token from the
 * consent step, which Spotify URIs are approved, and which rePod categories they belong to.
 * Album names entered by the administrator belong to rePod. Spotify titles and artwork stay in memory.
 * [clear] is the disconnect: it removes everything at once.
 */
class SpotifySettings(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("repod_spotify", Context.MODE_PRIVATE)

    val clientId: String? get() = preferences.getString(CLIENT_ID, null)
    val approved: List<String> get() = preferences.getString(APPROVED, null)?.split('\n')?.filter(String::isNotBlank) ?: emptyList()
    val refreshToken: String? get() = preferences.getString(REFRESH_TOKEN, null)

    fun setClientId(value: String): Boolean {
        val id = value.trim().lowercase()
        if (!VALID_CLIENT_ID.matches(id)) return false
        if (id != clientId) setRefreshToken(null) // a token belongs to the developer app that issued it
        return preferences.edit().putString(CLIENT_ID, id).commit()
    }

    fun setRefreshToken(token: String?) {
        check(preferences.edit().apply { if (token == null) remove(REFRESH_TOKEN) else putString(REFRESH_TOKEN, token) }.commit())
    }

    fun setApproved(uri: String, approved: Boolean) = synchronized(libraryLock) {
        require(VALID_URI.matches(uri)) { "Not a Spotify URI" }
        val current = this.approved
        val next = if (approved) (current + uri).distinct() else current - uri
        val categories = assignments().apply { if (!approved) remove(uri) }
        val edit = preferences.edit().putString(APPROVED, next.joinToString("\n")).putString(CATEGORIES, encode(categories))
        if (!approved && isAlbumUri(uri)) {
            val names = albumNames().toMutableMap().apply { remove(uri) }
            edit.putString(ALBUM_NAMES, JSONObject(names).toString())
        }
        check(edit.commit())
    }

    /** rePod category ids per approved URI: the folder replacement, since Spotify does not expose playlist folders. */
    fun categories(): Map<String, Set<String>> = assignments()

    fun albumNames(): Map<String, String> = runCatching {
        val json = JSONObject(preferences.getString(ALBUM_NAMES, null) ?: "{}")
        json.keys().asSequence().associateWith(json::getString)
    }.getOrDefault(emptyMap())

    /** A blank name removes the local override. */
    fun setAlbumName(uri: String, name: String): Boolean = synchronized(libraryLock) {
        if (!isAlbumUri(uri) || uri !in approved) return@synchronized false
        val names = albumNames().toMutableMap()
        val trimmed = name.trim()
        if (trimmed.isEmpty()) names.remove(uri) else names[uri] = trimmed
        preferences.edit().putString(ALBUM_NAMES, JSONObject(names).toString()).commit()
    }

    fun setCategory(uri: String, categoryId: String, assigned: Boolean) = synchronized(libraryLock) {
        if (uri !in approved) return@synchronized
        val all = assignments()
        val next = (all[uri].orEmpty()).let { if (assigned) it + categoryId else it - categoryId }
        if (next.isEmpty()) all.remove(uri) else all[uri] = next
        check(preferences.edit().putString(CATEGORIES, encode(all)).commit())
    }

    /** Replaces the categories of one approved item (the caller adds parent categories). */
    fun setCategories(uri: String, categoryIds: Set<String>): Boolean = synchronized(libraryLock) {
        if (uri !in approved) return@synchronized false
        val all = assignments()
        if (categoryIds.isEmpty()) all.remove(uri) else all[uri] = categoryIds
        preferences.edit().putString(CATEGORIES, encode(all)).commit()
    }

    /** Lets the library grid follow changes made elsewhere (e.g. in Options over Wi-Fi). */
    fun addListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = preferences.registerOnSharedPreferenceChangeListener(listener)
    fun removeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = preferences.unregisterOnSharedPreferenceChangeListener(listener)

    /** Restores approvals, categories and local album names from a backup in one write. */
    fun restore(approved: List<String>, categories: Map<String, Set<String>>, albumNames: Map<String, String>) = synchronized(libraryLock) {
        val valid = approved.filter(VALID_URI::matches).distinct()
        val assigned = categories.filterKeys { it in valid }.filterValues { it.isNotEmpty() }
        val names = albumNames.filterKeys { isAlbumUri(it) && it in valid }.mapValues { it.value.trim() }.filterValues { it.isNotEmpty() }
        check(preferences.edit().putString(APPROVED, valid.joinToString("\n")).putString(CATEGORIES, encode(assigned))
            .putString(ALBUM_NAMES, JSONObject(names).toString()).commit())
    }

    /** Called when a rePod category is deleted. */
    fun removeCategory(categoryId: String) = synchronized(libraryLock) {
        val all = assignments().mapValues { it.value - categoryId }.filterValues { it.isNotEmpty() }
        check(preferences.edit().putString(CATEGORIES, encode(all)).commit())
    }

    fun clear() = synchronized(libraryLock) {
        // Removing the keys individually notifies the library on Android versions before API 30.
        val edit = preferences.edit()
        preferences.all.keys.forEach { edit.remove(it) }
        check(edit.commit())
    }

    private fun assignments(): MutableMap<String, Set<String>> = runCatching {
        val json = JSONObject(preferences.getString(CATEGORIES, null) ?: "{}")
        json.keys().asSequence().associateWith { key -> json.getJSONArray(key).let { array -> (0 until array.length()).map(array::getString).toSet() } }
    }.getOrDefault(emptyMap()).toMutableMap()

    private fun encode(map: Map<String, Set<String>>) = JSONObject().apply { map.forEach { (uri, ids) -> put(uri, JSONArray(ids.toList())) } }.toString()

    companion object {
        /** Registered in the administrator's own Spotify developer app. */
        const val REDIRECT_URI = "repod://callback"
        private const val CLIENT_ID = "clientId"
        private const val APPROVED = "approved"
        private const val REFRESH_TOKEN = "refreshToken"
        private const val CATEGORIES = "categories"
        private const val ALBUM_NAMES = "albumNames"
        private val libraryLock = Any()
        private val VALID_CLIENT_ID = Regex("[0-9a-f]{32}")
        private val VALID_URI = Regex("spotify:[a-z]+(:[A-Za-z0-9_-]+)+")
        private val ALBUM_URI = Regex("spotify:album:[A-Za-z0-9_-]+")
        fun isValidUri(uri: String) = VALID_URI.matches(uri)
        fun isAlbumUri(uri: String) = ALBUM_URI.matches(uri)
    }
}
