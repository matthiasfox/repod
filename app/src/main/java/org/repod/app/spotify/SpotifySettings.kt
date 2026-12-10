package org.repod.app.spotify

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The only Spotify data rePod keeps: the administrator's own Client ID, Spotify's refresh token from the
 * consent step, which Spotify URIs are approved, and which rePod categories they belong to.
 * Titles and artwork are never stored (Spotify Developer Terms IV.3); they are fetched while connected.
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

    fun setApproved(uri: String, approved: Boolean) {
        require(VALID_URI.matches(uri)) { "Not a Spotify URI" }
        val current = this.approved
        val next = if (approved) (current + uri).distinct() else current - uri
        val categories = assignments().apply { if (!approved) remove(uri) }
        check(preferences.edit().putString(APPROVED, next.joinToString("\n")).putString(CATEGORIES, encode(categories)).commit())
    }

    /** rePod category ids per approved URI: the folder replacement, since Spotify does not expose playlist folders. */
    fun categories(): Map<String, Set<String>> = assignments()

    fun setCategory(uri: String, categoryId: String, assigned: Boolean) {
        if (uri !in approved) return
        val all = assignments()
        val next = (all[uri].orEmpty()).let { if (assigned) it + categoryId else it - categoryId }
        if (next.isEmpty()) all.remove(uri) else all[uri] = next
        check(preferences.edit().putString(CATEGORIES, encode(all)).commit())
    }

    /** Replaces the categories of one approved item (the caller adds parent categories). */
    fun setCategories(uri: String, categoryIds: Set<String>): Boolean {
        if (uri !in approved) return false
        val all = assignments()
        if (categoryIds.isEmpty()) all.remove(uri) else all[uri] = categoryIds
        return preferences.edit().putString(CATEGORIES, encode(all)).commit()
    }

    /** Lets the library grid follow changes made elsewhere (e.g. in Options over Wi-Fi). */
    fun addListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = preferences.registerOnSharedPreferenceChangeListener(listener)
    fun removeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = preferences.unregisterOnSharedPreferenceChangeListener(listener)

    /** Restores approvals and categories from a backup in one write, replacing the current ones. */
    fun restore(approved: List<String>, categories: Map<String, Set<String>>) {
        val valid = approved.filter(VALID_URI::matches).distinct()
        val assigned = categories.filterKeys { it in valid }.filterValues { it.isNotEmpty() }
        check(preferences.edit().putString(APPROVED, valid.joinToString("\n")).putString(CATEGORIES, encode(assigned)).commit())
    }

    /** Called when a rePod category is deleted. */
    fun removeCategory(categoryId: String) {
        val all = assignments().mapValues { it.value - categoryId }.filterValues { it.isNotEmpty() }
        check(preferences.edit().putString(CATEGORIES, encode(all)).commit())
    }

    fun clear() { check(preferences.edit().clear().commit()) }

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
        private val VALID_CLIENT_ID = Regex("[0-9a-f]{32}")
        private val VALID_URI = Regex("spotify:[a-z]+(:[A-Za-z0-9_-]+)+")
        fun isValidUri(uri: String) = VALID_URI.matches(uri)
    }
}
