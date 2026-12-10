package org.repod.app.library

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local copies and explicit grants; no retained external URI permissions or external content fallback.
 * A collection holds one or more tracks. Entries written before 0.14 (one track, no "tracks" array)
 * are read unchanged as single-track collections.
 */
class LibraryStore(private val context: Context) {
    private val preferences = context.getSharedPreferences("repod_library", Context.MODE_PRIVATE)
    private val mediaDirectory = File(context.filesDir, "audio").apply { mkdirs() }

    /** Result of a network upload, for the sender's progress list. */
    data class UploadResult(val collectionTitle: String, val trackTitle: String?, val duplicate: Boolean = false)

    private class Metadata(val title: String, val album: String, val artist: String, val seconds: Int, val trackNumber: Int)

    fun localCollections(): List<AudioCollection> = synchronized(lock) {
        val entries = entries()
        (0 until entries.length()).map { index -> collection(entries.getJSONObject(index)) }.sortedWith(compareBy(NaturalOrder) { it.title })
    }

    private fun collection(item: JSONObject): AudioCollection {
        val tracks = item.optJSONArray("tracks")?.let { array ->
            (0 until array.length()).map { array.getJSONObject(it) }
                .sortedWith(compareBy({ it.optInt("number", Int.MAX_VALUE) }, { it.optString("file") }))
                .map { PreviewTrack(it.getString("id"), it.getString("title"), it.getInt("seconds"), it.getString("audio")) }
        } ?: listOf(PreviewTrack(item.getString("id"), item.getString("title"), item.getInt("seconds"), item.getString("audio")))
        val id = item.getString("id")
        val preset = item.optInt("preset", -1).takeIf { it in 0 until Covers.COUNT }
        return AudioCollection(
            id = id, title = item.getString("title"), subtitle = item.optString("subtitle"), tracks = tracks,
            artworkPath = item.optString("artwork").takeIf { it.isNotBlank() && File(it).isFile },
            coverIndex = preset ?: Covers.defaultFor(id), usesBuiltInCover = preset != null,
            approved = item.optBoolean("approved", false),
            categories = item.optJSONArray("categories")?.let { array -> (0 until array.length()).map(array::getString).toSet() }.orEmpty(),
        )
    }

    fun visibleCollections() = localCollections().filter { it.approved && it.tracks.isNotEmpty() }
    fun find(id: String) = visibleCollections().find { it.id == id }

    fun playable(mediaId: String): Pair<AudioCollection, PreviewTrack>? {
        val collection = localCollections().firstOrNull { it.approved && it.tracks.any { track -> track.id == mediaId } } ?: return null
        val track = collection.tracks.first { it.id == mediaId }
        if (!isOwnFile(File(track.audioPath ?: return null))) return null
        return collection to track
    }

    fun setApproved(id: String, approved: Boolean) = synchronized(lock) {
        val entries = entries()
        for (index in 0 until entries.length()) {
            val item = entries.getJSONObject(index)
            if (item.getString("id") == id) item.put("approved", approved)
        }
        save(entries)
    }

    /** [index] picks a built-in cover; null returns to the collection's own image. */
    fun setCover(collectionId: String, index: Int?) = synchronized(lock) {
        require(index == null || index in 0 until Covers.COUNT)
        val entries = entries()
        for (position in 0 until entries.length()) entries.getJSONObject(position).takeIf { it.getString("id") == collectionId }?.let {
            if (index == null) it.remove("preset") else it.put("preset", index)
        }
        save(entries)
    }

    /** Categories exist only once an administrator creates them; there are no built-in defaults. */
    fun categories(): List<Category> = synchronized(lock) {
        val array = JSONArray(preferences.getString("categories", "[]"))
        (0 until array.length()).map { array.getJSONObject(it) }
            .map { item ->
                val id = item.getString("id")
                val preset = item.optInt("preset", -1).takeIf { it in 0 until Covers.COUNT }
                Category(id, item.getString("name"), item.optString("parent").takeIf(String::isNotEmpty),
                    artworkPath = item.optString("artwork").takeIf { it.isNotBlank() && File(it).isFile },
                    coverIndex = preset ?: Covers.defaultFor(id), usesBuiltInCover = preset != null, sort = CategorySort.of(item.optString("sort")))
            }
    }

