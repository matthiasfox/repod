package org.repod.app.spotify

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import org.repod.app.R
import org.repod.app.settings.VolumeControl
import org.repod.app.ui.components.GlyphButton
import org.repod.app.ui.components.PlayButton
import org.repod.app.ui.components.RePodIcon
import org.repod.app.ui.components.VolumeSlider
import org.repod.app.ui.components.formatTime
import org.repod.app.ui.theme.Accent
import org.repod.app.ui.theme.Muted
import org.repod.app.ui.theme.Panel

/** Spotify's design rules: artwork unaltered, no overlays, small corner radius. */
private val ArtworkShape = RoundedCornerShape(4.dp)

@Composable
fun SpotifyLogo(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.spotify_logo_white), contentDescription = "Spotify", modifier = modifier.height(24.dp))
}

@Composable
fun SpotifyArtwork(ref: String?, modifier: Modifier = Modifier) {
    var bitmap by remember(ref) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(ref) { ref?.let { Spotify.image(it) { image -> bitmap = image } } }
    Box(modifier.clip(ArtworkShape).background(Panel)) {
        bitmap?.let { Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
    }
}

/** The "link back" Spotify requires next to its content. In the kiosk it leaves rePod via the device credential. */
@Composable
fun OpenInSpotify(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick = onOpen, modifier = modifier.testTag("open-spotify"), contentPadding = PaddingValues(horizontal = 0.dp)) {
        Text(stringResource(R.string.spotify_open), style = MaterialTheme.typography.labelLarge, color = Accent)
    }
}

/** An approved Spotify item as a library entry. Names and artwork live only in memory. */
data class SpotifyEntry(val uri: String, val item: SpotifyItem?, val categories: Set<String>)

/** Approved Spotify items for the shared library; re-read whenever [refreshKey] changes (e.g. after the options close). */
@Composable
fun rememberSpotifyEntries(refreshKey: Any?): List<SpotifyEntry> {
    val context = LocalContext.current
    val known by Spotify.known.collectAsStateWithLifecycle()
    val settings = remember { SpotifySettings(context) }
    // Approvals can also change from Options over Wi-Fi while the library is on screen.
    var changes by remember { mutableIntStateOf(0) }
    DisposableEffect(settings) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> changes++ }
        settings.addListener(listener)
        onDispose { settings.removeListener(listener) }
    }
    val approved = remember(known, refreshKey, changes) { settings.approved }
    val assignments = remember(known, refreshKey, changes) { settings.categories() }
    // Quietly reconnects whenever rePod comes back to the front: Spotify drops idle App Remote connections.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(approved.isNotEmpty(), lifecycle) {
        if (approved.isNotEmpty()) lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { Spotify.reconnectIfNeeded(context) }
    }
    return approved.map { SpotifyEntry(it, known[it], assignments[it].orEmpty()) }
}

/** The small Spotify icon: attribution and the required link back, kept off the artwork. */
@Composable
fun SpotifyIconLink(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.spotify_open_label)
    Box(modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClick = onOpen)
        .semantics { contentDescription = label }.testTag("open-spotify"), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.spotify_icon_white), contentDescription = null, modifier = Modifier.size(20.dp))
    }
}

