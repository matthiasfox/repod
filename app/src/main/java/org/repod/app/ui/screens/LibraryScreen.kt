package org.repod.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.repod.app.R
import org.repod.app.library.AudioCollection
import org.repod.app.library.Category
import org.repod.app.library.NaturalOrder
import org.repod.app.library.CategorySort
import org.repod.app.library.sortedFor
import org.repod.app.library.childrenOf
import org.repod.app.library.subtree
import org.repod.app.library.deepest
import org.repod.app.library.pathTo
import org.repod.app.library.label
import org.repod.app.ui.components.CategoryCover
import androidx.compose.foundation.layout.Box
import org.repod.app.spotify.SpotifyCard
import org.repod.app.spotify.SpotifyEntry
import org.repod.app.spotify.spotifyProblem
import org.repod.app.spotify.spotifyReady
import androidx.compose.runtime.remember
import org.repod.app.ui.components.CollectionCover
import org.repod.app.ui.components.formatTime
import org.repod.app.ui.theme.Muted
import org.repod.app.ui.theme.Panel
import org.repod.app.ui.theme.Highlight

/**
 * The library: at each level first the category tiles, then the albums that belong exactly here
 * (at the top: everything without a category). [path] is the opened category path, "id/id".
 */
@Composable
fun LibraryScreen(availableCollections: List<AudioCollection>, categories: List<Category>, onCollection: (String) -> Unit,
    spotify: List<SpotifyEntry> = emptyList(), onSpotifyPlay: (String) -> Unit = {}, onOpenInSpotify: (String) -> Unit = {},
    path: String = "", onPathChange: (String) -> Unit = {}) {
    val opened = openedCategory(path, categories)
    // Local albums and approved Spotify items share one grid, sorted by title; Spotify items carry Spotify's icon.
    val all = remember(availableCollections, spotify) {
        (availableCollections.map { LibraryEntry.Local(it) } + spotify.map { LibraryEntry.Remote(it) })
            .sortedWith(compareBy<LibraryEntry> { it.title == null }.thenBy(NaturalOrder) { it.title.orEmpty() })
    }
    // Every entry appears at its deepest assigned categories; a tile counts everything below it.
    val placed = remember(all, categories) { all.associateWith { categories.deepest(it.categories) } }
    val order = categories.find { it.id == opened }?.sort ?: CategorySort.NAME
    val entries = placed.filterValues { if (opened == null) it.isEmpty() else opened in it }.keys.toList()
        .sortedFor(order, title = { it.title }, date = { it.date })
    val tiles = remember(placed, opened, categories) {
        categories.childrenOf(opened).map { category ->
            val below = categories.subtree(category.id)
            category to placed.values.count { it.any(below::contains) }
        }.filter { it.second > 0 }
    }
    val spotifyEnabled = spotify.isNotEmpty() && spotifyReady()
    val problem = if (spotify.isNotEmpty()) spotifyProblem() else null
    val total = if (opened == null) all.size else categories.subtree(opened).let { below -> placed.values.count { it.any(below::contains) } }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(144.dp),
        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            val count = pluralStringResource(R.plurals.collection_count, total, total)
            // Inside a category this line is also the way back up, so the category name appears only once.
            if (opened != null) org.repod.app.ui.components.BackRow(categories.find { it.id == opened }?.name.orEmpty(), R.string.back_up,
                onBack = { onPathChange(parentPath(path, categories)) }, modifier = Modifier.testTag("category-back"), trailing = count)
            else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(stringResource(R.string.your_library), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).testTag("library-title"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(count, style = MaterialTheme.typography.labelSmall, color = Muted)
            }
        }
        problem?.let { item(span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = Muted, modifier = Modifier.testTag("spotify-hint"))
        } }
        items(tiles, key = { "category:" + it.first.id }) { (category, count) ->
            CategoryCard(category, count, onClick = { onPathChange(categories.pathTo(category.id).joinToString("/") { it.id }) })
        }
        items(entries, key = { it.key }) { entry ->
            when (entry) {
                is LibraryEntry.Local -> CollectionCard(entry.collection, "", onClick = { onCollection(entry.collection.id) })
                is LibraryEntry.Remote -> SpotifyCard(entry.entry, "", spotifyEnabled, onPlay = { onSpotifyPlay(entry.entry.uri) },
                    onOpenInSpotify = { onOpenInSpotify(entry.entry.uri) })
            }
        }
        if (entries.isEmpty() && tiles.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Panel).padding(24.dp).testTag("library-empty")) {
                val nothing = availableCollections.isEmpty() && spotify.isEmpty()
                Text(stringResource(if (nothing) R.string.library_empty_title else R.string.category_empty_title),
                    style = MaterialTheme.typography.titleMedium)
                if (nothing) {
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.library_empty_body), style = MaterialTheme.typography.bodyMedium, color = Muted)
                }
            }
        }
    }
}