    private fun saveCategories(categories: List<Category>, editor: android.content.SharedPreferences.Editor = preferences.edit()) {
        val array = JSONArray(categories.map { category ->
            JSONObject().put("id", category.id).put("name", category.name).apply {
                category.parentId?.let { put("parent", it) }
                category.artworkPath?.let { put("artwork", it) }
                if (category.usesBuiltInCover) put("preset", category.coverIndex)
                if (category.sort != CategorySort.NAME) put("sort", category.sort.key)
            }
        })
        check(editor.putString("categories", array.toString()).commit())
    }

    fun setCategorySort(id: String, sort: CategorySort): Boolean = synchronized(lock) {
        val existing = categories()
        if (existing.none { it.id == id }) return false
        saveCategories(existing.map { if (it.id == id) it.copy(sort = sort) else it })
        true
    }

    /** Returns false for a blank name, an unknown parent or a name that already exists next to it. */
    fun addCategory(rawName: String, parentId: String? = null): Boolean = synchronized(lock) {
        val name = cleanCategoryName(rawName)
        val existing = categories()
        if (name.isEmpty() || (parentId != null && existing.none { it.id == parentId })) return false
        if (existing.childrenOf(parentId).any { it.name.equals(name, ignoreCase = true) }) return false
        saveCategories(existing + Category("category-${UUID.randomUUID()}", name, parentId))
        true
    }

    /** Moves a category (with everything below it) under [parentId], or to the top level with null. */
    fun moveCategory(id: String, parentId: String?): Boolean = synchronized(lock) {
        val existing = categories()
        val category = existing.find { it.id == id } ?: return false
        if (parentId != null && (existing.none { it.id == parentId } || parentId in existing.subtree(id))) return false
        if (existing.childrenOf(parentId).any { it.id != id && it.name.equals(category.name, ignoreCase = true) }) return false
        saveCategories(existing.map { if (it.id == id) it.copy(parentId = parentId) else it })
        true
    }

    /** [index] picks a built-in cover for a category tile; null returns to its uploaded image. */
    fun setCategoryCover(id: String, index: Int?) = synchronized(lock) {
        require(index == null || index in 0 until Covers.COUNT)
        saveCategories(categories().map { if (it.id != id) it else if (index == null) it.copy(usesBuiltInCover = false)
            else it.copy(coverIndex = index, usesBuiltInCover = true) })
    }

    /** Returns false for a blank name or a name that already exists next to it. */
    fun renameCategory(id: String, rawName: String): Boolean = synchronized(lock) {
        val name = cleanCategoryName(rawName)
        val existing = categories()
        val category = existing.find { it.id == id } ?: return false
        if (name.isEmpty() || existing.childrenOf(category.parentId).any { it.id != id && it.name.equals(name, ignoreCase = true) }) return false
        saveCategories(existing.map { if (it.id == id) it.copy(name = name) else it })
        true
    }

    /** Deletes one category; its sub-categories move up one level and the content itself is kept. */
    fun removeCategory(id: String) = synchronized(lock) {
        val existing = categories()
        val parent = existing.find { it.id == id }?.parentId
        val remaining = existing.filter { it.id != id }.map { if (it.parentId == id) it.copy(parentId = parent) else it }
        val entries = entries()
        for (index in 0 until entries.length()) setMembership(entries.getJSONObject(index), id, false)
        saveCategories(remaining, preferences.edit().putString("collections", entries.toString()))
    }

    fun setCategory(collectionId: String, categoryId: String, assigned: Boolean) = synchronized(lock) {
        if (assigned && categories().none { it.id == categoryId }) return
        val entries = entries()
        for (index in 0 until entries.length()) entries.getJSONObject(index).takeIf { it.getString("id") == collectionId }?.let { setMembership(it, categoryId, assigned) }
        save(entries)
    }

    /** Sets all categories of one collection at once; parents of a chosen sub-category are added, unknown ids dropped. */
    fun setCategories(collectionId: String, ids: Set<String>) = synchronized(lock) {
        val existing = categories()
        val known = ids.filter { id -> existing.any { it.id == id } }
        val complete = (known + known.flatMap { existing.ancestorsOf(it) }).distinct()
        val entries = entries()
        for (index in 0 until entries.length()) entries.getJSONObject(index).takeIf { it.getString("id") == collectionId }?.put("categories", JSONArray(complete))
        save(entries)
    }

