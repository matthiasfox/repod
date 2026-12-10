package org.repod.app.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.repod.app.R
import org.repod.app.ui.theme.Muted

private sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Current : UpdateState
    data class Available(val tag: String) : UpdateState
    data class Downloading(val progress: Float) : UpdateState
    data object Installing : UpdateState
    data class Failed(val message: Int) : UpdateState
}

@Composable
fun UpdateScreen(onBusyChanged: (Boolean) -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val installed = remember { Updater.installedVersion(context).first }
    var state by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    val busy = state is UpdateState.Checking || state is UpdateState.Downloading || state is UpdateState.Installing

    DisposableEffect(busy) {
        onBusyChanged(busy)
        view.keepScreenOn = busy
        onDispose { view.keepScreenOn = false; if (busy) onBusyChanged(false) }
    }
    // Success ends this process; only failures and refusals arrive here.
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context, intent: Intent) {
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                if (status == PackageInstaller.STATUS_SUCCESS) return
                Updater.clearRequest(context)
                state = UpdateState.Failed(if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) R.string.update_needs_confirmation else R.string.update_install_failed)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(Updater.ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }

    fun failure(error: Throwable) = UpdateState.Failed(when ((error as? Updater.UpdateException)?.reason) {
        Updater.Reason.NOT_NEWER -> R.string.update_current
        Updater.Reason.WRONG_PACKAGE -> R.string.update_wrong_package
        Updater.Reason.INVALID -> R.string.update_invalid
        Updater.Reason.INSTALL -> R.string.update_install_failed
        else -> R.string.update_network_error
    })

    fun check() {
        state = UpdateState.Checking
        scope.launch {
            state = try {
                val tag = withContext(Dispatchers.IO) { Updater.latestTag() }
                if (Updater.isNewer(tag, installed)) UpdateState.Available(tag) else UpdateState.Current
            } catch (error: Exception) { failure(error) }
        }
    }

    fun install(tag: String) {
        state = UpdateState.Downloading(0f)
        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    Updater.download(context, tag) { progress -> scope.launch { if (state is UpdateState.Downloading) state = UpdateState.Downloading(progress) } }
                        .also { Updater.verify(context, it) }
                }
                state = UpdateState.Installing
                withContext(Dispatchers.IO) { Updater.install(context, apk) }
            } catch (error: Exception) { state = failure(error) }
        }
    }

    Text(stringResource(R.string.update_installed, installed), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.update_intro), color = Muted, style = MaterialTheme.typography.bodyLarge)
    when (val current = state) {
        UpdateState.Idle -> Button(onClick = ::check, modifier = Modifier.fillMaxWidth().testTag("update-check")) { Text(stringResource(R.string.update_check)) }
        UpdateState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
        UpdateState.Current -> {
            Text(stringResource(R.string.update_current))
            OutlinedButton(onClick = ::check, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.update_check_again)) }
        }
        is UpdateState.Available -> {
            Text(stringResource(R.string.update_available, current.tag.removePrefix("v")), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.update_install_hint), color = Muted, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { install(current.tag) }, modifier = Modifier.fillMaxWidth().testTag("update-install")) { Text(stringResource(R.string.update_install)) }
        }
        is UpdateState.Downloading -> {
            Text(stringResource(R.string.update_downloading))
            LinearProgressIndicator(progress = { current.progress }, modifier = Modifier.fillMaxWidth())
        }
        UpdateState.Installing -> {
            Text(stringResource(R.string.update_installing))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        is UpdateState.Failed -> {
            Text(stringResource(current.message), color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = ::check, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.update_check_again)) }
        }
    }
}
