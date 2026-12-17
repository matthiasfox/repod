package org.repod.app.admin

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.repod.app.R
import org.repod.app.library.Category
import org.repod.app.library.NaturalOrder
import org.repod.app.library.childrenOf
import org.repod.app.library.flattened
import org.repod.app.library.label
import org.repod.app.library.subtree
import org.repod.app.library.deepest
import org.repod.app.library.ancestorsOf
import org.repod.app.ui.theme.Accent
import org.repod.app.ui.theme.Highlight
import org.repod.app.ui.theme.Muted
import org.repod.app.ui.theme.PixelLabel

/** One album or Spotify item that can be approved and sorted into categories. */
data class Assignable(val key: String, val title: String, val subtitle: String?, val approved: Boolean, val categories: Set<String>,
    val originalTitle: String? = null)

/**
 * One list for approving and sorting: items that still need work stay open at the top, everything already sorted
 * sits folded away under its (nested) category. Each item appears once per category, never in a second "approved" list.
 */
@Composable
fun AssignmentList(items: List<Assignable>, categories: List<Category>, tag: String, search: Boolean,
    onApprove: (String, Boolean) -> Unit, onAssign: (String, String, Boolean) -> Unit,
    actions: @Composable (Assignable) -> Unit = {},
    leading: @Composable (Assignable) -> Unit) {
    var query by remember { mutableStateOf("") }
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    var picking by remember { mutableStateOf<String?>(null) }
    val known = remember(categories) { categories.mapTo(HashSet()) { it.id } }
    val sorted = remember(items, known) {
        items.map { it.copy(categories = it.categories.filterTo(HashSet()) { id -> id in known }) }.sortedWith(compareBy(NaturalOrder) { it.title })
    }
    val row: @Composable (Assignable, Int) -> Unit = { item, depth ->
        AssignRow(item, categories, tag, depth, leading, actions, onApprove = { allow ->
            onApprove(item.key, allow)
            // Approving something unsorted goes straight on to choosing its category.
            if (allow && categories.isNotEmpty() && item.categories.isEmpty()) picking = item.key
        }, onPick = { picking = item.key })
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (search) OutlinedTextField(query, onValueChange = { query = it }, label = { Text(stringResource(R.string.spotify_search)) }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("assign-search"))
        if (query.isNotBlank()) {
            val searchText = query.trim()
            sorted.filter { it.title.contains(searchText, ignoreCase = true) || it.subtitle?.contains(searchText, ignoreCase = true) == true ||
                it.originalTitle?.contains(searchText, ignoreCase = true) == true }
                .forEach { row(it, 0) }
        } else {
            val unsorted = sorted.filter { it.approved && it.categories.isEmpty() }
            val off = sorted.filter { !it.approved }
            Section("unsorted", stringResource(if (categories.isEmpty()) R.string.assign_approved else R.string.assign_unsorted), unsorted.size, true, 0, expanded) {
                unsorted.forEach { row(it, 0) }
            }
            categories.childrenOf(null).forEach { CategorySection(it, 0, categories, sorted, expanded, row) }
            Section("off", stringResource(R.string.assign_not_approved), off.size, true, 0, expanded) { off.forEach { row(it, 0) } }
        }
    }

    picking?.let { key ->
        val item = sorted.find { it.key == key } ?: return@let
        AlertDialog(onDismissRequest = { picking = null }, title = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    // A sub-category includes its parents: choosing Audiobooks › Detectives ticks Audiobooks too,
                    // and clearing a category also clears everything below it.
                    val implied = item.categories.flatMapTo(HashSet()) { categories.ancestorsOf(it) }
                    categories.flattened().forEach { (category, depth) ->
                        val on = category.id in item.categories || category.id in implied
                        Row(Modifier.fillMaxWidth().clickable(role = Role.Checkbox) {
                            if (on) (categories.subtree(category.id).filter { it in item.categories }).forEach { onAssign(key, it, false) }
                            else (categories.ancestorsOf(category.id).reversed() + category.id).forEach { onAssign(key, it, true) }
                        }
                            .padding(start = (depth * 20).dp).testTag("category-option"), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = on, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Text(category.name)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = null }, modifier = Modifier.testTag("category-picker-done")) { Text(stringResource(R.string.done)) } })
    }
}

@Composable
private fun CategorySection(category: Category, depth: Int, categories: List<Category>, items: List<Assignable>,
    expanded: SnapshotStateMap<String, Boolean>, row: @Composable (Assignable, Int) -> Unit) {
    val below = categories.subtree(category.id)
    val count = items.count { it.approved && it.categories.any(below::contains) }
    Section(category.id, category.name, count, false, depth, expanded) {
        items.filter { it.approved && category.id in categories.deepest(it.categories) }.forEach { row(it, depth + 1) }
        categories.childrenOf(category.id).forEach { CategorySection(it, depth + 1, categories, items, expanded, row) }
    }
}

/** A foldable group; empty groups are left out entirely. */
@Composable
private fun Section(key: String, title: String, count: Int, openByDefault: Boolean, depth: Int,
    expanded: SnapshotStateMap<String, Boolean>, content: @Composable () -> Unit) {
    if (count == 0) return
    val open = expanded[key] ?: openByDefault
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded[key] = !open }
        .padding(start = (depth * 16).dp, top = 12.dp, bottom = 6.dp).testTag("assign-section"), verticalAlignment = Alignment.CenterVertically) {
        Text(if (open) "▾" else "▸", color = Accent, style = PixelLabel, modifier = Modifier.width(20.dp))
        Text(title, style = if (depth == 0) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f).scrollingText(), maxLines = 1)
        Text(count.toString(), color = Muted, style = PixelLabel)
    }
    if (open) content()
}

@Composable
private fun AssignRow(item: Assignable, categories: List<Category>, tag: String, depth: Int, leading: @Composable (Assignable) -> Unit,
    actions: @Composable (Assignable) -> Unit, onApprove: (Boolean) -> Unit, onPick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = (depth * 16).dp, top = 4.dp, bottom = 4.dp).testTag(tag)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            leading(item)
            Column(Modifier.weight(1f)) {
                Text(item.title, maxLines = 1, modifier = Modifier.scrollingText())
                item.originalTitle?.let { Text(stringResource(R.string.spotify_original_name, it), color = Muted,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.scrollingText()) }
                item.subtitle?.let { Text(it, color = Muted, style = MaterialTheme.typography.labelSmall, maxLines = 1, modifier = Modifier.scrollingText()) }
            }
            Switch(checked = item.approved, onCheckedChange = onApprove)
        }
        if (item.approved && categories.isNotEmpty()) {
            val names = categories.deepest(item.categories).map { categories.label(it) }.sortedWith(NaturalOrder)
            Text(if (names.isEmpty()) stringResource(R.string.assign_add_category) else names.joinToString(" · "),
                color = if (names.isEmpty()) Accent else Highlight, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clickable(role = Role.Button, onClick = onPick).padding(vertical = 6.dp).testTag("$tag-categories"))
        }
        actions(item)
    }
}

/**
 * Long titles (e.g. "… (Hörspiel)" vs "… (Soundtrack)") scroll instead of being cut, so similar entries can be told
 * apart while approving and sorting. Only text that does not fit moves.
 */
internal fun Modifier.scrollingText(): Modifier =
    basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1_500, repeatDelayMillis = 2_000)
