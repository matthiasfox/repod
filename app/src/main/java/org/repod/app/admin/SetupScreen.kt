package org.repod.app.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.repod.app.R
import org.repod.app.devicepolicy.DeviceStatus
import org.repod.app.ui.theme.Accent
import org.repod.app.ui.theme.Muted

/** Shown instead of the player until the device is a provisioned kiosk with an Android device credential. */
@Composable
fun SetupScreen(status: DeviceStatus, onSetupCredential: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.testTag("repod-setup")) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            org.repod.app.ui.components.RePodWordmark()
            if (!status.isDeviceOwner) {
                Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.setup_body), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.setup_steps), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.setup_link), color = Accent, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.setup_warning), color = Muted, style = MaterialTheme.typography.bodyMedium)
            } else {
                Text(stringResource(R.string.credential_title), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.credential_body), style = MaterialTheme.typography.bodyLarge)
                Button(onClick = onSetupCredential, modifier = Modifier.fillMaxWidth().testTag("setup-credential")) {
                    Text(stringResource(R.string.credential_button))
                }
            }
        }
    }
}