    // ---- Cover library: every image uploaded on the transfer page, shared by albums and category tiles. ----

    /** How an album or a category tile looks: a built-in cover, an image from the cover library, or the album's own embedded artwork. */
    sealed interface CoverChoice {
        data class BuiltIn(val index: Int) : CoverChoice
        data class Image(val name: String) : CoverChoice
        data object Original : CoverChoice
    }

    /** Newest first. */
    fun coverImages(): List<File> = mediaDirectory.listFiles { file -> file.isFile && file.name.matches(COVER_FILE) }
        ?.sortedByDescending { it.lastModified() }.orEmpty()

    fun coverImage(name: String): File? = File(mediaDirectory, name).takeIf { name.matches(COVER_FILE) && isOwnFile(it) }

    /** Adds an uploaded jpg/png to the library (scaled and re-encoded); returns its name. */
    fun addCoverImage(source: File): String = try {
        val image = File(mediaDirectory, "cover-${UUID.randomUUID()}.jpg")
        writeArtwork(source, image)
        image.name
    } finally { source.delete() }

    /** Restores one image from a backup under its own name; an existing image is kept. */
    fun importCoverImage(name: String, bytes: ByteArray): Boolean {
        if (!name.matches(COVER_FILE)) return false
        val image = File(mediaDirectory, name)
        if (image.isFile) return true
        require(bytes.size in 1..10_000_000) { "Cover image too large" }
        saveJpeg(decodeScaled(bytes) ?: return false, image)
        return true
    }

    /** Deletes an image from the library; albums using it fall back to their own artwork or a built-in cover, tiles to a built-in cover. */
    fun deleteCoverImage(name: String): Boolean = synchronized(lock) {
        val image = coverImage(name) ?: return false
        val entries = entries()
        for (index in 0 until entries.length()) entries.getJSONObject(index).takeIf { File(it.optString("artwork")).name == name }?.let {
            it.put("artwork", originalArtwork(it)?.absolutePath.orEmpty())
        }
        val categories = categories().map { if (it.artworkPath?.let(::File)?.name == name) it.copy(artworkPath = null) else it }
        saveCategories(categories, preferences.edit().putString("collections", entries.toString()))
        image.delete()
    }

    /** The artwork embedded in the collection's own files, if any. */
    fun originalArtwork(collectionId: String): File? = synchronized(lock) {
        val entries = entries()
        (0 until entries.length()).map(entries::getJSONObject).firstOrNull { it.getString("id") == collectionId }?.let(::originalArtwork)
    }

    private fun originalArtwork(item: JSONObject): File? {
        val audio = item.optJSONArray("tracks")?.let { tracks -> (0 until tracks.length()).map { tracks.getJSONObject(it).optString("audio") } }
            ?: listOf(item.optString("audio"))
        return audio.filter { it.isNotBlank() }.map { File(it.substringBeforeLast('.') + ".jpg") }.firstOrNull(::isOwnFile)
    }

    fun coverChoice(collection: AudioCollection): CoverChoice? = when {
        collection.usesBuiltInCover -> CoverChoice.BuiltIn(collection.coverIndex)
        collection.artworkPath == null -> null
        File(collection.artworkPath).name.matches(COVER_FILE) -> CoverChoice.Image(File(collection.artworkPath).name)
        else -> CoverChoice.Original
    }

    fun coverChoice(category: Category): CoverChoice? = when {
        category.usesBuiltInCover -> CoverChoice.BuiltIn(category.coverIndex)
        category.artworkPath != null -> CoverChoice.Image(File(category.artworkPath).name)
        else -> null
    }

