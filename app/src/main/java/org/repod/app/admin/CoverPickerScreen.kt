package org.repod.app.admin

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.repod.app.R
import org.repod.app.library.AudioCollection
import org.repod.app.library.Covers
import org.repod.app.ui.components.CoverImage
import org.repod.app.library.Category
import org.repod.app.ui.components.CoverArt
import org.repod.app.ui.theme.Accent
import org.repod.app.ui.theme.Muted

/** Choose one of the built-in covers or return to the album's own image. */
@Composable
fun CoverPickerScreen(collection: AudioCollection, onChoose: (Int?) -> Unit) =
    CoverPickerScreen(collection.title, collection.artworkPath, collection.coverIndex, collection.usesBuiltInCover, onChoose)

/** The same choice for a category tile. */
@Composable
fun CoverPickerScreen(category: Category, onChoose: (Int?) -> Unit) =
    CoverPickerScreen(category.name, category.artworkPath, category.coverIndex, category.usesBuiltInCover, onChoose)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoverPickerScreen(title: String, artworkPath: String?, coverIndex: Int, usesBuiltInCover: Boolean, onChoose: (Int?) -> Unit) {
    Text(title, style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.cover_intro), color = Muted, style = MaterialTheme.typography.bodyMedium)
    val ownImage = artworkPath != null
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ownImage) {
            val label = stringResource(R.string.cover_own)
            Tile(selected = !usesBuiltInCover, label = label, onClick = { onChoose(null) }, tag = "cover-own") {
                CoverImage(artworkPath, coverIndex, Modifier.fillMaxSize(), showBrand = false)
            }
        }
        for (index in 0 until Covers.COUNT) {
            val label = stringResource(R.string.cover_number, index + 1)
            val selected = (usesBuiltInCover || !ownImage) && coverIndex == index
            Tile(selected = selected, label = label, onClick = { onChoose(index) }, tag = "cover-$index") {
                CoverArt(index, Modifier.fillMaxSize(), showBrand = false)
            }
        }
    }
}

@Composable
private fun Tile(selected: Boolean, label: String, onClick: () -> Unit, tag: String, content: @Composable () -> Unit) {
    Box(Modifier.size(76.dp).clip(RoundedCornerShape(14.dp))
        .border(if (selected) 4.dp else 0.dp, if (selected) Accent else Color.Transparent, RoundedCornerShape(14.dp))
        .clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label; this.selected = selected }
        .testTag(tag)) { content() }
}
