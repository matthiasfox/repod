package org.repod.app.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.repod.app.R
import org.repod.app.settings.VolumeControl
import org.repod.app.playback.PlaybackViewState
import org.repod.app.ui.theme.Cream
import androidx.compose.ui.graphics.Color
import org.repod.app.ui.theme.Ink
import org.repod.app.ui.theme.Accent
import org.repod.app.ui.theme.Muted
import org.repod.app.ui.theme.Panel
import org.repod.app.ui.theme.Highlight

fun formatTime(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return "%d:%02d".format(java.util.Locale.ROOT, safe / 60, safe % 60)
}

@Composable
fun GlyphButton(icon: RePodIcon, @StringRes label: Int, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = Cream) {
    val description = stringResource(label)
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(48.dp).semantics { contentDescription = description }) {
        RePodGlyph(icon, if (enabled) tint else Muted.copy(alpha = 0.4f), Modifier.size(25.dp))
    }
}

@Composable
fun PlayButton(isPlaying: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, large: Boolean = false) {
    val description = stringResource(if (isPlaying) R.string.pause else R.string.play)
    Box(
        modifier.size(if (large) 76.dp else 48.dp).clip(CircleShape)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Accent, Accent.copy(red = Accent.red * 0.82f, green = Accent.green * 0.86f, blue = Accent.blue * 0.78f))))
            .border(2.dp, Ink.copy(alpha = 0.22f), CircleShape)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        RePodGlyph(if (isPlaying) RePodIcon.PAUSE else RePodIcon.PLAY, Ink, Modifier.size(if (large) 32.dp else 24.dp))
    }
}

@Composable
fun PrimaryPlayAction(isResume: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick, modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Ink)) {
        RePodGlyph(RePodIcon.PLAY, Ink, Modifier.size(23.dp))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(if (isResume) R.string.resume else R.string.play), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun MiniPlayer(state: PlaybackViewState, onOpen: () -> Unit, onToggle: () -> Unit, volume: VolumeControl.State, onVolumeChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val openLabel = stringResource(R.string.open_player)
    Column(modifier.padding(horizontal = 16.dp, vertical = 10.dp).clip(RoundedCornerShape(22.dp)).background(Panel).testTag("mini-player")) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = openLabel, onClick = onOpen).padding(2.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CollectionCover(state.collection, Modifier.size(54.dp).clip(RoundedCornerShape(12.dp)), showBrand = false)
                Column(Modifier.weight(1f)) {
                    Text(state.track.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(state.collection.title, style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            PlayButton(state.isPlaying, onToggle)
        }
        VolumeSlider(volume, onVolumeChange, Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp))
        Box(Modifier.fillMaxWidth().height(2.dp).background(Accent.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth(state.positionSeconds.toFloat() / state.track.durationSeconds).height(2.dp).background(Accent))
        }
    }
}

/** The rePod wordmark in the retro pixel face. */
@Composable
fun RePodWordmark(modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = Accent, size: androidx.compose.ui.unit.TextUnit = 34.sp) {
    Text("rePod", color = color, style = androidx.compose.ui.text.TextStyle(fontFamily = org.repod.app.ui.theme.Pixel, fontSize = size, lineHeight = size),
        modifier = modifier)
}

/**
 * The way back, as one line above the content: an arrow and the name of the place it leads to (or the opened
 * category), optionally with a count on the right. It replaces a separate title line, so nothing is shown twice.
 */
@Composable
fun BackRow(label: String, @StringRes description: Int, onBack: () -> Unit, modifier: Modifier = Modifier, trailing: String? = null) {
    val action = stringResource(description)
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = action, onClick = onBack)
        .semantics { contentDescription = action }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RePodGlyph(RePodIcon.BACK, Accent, Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Muted) }
    }
}