    /** Sets the cover of an album or a category tile; false for an unknown target or image. */
    fun chooseCover(id: String, choice: CoverChoice): Boolean = synchronized(lock) {
        if (choice is CoverChoice.BuiltIn && choice.index !in 0 until Covers.COUNT) return false
        val image = (choice as? CoverChoice.Image)?.let { coverImage(it.name)?.takeIf(File::isFile) ?: return false }
        val existing = categories()
        if (existing.any { it.id == id }) {
            saveCategories(existing.map { category -> if (category.id != id) category else when (choice) {
                is CoverChoice.BuiltIn -> category.copy(coverIndex = choice.index, usesBuiltInCover = true)
                is CoverChoice.Image -> category.copy(artworkPath = checkNotNull(image).absolutePath, usesBuiltInCover = false)
                CoverChoice.Original -> return false
            } })
            return true
        }
        val entries = entries()
        val item = (0 until entries.length()).map(entries::getJSONObject).firstOrNull { it.getString("id") == id } ?: return false
        when (choice) {
            is CoverChoice.BuiltIn -> item.put("preset", choice.index)
            is CoverChoice.Image -> { item.put("artwork", checkNotNull(image).absolutePath); item.remove("preset") }
            CoverChoice.Original -> { item.put("artwork", (originalArtwork(item) ?: return false).absolutePath); item.remove("preset") }
        }
        save(entries)
        true
    }

    // ---- Backup ----

    /** The upload folder each collection came from, so a backup still finds it after the music is uploaded again. */
    fun groups(): Map<String, String> = synchronized(lock) {
        val entries = entries()
        (0 until entries.length()).map(entries::getJSONObject).filter { it.has("group") }.associate { it.getString("id") to it.getString("group") }
    }

    data class AlbumSettings(val approved: Boolean, val categories: Set<String>, val cover: CoverChoice?)

    /**
     * Replaces every category (keeping the backup's ids) and applies [albums] by collection id, in one write.
     * Collections not in [albums] keep their settings, minus memberships of categories that no longer exist.
     */
    fun restore(categories: List<Category>, albums: Map<String, AlbumSettings>) = synchronized(lock) {
        val ids = categories.mapTo(HashSet()) { it.id }
        val restored = categories.map { category ->
            category.copy(parentId = category.parentId?.takeIf { it in ids && it != category.id },
                artworkPath = category.artworkPath?.let { coverImage(File(it).name) }?.takeIf(File::isFile)?.absolutePath)
        }
        val entries = entries()
        for (index in 0 until entries.length()) {
            val item = entries.getJSONObject(index)
            val settings = albums[item.getString("id")]
            val current = item.optJSONArray("categories")?.let { array -> (0 until array.length()).map(array::getString) }.orEmpty()
            item.put("categories", JSONArray((settings?.categories ?: current).filter { it in ids }.distinct()))
            if (settings == null) continue
            item.put("approved", settings.approved)
            when (val cover = settings.cover) {
                is CoverChoice.BuiltIn -> if (cover.index in 0 until Covers.COUNT) item.put("preset", cover.index)
                is CoverChoice.Image -> coverImage(cover.name)?.takeIf(File::isFile)?.let { item.put("artwork", it.absolutePath); item.remove("preset") }
                CoverChoice.Original -> originalArtwork(item)?.let { item.put("artwork", it.absolutePath); item.remove("preset") }
                null -> Unit
            }
        }
        saveCategories(restored, preferences.edit().putString("collections", entries.toString()))
    }

    private fun setMembership(item: JSONObject, categoryId: String, assigned: Boolean) {
        val current = item.optJSONArray("categories")?.let { array -> (0 until array.length()).map(array::getString) }.orEmpty()
        val updated = if (assigned) (current + categoryId).distinct() else current - categoryId
        item.put("categories", JSONArray(updated))
    }

    /** Document-picker import: each file becomes its own collection that still needs approval. */
    fun importFile(uri: Uri): String {
        val displayName = if (uri.scheme == "file") File(checkNotNull(uri.path)).name else context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "Audio"
        val id = "local-${UUID.randomUUID()}"
        val audio = File(mediaDirectory, "$id.${extension(displayName) ?: "audio"}")
        val artwork = File(mediaDirectory, "$id.jpg")
        try {
            checkNotNull(context.contentResolver.openInputStream(uri)).use { input -> audio.outputStream().use(input::copyTo) }
            val metadata = readMetadata(audio, displayName, artwork)
            synchronized(lock) {
                val entries = entries()
                entries.put(JSONObject().put("id", id).put("title", metadata.title).put("subtitle", metadata.album)
                    .put("seconds", metadata.seconds).put("audio", audio.absolutePath).put("artwork", if (artwork.isFile) artwork.absolutePath else "")
                    .put("approved", false))
                save(entries)
            }
            return id
        } catch (error: Exception) {
            audio.delete(); artwork.delete()
            throw error
        }
    }