/** A Spotify playlist or album in the library grid, next to local albums. */
@Composable
fun SpotifyCard(entry: SpotifyEntry, label: String, enabled: Boolean, onPlay: () -> Unit, onOpenInSpotify: () -> Unit) {
    val title = entry.item?.title ?: stringResource(R.string.spotify_untitled)
    val description = stringResource(R.string.open_collection, title)
    Column(Modifier.fillMaxWidth().testTag("spotify-card")) {
        Box(Modifier.clickable(role = Role.Button, enabled = enabled, onClick = onPlay).semantics { contentDescription = description }) {
            SpotifyArtwork(entry.item?.imageRef, Modifier.fillMaxWidth().aspectRatio(1f))
        }
        Spacer(Modifier.height(12.dp))
        if (label.isNotEmpty()) {
            Text(label.uppercase(java.util.Locale.getDefault()), style = MaterialTheme.typography.labelSmall, color = org.repod.app.ui.theme.Highlight,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
        }
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).clickable(enabled = enabled, onClick = onPlay)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                entry.item?.subtitle?.let { Spacer(Modifier.height(3.dp)); Text(it, style = MaterialTheme.typography.bodyMedium, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            SpotifyIconLink(onOpenInSpotify, Modifier.offset(x = 10.dp, y = (-8).dp))
        }
    }
}

/** A short problem line for the library, or null while Spotify is fine or still connecting. */
@Composable
fun spotifyProblem(): Int? {
    val connection by Spotify.connection.collectAsStateWithLifecycle()
    return connectionHint(connection).takeIf { connection !is SpotifyConnection.Connecting && connection != SpotifyConnection.Off }
}

@Composable
fun spotifyReady(): Boolean = Spotify.connection.collectAsStateWithLifecycle().value is SpotifyConnection.Connected

private fun connectionHint(connection: SpotifyConnection): Int? = when (connection) {
    SpotifyConnection.Off, SpotifyConnection.Connecting -> R.string.spotify_connecting
    SpotifyConnection.Connected -> null
    is SpotifyConnection.Failed -> when (connection.reason) {
        SpotifyConnection.Reason.NOT_INSTALLED -> R.string.spotify_not_installed
        SpotifyConnection.Reason.NOT_LOGGED_IN -> R.string.spotify_not_logged_in
        SpotifyConnection.Reason.NOT_AUTHORIZED -> R.string.spotify_not_authorized
        SpotifyConnection.Reason.OFFLINE -> R.string.spotify_offline
        SpotifyConnection.Reason.OUTDATED -> R.string.spotify_outdated
        SpotifyConnection.Reason.OTHER -> R.string.spotify_failed
    }
}

@Composable
fun SpotifyPlayerScreen(playback: SpotifyPlayback, onOpenInSpotify: () -> Unit, volume: VolumeControl.State, onVolumeChange: (Float) -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SpotifyArtwork(playback.imageRef, Modifier.fillMaxWidth(0.86f).aspectRatio(1f))
        Text(playback.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        playback.artist?.let { Text(it, color = Muted, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            GlyphButton(RePodIcon.PREVIOUS, R.string.previous_track, onClick = Spotify::previous, enabled = playback.canSkipPrevious)
            PlayButton(!playback.isPaused, onClick = { if (playback.isPaused) Spotify.resume() else Spotify.pause() }, large = true)
            GlyphButton(RePodIcon.NEXT, R.string.next_track, onClick = Spotify::next, enabled = playback.canSkipNext)
        }
        var now by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
        LaunchedEffect(playback) { while (!playback.isPaused) { now = android.os.SystemClock.elapsedRealtime(); kotlinx.coroutines.delay(500) } }
        Text("${formatTime((playback.positionAt(now) / 1000).toInt())} / ${formatTime((playback.durationMs / 1000).toInt())}", color = Muted,
            style = org.repod.app.ui.theme.PixelLabel)
        VolumeSlider(volume, onVolumeChange, Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            SpotifyLogo()
            OpenInSpotify(onOpenInSpotify)
        }
    }
}

@Composable
fun SpotifyMiniPlayer(playback: SpotifyPlayback, onOpen: () -> Unit, volume: VolumeControl.State, onVolumeChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val openLabel = stringResource(R.string.open_player)
    Column(modifier.padding(horizontal = 16.dp, vertical = 10.dp).clip(RoundedCornerShape(22.dp)).background(Panel).testTag("spotify-mini-player")) {
        Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = openLabel, onClick = onOpen),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SpotifyArtwork(playback.imageRef, Modifier.size(54.dp))
                Column(Modifier.weight(1f)) {
                    Text(playback.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Image(painterResource(R.drawable.spotify_icon_white), contentDescription = stringResource(R.string.spotify), modifier = Modifier.size(14.dp))
                        Text(playback.artist ?: stringResource(R.string.spotify), style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            PlayButton(!playback.isPaused, onClick = { if (playback.isPaused) Spotify.resume() else Spotify.pause() })
        }
        VolumeSlider(volume, onVolumeChange, Modifier.padding(horizontal = 16.dp).padding(bottom = 6.dp))
    }
}
