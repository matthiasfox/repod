package org.repod.app.library

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import org.repod.app.library.LibraryStore.CoverChoice
import org.repod.app.settings.VolumeControl
import org.repod.app.spotify.SpotifySettings

/**
 * A backup file of rePod's setup, made and restored in Options over Wi-Fi: categories, which albums
 * are approved and where they belong, their covers, the cover library's images, the approved Spotify
 * items with their categories, and the device settings (maximum volume). Music files are not part of it (they are uploaded again), nor are the Spotify
 * refresh token, Spotify titles or artwork. Albums are found again by id, then by upload folder, then by title.
 */
object LibraryBackup {
    private const val FORMAT = "repod-backup"
    private const val VERSION = 1

    data class Result(val categories: Int, val albums: Int, val missing: List<String>, val spotify: Int, val images: Int, val settings: Boolean = false)

    fun export(context: Context): ByteArray {
        val library = LibraryStore(context)
        val spotify = SpotifySettings(context)
        val groups = library.groups()
        val json = JSONObject().put("format", FORMAT).put("version", VERSION)
            .put("categories", JSONArray().apply {
                library.categories().forEach { category ->
                    put(JSONObject().put("id", category.id).put("name", category.name).apply {
                        category.parentId?.let { put("parent", it) }
                        library.coverChoice(category)?.let { put("cover", cover(it)) }
                        if (category.sort != CategorySort.NAME) put("sort", category.sort.key)
                    })
                }
            })
            .put("albums", JSONArray().apply {
                library.localCollections().forEach { album ->
                    put(JSONObject().put("id", album.id).put("title", album.title).put("approved", album.approved)
                        .put("categories", JSONArray(album.categories.toList())).apply {
                            groups[album.id]?.let { put("folder", it) }
                            library.coverChoice(album)?.let { put("cover", cover(it)) }
                        })
                }
            })
            .put("spotify", JSONObject().apply {
                spotify.clientId?.let { put("clientId", it) }
                val assigned = spotify.categories()
                val names = spotify.albumNames()
                put("items", JSONArray().apply {
                    spotify.approved.forEach { uri ->
                        put(JSONObject().put("uri", uri).put("categories", JSONArray(assigned[uri].orEmpty().toList())).apply {
                            names[uri]?.let { put("albumName", it) }
                        })
                    }
                })
            })
            .put("device", JSONObject().put("maximumVolume", VolumeControl.storedMaximum(context)))
            .put("images", JSONObject().apply {
                library.coverImages().forEach { put(it.name, Base64.encodeToString(it.readBytes(), Base64.NO_WRAP)) }
            })
        return json.toString().toByteArray()
    }

    /** Throws IllegalArgumentException for a file that is not a rePod backup. */
    fun restore(context: Context, bytes: ByteArray): Result {
        val json = runCatching { JSONObject(String(bytes)) }.getOrNull()
        require(json != null && json.optString("format") == FORMAT && json.optInt("version") in 1..VERSION) { "Not a rePod backup" }
        val library = LibraryStore(context)
        var images = 0
        json.optJSONObject("images")?.let { all ->
            all.keys().forEach { name ->
                val data = runCatching { Base64.decode(all.getString(name), Base64.DEFAULT) }.getOrNull() ?: return@forEach
                if (runCatching { library.importCoverImage(name, data) }.getOrDefault(false)) images++
            }
        }
        val categories = objects(json.optJSONArray("categories")).mapNotNull { item ->
            val id = item.optString("id").takeIf { it.isNotBlank() && it.length <= 100 } ?: return@mapNotNull null
            val name = LibraryStore.cleanCategoryName(item.optString("name")).takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val cover = item.optJSONObject("cover")?.let(::cover)
            Category(id, name, item.optString("parent").takeIf(String::isNotEmpty),
                artworkPath = (cover as? CoverChoice.Image)?.name,
                coverIndex = (cover as? CoverChoice.BuiltIn)?.index ?: Covers.defaultFor(id),
                usesBuiltInCover = cover is CoverChoice.BuiltIn, sort = CategorySort.of(item.optString("sort")))
        }.distinctBy { it.id }
        val known = categories.mapTo(HashSet()) { it.id }

        val local = library.localCollections()
        val groups = library.groups()
        val claimed = HashSet<String>()
        val albums = HashMap<String, LibraryStore.AlbumSettings>()
        val missing = ArrayList<String>()
        objects(json.optJSONArray("albums")).forEach { item ->
            val title = item.optString("title")
            val folder = item.optString("folder")
            val match = local.firstOrNull { it.id == item.optString("id") && it.id !in claimed }
                ?: local.firstOrNull { folder.isNotEmpty() && groups[it.id] == folder && it.id !in claimed }
                ?: local.filter { it.title.equals(title, ignoreCase = true) && it.id !in claimed }.singleOrNull()
            if (match == null) { missing += title; return@forEach }
            claimed += match.id
            albums[match.id] = LibraryStore.AlbumSettings(item.optBoolean("approved", false),
                strings(item.optJSONArray("categories")).filterTo(HashSet()) { it in known }, item.optJSONObject("cover")?.let(::cover))
        }
        library.restore(categories, albums)

        val spotify = SpotifySettings(context)
        var spotifyItems = 0
        json.optJSONObject("spotify")?.let { section ->
            section.optString("clientId").takeIf(String::isNotEmpty)?.let { if (spotify.clientId == null) spotify.setClientId(it) }
            val items = objects(section.optJSONArray("items")).filter { SpotifySettings.isValidUri(it.optString("uri")) }
            spotify.restore(items.map { it.getString("uri") },
                items.associate { it.getString("uri") to strings(it.optJSONArray("categories")).filterTo(HashSet()) { id -> id in known } },
                items.mapNotNull { item -> (item.opt("albumName") as? String)?.let { item.getString("uri") to it } }.toMap())
            spotifyItems = items.size
        } ?: spotify.restore(spotify.approved, spotify.categories().mapValues { (_, ids) -> ids.filterTo(HashSet()) { it in known } }, spotify.albumNames())
        // Backups from before 0.20 have no device section; the current settings then stay.
        val maximum = json.optJSONObject("device")?.optInt("maximumVolume", -1)?.takeIf { it in 0..100 }
        maximum?.let { VolumeControl.setMaximumFromAnyThread(context, it) }
        return Result(categories.size, albums.size, missing, spotifyItems, images, maximum != null)
    }

    private fun cover(choice: CoverChoice) = when (choice) {
        is CoverChoice.BuiltIn -> JSONObject().put("builtIn", choice.index)
        is CoverChoice.Image -> JSONObject().put("image", choice.name)
        CoverChoice.Original -> JSONObject().put("original", true)
    }

    fun cover(json: JSONObject): CoverChoice? = when {
        json.has("builtIn") -> json.optInt("builtIn", -1).takeIf { it in 0 until Covers.COUNT }?.let(CoverChoice::BuiltIn)
        json.has("image") -> json.optString("image").takeIf { it.matches(LibraryStore.COVER_FILE) }?.let(CoverChoice::Image)
        json.optBoolean("original") -> CoverChoice.Original
        else -> null
    }

    private fun objects(array: JSONArray?) = (0 until (array?.length() ?: 0)).mapNotNull { array?.optJSONObject(it) }
    private fun strings(array: JSONArray?) = (0 until (array?.length() ?: 0)).mapNotNull { array?.optString(it)?.takeIf(String::isNotEmpty) }
}