    /**
     * Network upload from the authenticated transfer screen. Tracks are grouped by their folder
     * (or, for loose files, by album tag) into one collection, like an album on an MP3 player.
     * Image files named cover/folder/front become the collection artwork. [approve] is the
     * administrator's explicit choice on the transfer screen: without it, the whole collection
     * is withdrawn until it is approved again, so new tracks can never appear unapproved.
     */
    fun importUpload(source: File, folder: String?, fileName: String, approve: Boolean): UploadResult {
        val name = cleanName(fileName) ?: throw IllegalArgumentException("Invalid file name")
        val group = folder?.let(::cleanName)
        try {
            if (isCoverImage(name)) {
                val key = group ?: throw IllegalArgumentException("Cover image needs a folder")
                val image = File(mediaDirectory, "cover-${UUID.randomUUID()}.jpg")
                writeArtwork(source, image)
                synchronized(lock) {
                    val entries = entries()
                    val item = findGroup(entries, key) ?: newGroup(entries, key, key, "")
                    replaceArtwork(item, image)
                    item.remove("preset")
                    item.put("approved", approve)
                    save(entries)
                    return UploadResult(item.getString("title"), null)
                }
            }
            val extension = extension(name) ?: throw IllegalArgumentException("Unsupported file type")
            val trackId = "local-${UUID.randomUUID()}"
            val audio = File(mediaDirectory, "$trackId.$extension")
            val artwork = File(mediaDirectory, "$trackId.jpg")
            check(source.renameTo(audio) || run { source.copyTo(audio, overwrite = false); source.delete(); true })
            val metadata = try { readMetadata(audio, name, artwork) } catch (error: Exception) { audio.delete(); artwork.delete(); throw error }
            val key = group ?: metadata.album.takeIf { it.isNotBlank() } ?: metadata.title
            synchronized(lock) {
                val entries = entries()
                val item = findGroup(entries, key) ?: newGroup(entries, key, group ?: metadata.album.ifBlank { metadata.title },
                    if (metadata.artist.isNotBlank()) metadata.artist else metadata.album)
                val tracks = item.optJSONArray("tracks") ?: JSONArray().also { item.put("tracks", it) }
                if ((0 until tracks.length()).any { tracks.getJSONObject(it).optString("file") == name }) {
                    audio.delete(); artwork.delete()
                    return UploadResult(item.getString("title"), metadata.title, duplicate = true)
                }
                tracks.put(JSONObject().put("id", trackId).put("title", metadata.title).put("seconds", metadata.seconds)
                    .put("audio", audio.absolutePath).put("number", metadata.trackNumber).put("file", name))
                if (artwork.isFile) {
                    if (item.optString("artwork").isBlank()) item.put("artwork", artwork.absolutePath) else artwork.delete()
                }
                item.put("approved", approve)
                save(entries)
                return UploadResult(item.getString("title"), metadata.title)
            }
        } finally { source.delete() }
    }

    fun remove(id: String) = synchronized(lock) {
        setApproved(id, false)
        val entries = entries()
        val removedTracks = mutableListOf<String>()
        for (index in entries.length() - 1 downTo 0) {
            val item = entries.getJSONObject(index)
            if (item.getString("id") == id) {
                // Images from the cover library stay there; they may be used elsewhere too.
                val files = mutableListOf(item.optString("audio"), item.optString("artwork").takeUnless { File(it).name.matches(COVER_FILE) }.orEmpty())
                item.optJSONArray("tracks")?.let { tracks ->
                    for (track in 0 until tracks.length()) tracks.getJSONObject(track).let {
                        files += it.optString("audio"); files += it.optString("audio").substringBeforeLast('.') + ".jpg"
                        removedTracks += it.getString("id")
                    }
                } ?: removedTracks.add(id)
                files.filter { it.isNotBlank() }.map(::File).filter(::isOwnFile).forEach { it.delete() }
                entries.remove(index)
            }
        }
        save(entries)
        val progress = context.getSharedPreferences("repod_progress", Context.MODE_PRIVATE)
        progress.edit().apply {
            removedTracks.forEach(::remove)
            if (progress.getString("active", null) in removedTracks) remove("active")
        }.apply()
    }

