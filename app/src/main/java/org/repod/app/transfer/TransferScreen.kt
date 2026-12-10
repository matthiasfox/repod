package org.repod.app.transfer

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import org.repod.app.R
import org.repod.app.ui.theme.Accent
import org.repod.app.ui.theme.Muted
import org.repod.app.ui.theme.PixelLabel

/**
 * Opened from the authenticated options: starts [RemoteSetup] (if it is not already running) and shows how to
 * reach it. Leaving this screen does not end the session; it keeps running in the background until 15 minutes
 * pass without browser activity, or "End" here, in the header or in the browser.
 */
@Composable
fun TransferScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val server = remember { RemoteSetup.server(context) }
    val state by server.state.collectAsStateWithLifecycle()
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) { if (!state.running) RemoteSetup.start(context) }
    val remaining = rememberRemaining(state.running)
    Column(Modifier.fillMaxWidth().testTag("transfer-screen"), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        val url = state.url
        if (!state.running || url == null) {
            Text(stringResource(R.string.transfer_no_wifi), style = MaterialTheme.typography.bodyLarge)
            Button(onClick = { attempt++ }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.transfer_retry)) }
            return@Column
        }
        Text(stringResource(R.string.transfer_step_browser), style = MaterialTheme.typography.bodyLarge)
        Text(state.nameUrl ?: url, color = Accent, fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("transfer-url"))
        if (state.nameUrl != null) Text(stringResource(R.string.transfer_fallback, url), color = Muted, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("transfer-ip"))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(R.string.transfer_code_label), style = MaterialTheme.typography.titleMedium)
            Text(state.code.chunked(3).joinToString(" "), fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp,
                modifier = Modifier.testTag("transfer-code"))
        }
        Text(stringResource(R.string.transfer_qr), color = Muted)
        val qr = remember(url, state.code) { qrBitmap("$url/#code=${state.code}") }
        Image(qr.asImageBitmap(), contentDescription = null, filterQuality = FilterQuality.None,
            modifier = Modifier.size(200.dp).background(Color.White, RoundedCornerShape(12.dp)).padding(8.dp))
        if (state.received > 0) {
            Text(pluralStringResource(R.plurals.transfer_received, state.received, state.received), style = MaterialTheme.typography.titleMedium)
            state.lastTitle?.let { Text(stringResource(R.string.transfer_last, it), color = Muted) }
        }
        if (state.failed > 0) Text(pluralStringResource(R.plurals.transfer_failed, state.failed, state.failed), color = Muted)
        Text(stringResource(R.string.transfer_remaining, remaining), color = Accent, style = PixelLabel, modifier = Modifier.testTag("transfer-remaining"))
        Text(stringResource(R.string.transfer_hint), color = Muted, style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { RemoteSetup.stop(); onClose() }, modifier = Modifier.fillMaxWidth().testTag("transfer-end")) {
            Text(stringResource(R.string.transfer_end))
        }
    }
}

/** "14:32" until the idle limit ends the session, updated every second while it runs. */
@Composable
fun rememberRemaining(running: Boolean): String {
    var remaining by remember { mutableLongStateOf(RemoteSetup.remainingMs()) }
    LaunchedEffect(running) {
        while (running) { remaining = RemoteSetup.remainingMs(); delay(1_000) }
    }
    val seconds = (remaining + 999) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

private fun qrBitmap(text: String, size: Int = 360): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val pixels = IntArray(size * size) { if (matrix[it % size, it / size]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}