/** The deepest still existing category of [path]; a deleted category ends the path there. */
fun openedCategory(path: String, categories: List<Category>): String? {
    val ids = path.split('/').filter(String::isNotEmpty)
    return ids.indices.takeWhile { index -> categories.childrenOf(ids.getOrNull(index - 1)).any { it.id == ids[index] } }.lastOrNull()?.let(ids::get)
}

/** One level up from [path], or the top level. */
fun parentPath(path: String, categories: List<Category>): String {
    val opened = openedCategory(path, categories) ?: return ""
    return categories.pathTo(opened).dropLast(1).joinToString("/") { it.id }
}

/** A category as a large tile: its cover on a small stack, so it reads as "more inside" next to the albums. */
@Composable
private fun CategoryCard(category: Category, count: Int, onClick: () -> Unit) {
    val description = stringResource(R.string.open_category, category.name)
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).testTag("category-tile")
        .semantics { contentDescription = description }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            Box(Modifier.matchParentSize().padding(start = 12.dp, end = 12.dp).clip(RoundedCornerShape(20.dp)).background(Highlight.copy(alpha = 0.35f)))
            Box(Modifier.matchParentSize().padding(start = 6.dp, end = 6.dp, top = 5.dp).clip(RoundedCornerShape(20.dp)).background(Highlight.copy(alpha = 0.6f)))
            CategoryCover(category, Modifier.matchParentSize().padding(top = 10.dp).clip(RoundedCornerShape(20.dp)))
        }
        Spacer(Modifier.height(12.dp))
        Text(pluralStringResource(R.plurals.category_usage, count, count).uppercase(java.util.Locale.getDefault()),
            style = MaterialTheme.typography.labelSmall, color = Highlight, maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Text(category.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CollectionCard(collection: AudioCollection, label: String, onClick: () -> Unit) {
    val description = stringResource(R.string.open_collection, collection.title)
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = description }) {
        CollectionCover(collection, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp)))
        Spacer(Modifier.height(12.dp))
        if (label.isNotEmpty()) {
            Text(label.uppercase(java.util.Locale.getDefault()), style = MaterialTheme.typography.labelSmall, color = Highlight, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
        }
        Text(collection.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(3.dp))
        Text(collection.subtitle, style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private sealed interface LibraryEntry {
    val key: String
    val title: String?
    val categories: Set<String>
    /** Release date for category sorting; only Spotify albums have one. */
    val date: String? get() = null

    data class Local(val collection: AudioCollection) : LibraryEntry {
        override val key get() = "local:" + collection.id
        override val title get() = collection.title
        override val categories get() = collection.categories
    }

    data class Remote(val entry: SpotifyEntry) : LibraryEntry {
        override val key get() = entry.uri
        override val title get() = entry.item?.title
        override val categories get() = entry.categories
        override val date get() = entry.item?.releaseDate
    }
}
