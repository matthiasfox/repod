package org.repod.app.ui

import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.util.Date
import kotlinx.coroutines.delay
import org.repod.app.R
import org.repod.app.admin.OptionsScreen
import org.repod.app.admin.SetupScreen
import org.repod.app.settings.VolumeControl
import org.repod.app.devicepolicy.DeviceStatus
import org.repod.app.playback.PreviewViewModel
import org.repod.app.ui.components.*
import org.repod.app.ui.screens.CollectionScreen
import org.repod.app.ui.screens.LibraryScreen
import org.repod.app.ui.screens.openedCategory
import org.repod.app.ui.screens.parentPath
import org.repod.app.ui.screens.PlayerScreen
import org.repod.app.ui.theme.Accent
import org.repod.app.ui.theme.Muted
import org.repod.app.spotify.Spotify
import org.repod.app.spotify.SpotifyConnection
import org.repod.app.spotify.rememberSpotifyEntries
import org.repod.app.spotify.SpotifyMiniPlayer
import org.repod.app.spotify.SpotifyPlayerScreen
import org.repod.app.spotify.SpotifyCollectionScreen

private enum class Screen { LIBRARY, COLLECTION, PLAYER, SPOTIFY_COLLECTION, SPOTIFY_PLAYER }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RePodApp(protection: DeviceStatus, adminAuthorized: Boolean, authenticating: Boolean, onAuthenticateAdmin: () -> Unit,
    onLeave: () -> Unit, onAdminDismiss: () -> Unit, onImportAuthorized: () -> Unit, onMaximumChange: (Int) -> Unit,
    onRemoveKiosk: () -> Unit, onSetupCredential: () -> Unit, onTransferActive: (Boolean) -> Unit = {},
    onSpotifyAuthorize: () -> Unit = {}, onOpenInSpotify: (String) -> Unit = {},
    preview: PreviewViewModel = viewModel()) {
    // Kiosk-only: a device without Device Owner or device credential shows setup guidance, never the player.
    if (protection.needsSetup) {
        SetupScreen(protection, onSetupCredential, Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing))
        return
    }
    val volumeControl = remember { VolumeControl.get(preview.getApplication()) }
    val volume by volumeControl.state.collectAsStateWithLifecycle()
    val state by preview.state.collectAsStateWithLifecycle()
    val collections by preview.collections.collectAsStateWithLifecycle()
    val localCollections by preview.localCollections.collectAsStateWithLifecycle()
    val categories by preview.categories.collectAsStateWithLifecycle()
    val message by preview.message.collectAsStateWithLifecycle()
    var screenName by rememberSaveable { mutableStateOf(Screen.LIBRARY.name) }
    val screen = Screen.entries.find { it.name == screenName } ?: Screen.LIBRARY
    var collectionId by rememberSaveable { mutableStateOf(state?.collectionId) }
    var spotifyUri by rememberSaveable { mutableStateOf<String?>(null) }
    // The approved Spotify item rePod last started, so the Spotify player leads back to its track list.
    var spotifyPlaying by rememberSaveable { mutableStateOf<String?>(null) }
    // The opened category in the library ("id/id"); the header's back arrow goes one level up.
    var libraryPath by rememberSaveable { mutableStateOf("") }
    val openedCategory = openedCategory(libraryPath, categories)?.let { id -> categories.find { it.id == id } }
    val context = LocalContext.current
    val collection = collections.find { it.id == collectionId } ?: state?.collection
    val current = state
    // Approved Spotify items join the library grid; only approved URIs are ever shown or played.
    val spotifyEntries = rememberSpotifyEntries(adminAuthorized)
    val spotifyApproved = spotifyEntries.map { it.uri }
    val spotifyPlayback by Spotify.playback.collectAsStateWithLifecycle()
    val spotifyConnection by Spotify.connection.collectAsStateWithLifecycle()
    val spotifyActive = spotifyApproved.isNotEmpty() && spotifyConnection is SpotifyConnection.Connected
    val spotifyNow = spotifyPlayback.takeIf { spotifyActive }
    val spotifyEntry = spotifyEntries.find { it.uri == spotifyUri }
    // Without content there is no collection or player to show; fall back to the library.
    val shown = when { screen == Screen.COLLECTION && collection == null -> Screen.LIBRARY; screen == Screen.PLAYER && current == null -> Screen.LIBRARY
        screen == Screen.SPOTIFY_PLAYER && spotifyNow == null -> Screen.LIBRARY; screen == Screen.SPOTIFY_COLLECTION && spotifyEntry == null -> Screen.LIBRARY
        else -> screen }
    val optionsAction = stringResource(R.string.open_options)
    val homeAction = stringResource(R.string.go_home)
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(message) { message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); preview.clearMessage() } }
    BackHandler { /* No system Back navigation and no exit shortcut. */ }

    // Hidden system bars keep their space, so content never sits under a cutout or a transient bar.
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout))
        .testTag("repod-shell")) {
        if (adminAuthorized) OptionsScreen(onDismiss = onAdminDismiss, onImport = onImportAuthorized, onSpotifyAuthorize = onSpotifyAuthorize,
            collections = localCollections, onGrantChange = preview::setApproved, onCoverChange = preview::setCover,
            categories = categories, onAddCategory = preview::addCategory, onRemoveCategory = preview::removeCategory, onCategoryChange = preview::setCategory, volume = volume, onMaximumChange = onMaximumChange,
            onRemoveKiosk = onRemoveKiosk, onTransferActive = onTransferActive, onLeave = onLeave, onMoveCategory = preview::moveCategory, onCategoryCoverChange = preview::setCategoryCover,
            protectionStatus = stringResource(if (protection.isLockTaskActive) R.string.protection_kiosk else R.string.protection_inactive))
        else Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                // A long press on the header (the rePod logo) asks for the device credential and then opens the options.
                Row(Modifier.fillMaxWidth().height(76.dp).padding(horizontal = 18.dp).testTag("options-handle")
                    .semantics { customActions = listOf(CustomAccessibilityAction(optionsAction) { if (!authenticating) onAuthenticateAdmin(); true }) }
                    .pointerInput(authenticating) {
                        detectTapGestures(onLongPress = {
                            if (!authenticating) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onAuthenticateAdmin() }
                        })
                    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    // The logo is always there: a tap goes straight back to the top of the library, a long press
                    // (like anywhere on the header) opens the options.
                    org.repod.app.ui.components.RePodWordmark(Modifier.padding(start = 6.dp).testTag("home")
                        .semantics { onClick(label = homeAction) { libraryPath = ""; screenName = Screen.LIBRARY.name; true } }
                        .pointerInput(authenticating) {
                            detectTapGestures(onTap = { libraryPath = ""; screenName = Screen.LIBRARY.name },
                                onLongPress = { if (!authenticating) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onAuthenticateAdmin() } })
                        })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RemoteSetupIndicator()
                        RePodBattery()
                        RePodClock()
                    }
                }
            },
            bottomBar = {
                // The mini player follows whichever source is actually playing; local playback wins otherwise.
                val spotifyFront = spotifyNow != null && (current == null || (!current.isPlaying && !spotifyNow.isPaused))
                if (spotifyFront && shown != Screen.SPOTIFY_PLAYER) SpotifyMiniPlayer(spotifyNow!!, onOpen = { screenName = Screen.SPOTIFY_PLAYER.name },
                    volume = volume, onVolumeChange = volumeControl::setPercent, modifier = Modifier.padding(bottom = 12.dp))
                else if (!spotifyFront && shown != Screen.PLAYER && current != null) MiniPlayer(current, onOpen = { screenName = Screen.PLAYER.name }, onToggle = preview::toggle,
                    volume = volume, onVolumeChange = volumeControl::setPercent, modifier = Modifier.padding(bottom = 12.dp))
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).testTag("screen-${shown.name.lowercase(java.util.Locale.ROOT)}")) {
                // Players lead back to the track list of what is playing; album screens to the open category (or the top).
                val playingEntry = spotifyEntries.find { it.uri == spotifyPlaying }
                val backModifier = Modifier.padding(horizontal = 24.dp)
                when {
                    shown == Screen.LIBRARY -> Unit
                    shown == Screen.PLAYER && current != null -> org.repod.app.ui.components.BackRow(current.collection.title, R.string.back_up,
                        onBack = { collectionId = current.collectionId; screenName = Screen.COLLECTION.name }, modifier = backModifier.testTag("player-back"))
                    shown == Screen.SPOTIFY_PLAYER && playingEntry != null -> org.repod.app.ui.components.BackRow(
                        playingEntry.item?.title ?: stringResource(R.string.back_up), R.string.back_up,
                        onBack = { spotifyUri = playingEntry.uri; screenName = Screen.SPOTIFY_COLLECTION.name }, modifier = backModifier.testTag("player-back"))
                    else -> org.repod.app.ui.components.BackRow(openedCategory?.name ?: stringResource(R.string.your_library),
                        R.string.back_to_library, onBack = { screenName = Screen.LIBRARY.name }, modifier = backModifier)
                }
                when (shown) {
                    Screen.LIBRARY -> LibraryScreen(collections, categories, onCollection = { collectionId = it; screenName = Screen.COLLECTION.name },
                        spotify = spotifyEntries, onSpotifyPlay = { uri -> spotifyUri = uri; screenName = Screen.SPOTIFY_COLLECTION.name },
                        onOpenInSpotify = onOpenInSpotify, path = libraryPath, onPathChange = { libraryPath = it })
                    Screen.COLLECTION -> if (collection != null) CollectionScreen(collection, categories.filter { it.id in collection.categories }.joinToString(" · ") { it.name }, state, onPlay = { index ->
                        if (spotifyNow?.isPaused == false) Spotify.pause()
                        preview.select(collection.id, index); screenName = Screen.PLAYER.name
                    })
                    Screen.PLAYER -> if (current != null) PlayerScreen(current, preview::toggle, preview::seek, preview::skip, preview::previous, preview::next, volume, volumeControl::setPercent)
                    Screen.SPOTIFY_COLLECTION -> if (spotifyEntry != null) SpotifyCollectionScreen(spotifyEntry,
                        categories.filter { it.id in spotifyEntry.categories }.joinToString(" · ") { it.name }, spotifyNow,
                        onPlay = { index ->
                            preview.pause()
                            spotifyPlaying = spotifyEntry.uri
                            if (index == null) Spotify.play(context, spotifyEntry.uri) else Spotify.playAt(context, spotifyEntry.uri, index)
                            screenName = Screen.SPOTIFY_PLAYER.name
                        }, onOpenInSpotify = { onOpenInSpotify(spotifyEntry.uri) })
                    Screen.SPOTIFY_PLAYER -> if (spotifyNow != null) SpotifyPlayerScreen(spotifyNow, onOpenInSpotify = { onOpenInSpotify(spotifyNow.trackUri) },
                        volume, volumeControl::setPercent)
                }
            }
        }

    }
}

