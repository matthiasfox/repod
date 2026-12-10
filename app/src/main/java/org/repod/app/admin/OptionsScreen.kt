package org.repod.app.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.repod.app.R
import org.repod.app.spotify.SpotifyAdminScreen
import org.repod.app.library.AudioCollection
import org.repod.app.library.Category
import org.repod.app.settings.VolumeControl
import org.repod.app.transfer.TransferScreen
import org.repod.app.update.UpdateScreen
import org.repod.app.ui.theme.Muted
import org.repod.app.ui.components.CollectionCover
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.repod.app.spotify.Spotify
import org.repod.app.spotify.SpotifyConnection
import org.repod.app.spotify.SpotifySettings
import org.repod.app.ui.theme.Accent
import org.repod.app.ui.theme.PixelValue

/** Exists only for the lifetime of a successfully authenticated administration session. */
private enum class Page { MAIN, LIBRARY, COVER, CATEGORIES, CATEGORY_COVER, SPOTIFY, TRANSFER, UPDATE }

/** A titled group of option rows on one rounded panel. */
@Composable
private fun OptionGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title.uppercase(), color = Accent, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 6.dp))
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) { Column(content = content) }
    }
}

/** One navigable option: title, a one-line summary of its current state, and a chevron. */
@Composable
private fun OptionRow(title: String, summary: String, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 14.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(summary, color = Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("›", color = Muted, style = MaterialTheme.typography.headlineMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OptionsScreen(onDismiss: () -> Unit, onImport: () -> Unit, collections: List<AudioCollection>,
    onGrantChange: (String, Boolean) -> Unit, onCoverChange: (String, Int?) -> Unit, categories: List<Category>, onAddCategory: (String, String?) -> Boolean, onMoveCategory: (String, String?) -> Boolean,
    onRemoveCategory: (String) -> Unit, onCategoryChange: (String, String, Boolean) -> Unit, volume: VolumeControl.State, onMaximumChange: (Int) -> Unit, onRemoveKiosk: () -> Unit, onTransferActive: (Boolean) -> Unit, protectionStatus: String, onLeave: () -> Unit, onSpotifyAuthorize: () -> Unit = {}, onCategoryCoverChange: (String, Int?) -> Unit = { _, _ -> }) {
    var confirmRemoval by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(Page.MAIN) }
    var coverFor by remember { mutableStateOf<String?>(null) }
    val sub = page != Page.MAIN
    val maxLabel = stringResource(R.string.maximum_volume)
    Surface(Modifier.fillMaxSize().testTag("repod-options")) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(when (page) {
                    Page.LIBRARY -> R.string.manage_library; Page.COVER, Page.CATEGORY_COVER -> R.string.cover_title; Page.CATEGORIES -> R.string.categories; Page.SPOTIFY -> R.string.spotify
                    Page.TRANSFER -> R.string.transfer_title; Page.UPDATE -> R.string.update_title; Page.MAIN -> R.string.options }), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { page = when (page) { Page.MAIN -> { onDismiss(); Page.MAIN }; Page.COVER -> Page.LIBRARY; Page.CATEGORY_COVER -> Page.CATEGORIES; else -> Page.MAIN } }) {
                    Text(stringResource(if (sub) R.string.back_to_options else R.string.done))
                }
            }
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(if (page == Page.MAIN) 22.dp else 24.dp)) {
                when (page) {
                    Page.TRANSFER -> TransferScreen(onClose = { page = Page.MAIN }, onActiveChanged = onTransferActive)
                    Page.UPDATE -> UpdateScreen(onBusyChanged = onTransferActive)
                    Page.COVER -> collections.find { it.id == coverFor }?.let { collection ->
                        CoverPickerScreen(collection) { onCoverChange(collection.id, it) }
                    } ?: LaunchedEffect(Unit) { page = Page.LIBRARY }
                    Page.CATEGORIES -> CategoriesScreen(categories, collections, onAddCategory, onRemoveCategory, onMoveCategory,
                        onCover = { coverFor = it; page = Page.CATEGORY_COVER })
                    Page.CATEGORY_COVER -> categories.find { it.id == coverFor }?.let { category ->
                        CoverPickerScreen(category) { onCategoryCoverChange(category.id, it) }
                    } ?: LaunchedEffect(Unit) { page = Page.CATEGORIES }
                    Page.LIBRARY -> {
                        Button(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.import_audio)) }
                        if (collections.isEmpty()) Text(stringResource(R.string.library_empty_body), color = Muted)
                        else AssignmentList(collections.map { Assignable(it.id, it.title, it.subtitle.takeIf(String::isNotBlank), it.approved, it.categories) },
                            categories, tag = "library-item", search = collections.size >= 12, onApprove = onGrantChange, onAssign = onCategoryChange) { item ->
                            collections.find { it.id == item.key }?.let { collection ->
                                val coverLabel = stringResource(R.string.cover_change, collection.title)
                                CollectionCover(collection, Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))
                                    .clickable(role = Role.Button) { coverFor = collection.id; page = Page.COVER }
                                    .semantics { contentDescription = coverLabel }, showBrand = false)
                            }
                        }
                        if (collections.isNotEmpty() && categories.isEmpty()) Text(stringResource(R.string.categories_none_yet), color = Muted, style = MaterialTheme.typography.labelSmall)
                    }
                    Page.SPOTIFY -> SpotifyAdminScreen(onSpotifyAuthorize, categories)
                    Page.MAIN -> {
                        val context = LocalContext.current
                        val spotifyConnection by Spotify.connection.collectAsStateWithLifecycle()
                        val spotifySettings = remember { SpotifySettings(context) }
                        val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty() }
                        OptionGroup(stringResource(R.string.options_group_music)) {
                            OptionRow(stringResource(R.string.transfer_entry), stringResource(R.string.options_transfer_summary), "transfer-entry") { page = Page.TRANSFER }
                            OptionRow(stringResource(R.string.manage_library),
                                if (collections.isEmpty()) stringResource(R.string.options_library_empty)
                                else stringResource(R.string.options_library_summary, collections.size, collections.count { it.approved }), "library-entry") { page = Page.LIBRARY }
                            OptionRow(stringResource(R.string.categories),
                                if (categories.isEmpty()) stringResource(R.string.options_categories_empty)
                                else stringResource(R.string.options_categories_summary, categories.size), "categories-entry") { page = Page.CATEGORIES }
                        }
                        OptionGroup(stringResource(R.string.spotify)) {
                            OptionRow(stringResource(R.string.spotify), when {
                                spotifySettings.clientId == null -> stringResource(R.string.options_spotify_off)
                                spotifyConnection is SpotifyConnection.Connected || Spotify.signedIn(context) -> stringResource(R.string.options_spotify_connected, spotifySettings.approved.size)
                                else -> stringResource(R.string.options_spotify_disconnected)
                            }, "spotify-entry") { page = Page.SPOTIFY }
                        }
                        OptionGroup(stringResource(R.string.options_group_device)) {
                            Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(maxLabel, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                    Text(stringResource(R.string.percent, volume.maximumPercent), color = Accent, style = PixelValue)
                                }
                                Slider(value = volume.maximumPercent.toFloat(), onValueChange = { onMaximumChange(it.roundToInt()) },
                                    valueRange = 0f..100f, track = { SliderDefaults.Track(sliderState = it, drawStopIndicator = null) }, modifier = Modifier.fillMaxWidth().testTag("maximum-volume-slider")
                                        .semantics { contentDescription = maxLabel })
                                Text(stringResource(R.string.maximum_volume_description), color = Muted, style = MaterialTheme.typography.labelSmall)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                            OptionRow(stringResource(R.string.update_entry), stringResource(R.string.options_update_summary, version), "update-entry") { page = Page.UPDATE }
                        }
                        OptionGroup(stringResource(R.string.options_group_kiosk)) {
                            OptionRow(stringResource(R.string.leave), stringResource(R.string.options_leave_summary), "leave") { onLeave() }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                            Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(if (protectionStatus == stringResource(R.string.protection_kiosk)) Accent else Muted))
                                Text(protectionStatus, style = MaterialTheme.typography.bodyMedium)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                            TextButton(onClick = { confirmRemoval = true }, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp).testTag("remove-kiosk")) {
                                Text(stringResource(R.string.remove_kiosk), color = MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmRemoval) AlertDialog(onDismissRequest = { confirmRemoval = false },
        title = { Text(stringResource(R.string.remove_kiosk)) },
        text = { Text(stringResource(R.string.remove_kiosk_body)) },
        confirmButton = { TextButton(onClick = { confirmRemoval = false; onRemoveKiosk() }, modifier = Modifier.testTag("remove-kiosk-confirm")) {
            Text(stringResource(R.string.remove_kiosk_confirm)) } },
        dismissButton = { TextButton(onClick = { confirmRemoval = false }) { Text(stringResource(R.string.cancel)) } })
}
