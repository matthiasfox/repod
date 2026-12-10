package org.repod.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.repod.app.R
import org.repod.app.settings.VolumeControl
import org.repod.app.ui.components.VolumeSlider
import org.repod.app.playback.PlaybackViewState
import org.repod.app.ui.components.CollectionCover
import org.repod.app.ui.components.GlyphButton
import org.repod.app.ui.components.PlayButton
import org.repod.app.ui.components.RePodIcon
import org.repod.app.ui.components.formatTime
import org.repod.app.ui.theme.Accent
import org.repod.app.ui.theme.Muted
import org.repod.app.ui.theme.Panel
import kotlin.math.roundToInt

@Composable
fun PlayerScreen(
    state: PlaybackViewState,
    onToggle: () -> Unit,
    onSeek: (Int) -> Unit,
    onSkip: (Int) -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    volume: VolumeControl.State,
    onVolumeChange: (Float) -> Unit,
) {
    val seekLabel = stringResource(R.string.seek_position)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CollectionCover(state.collection, Modifier.widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(32.dp)))
            Spacer(Modifier.height(28.dp))
            Text(state.track.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.player_collection, state.collection.title), style = MaterialTheme.typography.bodyMedium, color = Muted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(22.dp))
            Slider(value = state.positionSeconds.toFloat(), onValueChange = { onSeek(it.roundToInt()) },
                valueRange = 0f..state.track.durationSeconds.toFloat(), modifier = Modifier.fillMaxWidth().semantics { contentDescription = seekLabel })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(state.positionSeconds), style = org.repod.app.ui.theme.PixelLabel, color = Muted)
                Text(formatTime(state.track.durationSeconds), style = org.repod.app.ui.theme.PixelLabel, color = Muted)
            }
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                GlyphButton(RePodIcon.PREVIOUS, R.string.previous_track, onPrevious)
                GlyphButton(RePodIcon.REWIND, R.string.rewind, onClick = { onSkip(-15) })
                PlayButton(state.isPlaying, onToggle, large = true)
                GlyphButton(RePodIcon.FORWARD, R.string.forward, onClick = { onSkip(30) })
                GlyphButton(RePodIcon.NEXT, R.string.next_track, onNext, enabled = state.trackIndex < state.collection.tracks.lastIndex)
            }
            Spacer(Modifier.height(26.dp))
            VolumeSlider(volume, onVolumeChange, Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            Text(stringResource(if (state.isPlaying) R.string.audio_playing else R.string.audio_paused), style = MaterialTheme.typography.labelLarge, color = Accent, textAlign = TextAlign.Center)
        }
    }
}