/**
 * Shown while Options over Wi-Fi runs in the background. Tapping it shows the remaining time and offers to end
 * the session; ending only closes access, so it needs no credential.
 */
@Composable
private fun RemoteSetupIndicator() {
    val context = LocalContext.current
    val server = remember { org.repod.app.transfer.RemoteSetup.server(context) }
    val state by server.state.collectAsStateWithLifecycle()
    if (!state.running) return
    var open by remember { mutableStateOf(false) }
    GlyphButton(RePodIcon.WIFI, R.string.transfer_active, onClick = { open = true }, modifier = Modifier.testTag("remote-setup-indicator"), tint = Accent)
    if (open) {
        val remaining = org.repod.app.transfer.rememberRemaining(state.running)
        AlertDialog(onDismissRequest = { open = false }, title = { Text(stringResource(R.string.transfer_active)) },
            text = { Text(stringResource(R.string.transfer_running_body, remaining)) },
            confirmButton = { TextButton(onClick = { open = false; org.repod.app.transfer.RemoteSetup.stop() },
                modifier = Modifier.testTag("remote-setup-end")) { Text(stringResource(R.string.transfer_end)) } },
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.transfer_keep)) } })
    }
}

/**
 * Battery level as four LCD segments, like on an old MP3 player. While charging, the segments fill up in a loop.
 * Reads only the system's sticky battery broadcast.
 */