    /** Free space for uploads, keeping a reserve for the system. */
    fun availableBytes() = (mediaDirectory.usableSpace - 64L * 1024 * 1024).coerceAtLeast(0)
    fun uploadTarget(): File = File(mediaDirectory, "upload-${UUID.randomUUID()}.part")

    fun addListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = preferences.registerOnSharedPreferenceChangeListener(listener)
    fun removeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = preferences.unregisterOnSharedPreferenceChangeListener(listener)

    private fun entries() = JSONArray(preferences.getString("collections", "[]"))
    private fun save(entries: JSONArray) = check(preferences.edit().putString("collections", entries.toString()).commit())
    private fun isOwnFile(file: File) = file.isFile && file.canonicalPath.startsWith(mediaDirectory.canonicalPath + File.separator)

    private fun findGroup(entries: JSONArray, key: String): JSONObject? =
        (0 until entries.length()).map { entries.getJSONObject(it) }.firstOrNull { it.optString("group") == key && it.has("tracks") }

    private fun newGroup(entries: JSONArray, key: String, title: String, subtitle: String) = JSONObject()
        .put("id", "local-${UUID.randomUUID()}").put("group", key).put("title", title.take(200)).put("subtitle", subtitle.take(200))
        .put("tracks", JSONArray()).put("artwork", "").put("approved", false).also { entries.put(it) }

    /** The previous image stays in the cover library (and embedded artwork with its track). */
    private fun replaceArtwork(item: JSONObject, image: File) { item.put("artwork", image.absolutePath) }

    private fun readMetadata(audio: File, displayName: String, artwork: File): Metadata {
        val metadata = MediaMetadataRetriever()
        try {
            metadata.setDataSource(audio.absolutePath)
            val duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
            require(duration > 0 && metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes")
            metadata.embeddedPicture?.takeIf { it.size <= 8_000_000 }?.let { bytes -> decodeScaled(bytes)?.let { saveJpeg(it, artwork) } }
            return Metadata(
                title = (metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
                    ?: displayName.substringBeforeLast('.')).take(200),
                album = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty().take(200),
                artist = (metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                    ?: metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)).orEmpty().take(200),
                seconds = (duration / 1000).coerceIn(1, Int.MAX_VALUE.toLong()).toInt(),
                trackNumber = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                    ?.substringBefore('/')?.trim()?.toIntOrNull() ?: Int.MAX_VALUE,
            )
        } finally { metadata.release() }
    }

    private fun writeArtwork(source: File, target: File) {
        require(source.length() in 1..10_000_000) { "Cover image too large" }
        val image = decodeScaled(source.readBytes()) ?: throw IllegalArgumentException("Not an image")
        saveJpeg(image, target)
    }

    private fun decodeScaled(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = 1
            while (bounds.outWidth / inSampleSize > 768 || bounds.outHeight / inSampleSize > 768) inSampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private fun saveJpeg(image: Bitmap, target: File) {
        try { target.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 85, it) } } finally { image.recycle() }
    }

    companion object {
        private val lock = Any()
        const val MAX_CATEGORY_NAME = 30
        val COVER_FILE = Regex("cover-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.jpg")
        fun cleanCategoryName(raw: String) = raw.filter { it >= ' ' && it != '\u007f' }.trim().take(MAX_CATEGORY_NAME)
        private val extensions = setOf("mp3", "m4a", "aac", "flac", "m4b", "ogg", "opus", "wav")
        private val coverNames = setOf("cover", "folder", "front", "albumart")
        fun extension(name: String) = name.substringAfterLast('.', "").lowercase().takeIf { it in extensions }
        fun isCoverImage(name: String) = name.substringBeforeLast('.').lowercase() in coverNames &&
            name.substringAfterLast('.', "").lowercase() in setOf("jpg", "jpeg", "png")
        fun isAcceptedUpload(name: String) = extension(name) != null || isCoverImage(name)

        /** Keeps a single readable name: no path separators, control characters or hidden-file prefix. */
        fun cleanName(raw: String): String? = raw.substringAfterLast('/').substringAfterLast('\\')
            .filter { it >= ' ' && it != '\u007f' }.trim().trimStart('.').take(120).takeIf { it.isNotBlank() }
    }
}
