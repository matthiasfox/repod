package org.repod.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.repod.app.R
import org.repod.app.library.AudioCollection
import org.repod.app.playback.PlaybackViewState
import org.repod.app.ui.components.CollectionCover
import org.repod.app.ui.components.PrimaryPlayAction
import org.repod.app.ui.components.RePodGlyph
import org.repod.app.ui.components.RePodIcon
import org.repod.app.ui.components.formatTime
import org.repod.app.ui.theme.Accent
import org.repod.app.ui.theme.Muted
import org.repod.app.ui.theme.Panel
import org.repod.app.ui.theme.Highlight

@Composable
fun CollectionScreen(collection: AudioCollection, categoryLabel: String, state: PlaybackViewState?, onPlay: (Int?) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CollectionCover(collection, Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(30.dp)))
            }
        }
        item {
            Column(Modifier.padding(top = 12.dp)) {
                if (categoryLabel.isNotEmpty()) {
                    Text(categoryLabel.uppercase(java.util.Locale.getDefault()), style = MaterialTheme.typography.labelSmall, color = Highlight)
                    Spacer(Modifier.height(8.dp))
                }
                Text(collection.title, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(5.dp))
                Text(collection.subtitle, style = MaterialTheme.typography.bodyLarge, color = Muted)
                Spacer(Modifier.height(12.dp))
                Text(pluralStringResource(R.plurals.track_count_duration, collection.tracks.size, collection.tracks.size,
                    pluralStringResource(R.plurals.minutes_short, collection.durationSeconds / 60, collection.durationSeconds / 60)),
                    style = MaterialTheme.typography.labelLarge, color = Accent)
                Spacer(Modifier.height(18.dp))
                PrimaryPlayAction(state?.collectionId == collection.id && state.positionSeconds > 0, onClick = { onPlay(null) })
                Spacer(Modifier.height(10.dp))
                Spacer(Modifier.height(28.dp))
                Text(stringResource(R.string.track_list), style = MaterialTheme.typography.titleMedium)
            }
        }
        itemsIndexed(collection.tracks, key = { _, track -> track.id }) { index, track ->
            val selected = state?.collectionId == collection.id && state.trackIndex == index
            val description = stringResource(R.string.play_track, track.title)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(if (selected) Accent.copy(alpha = 0.09f) else Panel)
                    .clickable(role = Role.Button, onClick = { onPlay(index) }).semantics { contentDescription = description }.padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selected) RePodGlyph(RePodIcon.SOUND, Accent, Modifier.size(22.dp))
                else Text("%02d".format(java.util.Locale.ROOT, index + 1), color = Muted, style = MaterialTheme.typography.labelLarge)
                Text(track.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(formatTime(track.durationSeconds), color = Muted, style = org.repod.app.ui.theme.PixelLabel)
            }
        }
    }
}