@Composable
private fun RePodBattery() {
    val context = LocalContext.current
    var level by remember { mutableStateOf(-1) }
    var charging by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context, intent: android.content.Intent) {
                val raw = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                level = if (raw < 0) -1 else raw * 100 / scale
                val status = intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
                charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(context, receiver, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)?.let { receiver.onReceive(context, it) }
        onDispose { context.unregisterReceiver(receiver) }
    }
    if (level < 0) return
    val segments = when { level >= 88 -> 4; level >= 63 -> 3; level >= 38 -> 2; level >= 10 -> 1; else -> 0 }
    var step by remember { mutableStateOf(segments) }
    LaunchedEffect(charging, segments) { step = segments; while (charging) { delay(600); step = if (step >= 4) segments else step + 1 } }
    val shown = if (charging) step else segments
    val label = stringResource(if (charging) R.string.battery_charging else R.string.battery_level, level)
    androidx.compose.foundation.Canvas(Modifier.padding(horizontal = 8.dp).size(width = 28.dp, height = 14.dp).testTag("battery")
        .semantics { contentDescription = label }) {
        val stroke = 1.5.dp.toPx()
        val nub = 2.5.dp.toPx()
        val body = androidx.compose.ui.geometry.Size(size.width - nub, size.height)
        drawRoundRect(Accent, size = body, cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
            style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        drawRect(Accent, topLeft = androidx.compose.ui.geometry.Offset(body.width, size.height * 0.3f),
            size = androidx.compose.ui.geometry.Size(nub, size.height * 0.4f))
        val gap = 1.5.dp.toPx()
        val inner = stroke + gap
        val segmentWidth = (body.width - 2 * inner - 3 * gap) / 4
        for (i in 0 until shown) drawRect(Accent, topLeft = androidx.compose.ui.geometry.Offset(inner + i * (segmentWidth + gap), inner),
            size = androidx.compose.ui.geometry.Size(segmentWidth, body.height - 2 * inner))
    }
}

@Composable
private fun RePodClock() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current
    var time by remember { mutableStateOf(DateFormat.getTimeFormat(context).format(Date())) }
    LaunchedEffect(context, lifecycle) {
        lifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { time = DateFormat.getTimeFormat(context).format(Date()); delay(1_000) }
        }
    }
    val label = stringResource(R.string.current_time, time)
    Text(time, color = Accent, style = org.repod.app.ui.theme.PixelClock,
        modifier = Modifier.testTag("clock").padding(end = 6.dp).semantics { contentDescription = label })
}
