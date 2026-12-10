package org.repod.app.admin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import org.repod.app.R
import org.repod.app.library.AudioCollection
import org.repod.app.library.Category
import org.repod.app.library.CategorySort
import org.repod.app.library.LibraryStore
import org.repod.app.library.flattened
import org.repod.app.library.label
import org.repod.app.library.subtree
import org.repod.app.spotify.SpotifySettings
import org.repod.app.ui.theme.Highlight
import org.repod.app.ui.theme.Muted
import org.repod.app.ui.components.CategoryCover
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip

/** Create, nest, move and delete the library's categories. The library shows its category bar only once one exists. */
@Composable
fun CategoriesScreen(categories: List<Category>, collections: List<AudioCollection>, onAdd: (String, String?) -> Boolean,
    onRemove: (String) -> Unit, onMove: (String, String?) -> Boolean, onCover: (String) -> Unit = {}) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var parent by remember { mutableStateOf<String?>(null) }
    var duplicate by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<Category?>(null) }
    var moving by remember { mutableStateOf<Category?>(null) }
    var sorting by remember { mutableStateOf<Category?>(null) }
    var pendingRemoval by remember { mutableStateOf<Category?>(null) }
    val spotify = remember(categories) { SpotifySettings(context).categories() }
    val target = parent?.takeIf { id -> categories.any { it.id == id } }
    val submit = { if (name.isNotBlank()) { if (onAdd(name, target)) { name = ""; duplicate = false } else duplicate = true } }

    Text(stringResource(R.string.categories_intro), color = Muted, style = MaterialTheme.typography.bodyLarge)
    if (target != null) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.category_inside, categories.label(target)), color = Highlight, modifier = Modifier.weight(1f).testTag("category-parent"))
        TextButton(onClick = { parent = null }) { Text(stringResource(R.string.cancel)) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(value = name, onValueChange = { name = it.take(LibraryStore.MAX_CATEGORY_NAME); duplicate = false },
            label = { Text(stringResource(if (target == null) R.string.category_name else R.string.category_sub_name)) }, singleLine = true, isError = duplicate,
            supportingText = if (duplicate) { { Text(stringResource(R.string.category_exists)) } } else null,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.weight(1f).testTag("category-name"))
        Button(onClick = submit, enabled = name.isNotBlank(), modifier = Modifier.testTag("category-add")) { Text(stringResource(R.string.category_add)) }
    }
    if (categories.isEmpty()) Text(stringResource(R.string.categories_empty), color = Muted)
    Column {
        categories.flattened().forEach { (category, depth) ->
            val below = categories.subtree(category.id)
            val count = collections.count { it.categories.any(below::contains) } + spotify.values.count { it.any(below::contains) }
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { actionsFor = category }
                .padding(start = (depth * 20).dp, top = 10.dp, bottom = 10.dp).testTag("category-row"), verticalAlignment = Alignment.CenterVertically) {
                if (depth > 0) Text("└ ", color = Muted)
                CategoryCover(category, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(category.name, style = MaterialTheme.typography.titleMedium)
                    val usage = pluralStringResource(R.plurals.category_usage, count, count)
                    Text(if (category.sort == CategorySort.NAME) usage else usage + " · " + stringResource(sortLabel(category.sort)),
                        color = Muted, style = MaterialTheme.typography.labelSmall)
                }
                Text("⋯", color = Muted, style = MaterialTheme.typography.titleLarge)
            }
        }
    }

    actionsFor?.let { category ->
        AlertDialog(onDismissRequest = { actionsFor = null }, title = { Text(category.name) },
            text = {
                Column {
                    TextButton(onClick = { parent = category.id; actionsFor = null }, modifier = Modifier.testTag("category-add-sub")) {
                        Text(stringResource(R.string.category_add_sub), Modifier.fillMaxWidth()) }
                    TextButton(onClick = { onCover(category.id); actionsFor = null }, modifier = Modifier.testTag("category-cover")) {
                        Text(stringResource(R.string.category_cover), Modifier.fillMaxWidth()) }
                    TextButton(onClick = { sorting = category; actionsFor = null }, modifier = Modifier.testTag("category-sort")) {
                        Text(stringResource(R.string.category_sort), Modifier.fillMaxWidth()) }
                    TextButton(onClick = { moving = category; actionsFor = null }, modifier = Modifier.testTag("category-move")) {
                        Text(stringResource(R.string.category_move), Modifier.fillMaxWidth()) }
                    TextButton(onClick = { pendingRemoval = category; actionsFor = null }, modifier = Modifier.testTag("category-delete")) {
                        Text(stringResource(R.string.category_delete), Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { actionsFor = null }) { Text(stringResource(R.string.cancel)) } })
    }
    moving?.let { category ->
        val excluded = categories.subtree(category.id)
        AlertDialog(onDismissRequest = { moving = null }, title = { Text(stringResource(R.string.category_move_title, category.name)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val choose = { id: String? -> if (onMove(category.id, id)) moving = null }
                    TextButton(onClick = { choose(null) }, enabled = category.parentId != null) { Text(stringResource(R.string.category_top_level), Modifier.fillMaxWidth()) }
                    categories.flattened().filter { it.first.id !in excluded }.forEach { (option, depth) ->
                        TextButton(onClick = { choose(option.id) }, enabled = option.id != category.parentId,
                            modifier = Modifier.padding(start = (depth * 20).dp).testTag("category-move-target")) { Text(option.name, Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { moving = null }) { Text(stringResource(R.string.cancel)) } })
    }
    sorting?.let { category ->
        // The order of the albums inside this category; the library and Options over Wi-Fi follow it.
        AlertDialog(onDismissRequest = { sorting = null }, title = { Text(stringResource(R.string.category_sort_title, category.name)) },
            text = {
                Column {
                    CategorySort.entries.forEach { option ->
                        Row(Modifier.fillMaxWidth().clickable(role = Role.RadioButton) {
                            LibraryStore(context).setCategorySort(category.id, option); sorting = null
                        }.padding(vertical = 10.dp).testTag("category-sort-option"), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = category.sort == option, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(sortLabel(option)))
                        }
                    }
                    Text(stringResource(R.string.category_sort_hint), color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            },
            confirmButton = { TextButton(onClick = { sorting = null }) { Text(stringResource(R.string.cancel)) } })
    }
    pendingRemoval?.let { category ->
        AlertDialog(onDismissRequest = { pendingRemoval = null },
            title = { Text(stringResource(R.string.category_delete_title, category.name)) },
            text = { Text(stringResource(R.string.category_delete_body)) },
            confirmButton = { TextButton(onClick = { onRemove(category.id); pendingRemoval = null }) { Text(stringResource(R.string.category_delete)) } },
            dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

private fun sortLabel(sort: CategorySort) = when (sort) {
    CategorySort.NAME -> R.string.category_sort_name
    CategorySort.DATE_OLDEST -> R.string.category_sort_oldest
    CategorySort.DATE_NEWEST -> R.string.category_sort_newest
}
