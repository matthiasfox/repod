package org.repod.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.repod.app.R
import org.repod.app.settings.VolumeControl
import org.repod.app.ui.theme.Muted

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VolumeSlider(volume: VolumeControl.State, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.volume)
    // The player applies a fine gain between Android's native media-volume steps.
    var draggedPercent by remember { mutableStateOf<Float?>(null) }
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = Muted)
            Text(stringResource(R.string.percent, volume.displayPercent), style = MaterialTheme.typography.labelLarge)
        }
        Slider(value = (draggedPercent ?: volume.precisePercent).coerceIn(0f, volume.effectiveMaximumPercent),
            onValueChange = { draggedPercent = it; onChange(it) }, onValueChangeFinished = { draggedPercent = null },
            track = { SliderDefaults.Track(sliderState = it, enabled = volume.limit > 0, drawStopIndicator = null) },
            valueRange = 0f..volume.effectiveMaximumPercent.coerceAtLeast(1f), enabled = volume.limit > 0,
            modifier = Modifier.fillMaxWidth().height(40.dp).testTag("volume-slider")
                .semantics { contentDescription = label })
    }
}
