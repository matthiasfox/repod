package org.repod.app.library

data class PreviewTrack(val id: String, val title: String, val durationSeconds: Int, val audioPath: String? = null)

data class AudioCollection(
    val id: String,
    val title: String,
    val subtitle: String,
    val tracks: List<PreviewTrack>,
    /** An uploaded or embedded image; kept even while a built-in cover is chosen. */
    val artworkPath: String? = null,
    /** Built-in cover shown when [usesBuiltInCover] or when there is no image. */
    val coverIndex: Int = 0,
    val usesBuiltInCover: Boolean = false,
    val approved: Boolean = true,
    /** Ids of administrator-defined categories; a collection may belong to several or none. */
    val categories: Set<String> = emptySet(),
) {
    val durationSeconds: Int get() = tracks.sumOf { it.durationSeconds }
    val displayedArtwork: String? get() = artworkPath.takeUnless { usesBuiltInCover }
}

/**
 * A freely named library category, created by an administrator in the options; [parentId] nests it under another one.
 * In the library it is a tile like an album, with a built-in cover or an image uploaded over Wi-Fi.
 */
data class Category(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val artworkPath: String? = null,
    val coverIndex: Int = Covers.defaultFor(id),
    val usesBuiltInCover: Boolean = false,
    /** How the albums directly inside this category are ordered in the library. */
    val sort: CategorySort = CategorySort.NAME,
) {
    val displayedArtwork: String? get() = artworkPath.takeUnless { usesBuiltInCover }
}

/** rePod's built-in, procedurally drawn covers. */
object Covers {
    const val COUNT = 50
    /** A stable default so every collection without an image still gets its own look. */
    fun defaultFor(id: String) = Math.floorMod(id.hashCode(), COUNT)
}
