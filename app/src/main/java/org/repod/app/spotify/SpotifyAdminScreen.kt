package org.repod.app.spotify

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.security.MessageDigest
import org.repod.app.R
import org.repod.app.ui.theme.Accent
import org.repod.app.ui.theme.Muted
import org.repod.app.library.Category
import org.repod.app.admin.AssignmentList
import org.repod.app.admin.Assignable
import org.repod.app.ui.theme.Highlight
import org.repod.app.ui.theme.PixelLabel
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.draw.clip

/**
 * Administrator setup in two steps: (1) the person's own Spotify developer app (Client ID) and the one-time
 * consent in the Spotify app, collapsed to one line once connected; (2) approving playlists and albums from
 * the user's own library and sorting them into rePod categories (Spotify does not expose playlist folders).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpotifyAdminScreen(onAuthorize: () -> Unit, categories: List<Category> = emptyList()) {
    val context = LocalContext.current
    val settings = remember { SpotifySettings(context) }
    val connection by Spotify.connection.collectAsStateWithLifecycle()
    val known by Spotify.known.collectAsStateWithLifecycle()
    var clientId by remember { mutableStateOf(settings.clientId.orEmpty()) }
    var saved by remember { mutableStateOf(settings.clientId != null) }
    var invalid by remember { mutableStateOf(false) }
    var editingAlbum by remember { mutableStateOf<String?>(null) }
    var changes by remember { mutableIntStateOf(0) }
    DisposableEffect(settings) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            changes++
            editingAlbum?.let { if (it !in settings.approved) editingAlbum = null }
        }
        settings.addListener(listener)
        onDispose { settings.removeListener(listener) }
    }
    val approved = remember(changes) { settings.approved }
    val assignments = remember(changes) { settings.categories() }
    val names = remember(changes) { settings.albumNames() }
    var confirmForget by remember { mutableStateOf(false) }
    var editSetup by remember { mutableStateOf(false) }
    var help by remember { mutableStateOf(false) }
    var library by remember { mutableStateOf<List<SpotifyItem>?>(null) }
    var loading by remember { mutableStateOf(false) }
    val connected = connection is SpotifyConnection.Connected
    // The library comes from the Web API sign-in; a dropped App Remote connection (playback) does not hide it.
    val signedIn = saved && Spotify.signedIn(context)
    LaunchedEffect(Unit) { Spotify.reconnectIfNeeded(context) }
    LaunchedEffect(signedIn) {
        if (signedIn && library == null) { loading = true; Spotify.library(context) { library = it; loading = false } }
    }

    Column(Modifier.testTag("spotify-admin"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SpotifyLogo()
            Spacer(Modifier.weight(1f))
            StatusDot(connection)
        }
        Text(stringResource(R.string.spotify_intro), color = Muted, style = MaterialTheme.typography.bodyMedium)

        // Step 1: setup. Once connected and signed in it shrinks to one line.
        if (signedIn && !editSetup) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(statusText(connection)), Modifier.weight(1f).testTag("spotify-status"), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { editSetup = true }, modifier = Modifier.testTag("spotify-edit-setup")) { Text(stringResource(R.string.spotify_setup_change)) }
            }
        } else Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(clientId, onValueChange = { clientId = it.trim(); invalid = false; saved = false },
                    label = { Text(stringResource(R.string.spotify_client_id)) }, singleLine = true, isError = invalid,
                    supportingText = { if (invalid) Text(stringResource(R.string.spotify_client_id_invalid)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), modifier = Modifier.fillMaxWidth().testTag("spotify-client-id"))
                if (!saved) Button(onClick = { if (settings.setClientId(clientId)) saved = true else invalid = true },
                    modifier = Modifier.fillMaxWidth().testTag("spotify-save")) { Text(stringResource(R.string.spotify_save)) }
                if (saved) {
                    Text(stringResource(if (connected && !signedIn) R.string.spotify_reconnect else statusText(connection)),
                        modifier = Modifier.testTag("spotify-status"), style = MaterialTheme.typography.bodyMedium)
                    if (!signedIn) Button(onClick = onAuthorize, enabled = connection != SpotifyConnection.Connecting,
                        modifier = Modifier.fillMaxWidth().testTag("spotify-connect")) { Text(stringResource(R.string.spotify_connect)) }
                }
                Text(stringResource(R.string.spotify_register_title), style = MaterialTheme.typography.titleSmall)
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Detail(stringResource(R.string.spotify_redirect_uri), SpotifySettings.REDIRECT_URI)
                        Detail(stringResource(R.string.spotify_package_name), context.packageName)
                        Detail(stringResource(R.string.spotify_fingerprint), remember { signingFingerprint(context) } ?: "–")
                    }
                }
                TextButton(onClick = { help = !help }, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.spotify_setup_help) + if (help) "  ▴" else "  ▾")
                }
                if (help) Text(stringResource(R.string.spotify_register_body), color = Muted, style = MaterialTheme.typography.bodyMedium)
                if (signedIn) TextButton(onClick = { editSetup = false }) { Text(stringResource(R.string.done)) }
            }
        }

        // Step 2: one list to approve and sort; already sorted items stay folded under their category.
        if (signedIn || approved.isNotEmpty()) {
            SectionTitle(stringResource(R.string.spotify_browse))
            if (signedIn) Text(stringResource(R.string.spotify_browse_hint), color = Muted, style = MaterialTheme.typography.bodyMedium)
            when {
                signedIn && loading -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                signedIn && library == null -> Text(stringResource(R.string.spotify_browse_failed), color = Muted)
                signedIn && library.orEmpty().isEmpty() && approved.isEmpty() -> Text(stringResource(R.string.spotify_library_empty), color = Muted)
            }
            val untitled = stringResource(R.string.spotify_untitled)
            val available = (known + library.orEmpty().associateBy(SpotifyItem::uri))
            val uris = (library.orEmpty().map(SpotifyItem::uri) + approved).distinct()
            val items = uris.map { uri ->
                val item = available[uri]
                val original = item?.title?.takeIf(String::isNotBlank)
                val name = names[uri]
                Assignable(uri, name ?: original ?: untitled, item?.subtitle, uri in approved, assignments[uri].orEmpty(),
                    originalTitle = original?.takeIf { name != null && name != it })
            }
            if (items.isNotEmpty()) AssignmentList(items, categories, tag = "spotify-item", search = items.size >= 12,
                onApprove = settings::setApproved, onAssign = settings::setCategory, actions = { item ->
                    if (item.approved && SpotifySettings.isAlbumUri(item.key)) {
                        TextButton(onClick = { editingAlbum = item.key }, modifier = Modifier.testTag("spotify-album-name")) {
                            Text(stringResource(R.string.spotify_album_name))
                        }
                    }
                }) { item ->
                Text(if (item.key.startsWith("spotify:album:")) "◉" else "♪", color = Muted, style = PixelLabel, modifier = Modifier.width(16.dp))
            }
            editingAlbum?.takeIf { it in approved }?.let { uri ->
                AlbumNameDialog(uri, available[uri]?.title.orEmpty(), names[uri], onDismiss = { editingAlbum = null },
                    onSave = { settings.setAlbumName(uri, it) })
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.spotify_privacy), color = Muted, style = MaterialTheme.typography.labelSmall)
        if (saved || approved.isNotEmpty()) OutlinedButton(onClick = { confirmForget = true }, modifier = Modifier.fillMaxWidth().testTag("spotify-forget")) {
            Text(stringResource(R.string.spotify_forget))
        }
    }
    if (confirmForget) AlertDialog(onDismissRequest = { confirmForget = false },
        title = { Text(stringResource(R.string.spotify_forget)) }, text = { Text(stringResource(R.string.spotify_forget_body)) },
        confirmButton = { TextButton(onClick = {
            confirmForget = false; Spotify.forget(context)
            clientId = ""; saved = false; editingAlbum = null; library = null; editSetup = false
        }, modifier = Modifier.testTag("spotify-forget-confirm")) { Text(stringResource(R.string.spotify_forget_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmForget = false }) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun AlbumNameDialog(uri: String, original: String, name: String?, onDismiss: () -> Unit, onSave: (String) -> Boolean) {
    var draft by remember(uri) { mutableStateOf(name ?: original) }
    var failed by remember(uri) { mutableStateOf(false) }
    fun save(value: String) {
        val trimmed = value.trim()
        if (onSave(trimmed.takeUnless { it == original.trim() }.orEmpty())) onDismiss() else failed = true
    }

    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.spotify_album_name)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (original.isNotBlank()) Text(stringResource(R.string.spotify_original_name, original), color = Muted)
            OutlinedTextField(draft, onValueChange = { draft = it; failed = false }, singleLine = true,
                label = { Text(stringResource(R.string.spotify_album_name)) }, isError = failed,
                supportingText = { if (failed) Text(stringResource(R.string.spotify_album_name_failed)) },
                modifier = Modifier.fillMaxWidth().testTag("spotify-album-name-field"))
            if (name != null) TextButton(onClick = { save("") }, modifier = Modifier.testTag("spotify-album-name-reset")) {
                Text(stringResource(R.string.spotify_album_name_reset))
            }
        }
    }, confirmButton = {
        TextButton(onClick = { save(draft) }, modifier = Modifier.testTag("spotify-album-name-save")) { Text(stringResource(R.string.spotify_save)) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
private fun SectionTitle(text: String) {
    Text(text.uppercase(), color = Accent, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun StatusDot(connection: SpotifyConnection) {
    val color = when (connection) {
        is SpotifyConnection.Connected -> Accent
        SpotifyConnection.Connecting -> Highlight
        else -> Muted
    }
    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
}

@Composable
private fun Detail(label: String, value: String) {
    Column {
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun statusText(connection: SpotifyConnection) = when (connection) {
    SpotifyConnection.Off -> R.string.spotify_status_off
    SpotifyConnection.Connecting -> R.string.spotify_connecting
    SpotifyConnection.Connected -> R.string.spotify_status_connected
    is SpotifyConnection.Failed -> when (connection.reason) {
        SpotifyConnection.Reason.NOT_INSTALLED -> R.string.spotify_not_installed
        SpotifyConnection.Reason.NOT_LOGGED_IN -> R.string.spotify_not_logged_in
        SpotifyConnection.Reason.NOT_AUTHORIZED -> R.string.spotify_not_authorized
        SpotifyConnection.Reason.OFFLINE -> R.string.spotify_offline
        SpotifyConnection.Reason.OUTDATED -> R.string.spotify_outdated
        SpotifyConnection.Reason.OTHER -> R.string.spotify_failed
    }
}

/** SHA-1 of rePod's signing certificate, which Spotify's dashboard asks for. */
@Suppress("DEPRECATION")
internal fun signingFingerprint(context: Context): String? = runCatching {
    val packages = context.packageManager
    val certificate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
        packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo?.apkContentsSigners?.firstOrNull()
    else packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
    MessageDigest.getInstance("SHA-1").digest(checkNotNull(certificate).toByteArray()).joinToString(":") { "%02X".format(it) }
}.getOrNull()
