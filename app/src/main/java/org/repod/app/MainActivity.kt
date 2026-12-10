package org.repod.app

import android.app.KeyguardManager
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import android.view.KeyEvent
import android.view.WindowManager
import org.repod.app.devicepolicy.HardwareKeyPolicy
import org.repod.app.compat.service
import org.repod.app.compat.showWhenLocked
import androidx.annotation.RequiresApi
import org.repod.app.settings.VolumeControl
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.repod.app.admin.DeviceAuthentication
import org.repod.app.devicepolicy.DeviceStatus
import org.repod.app.devicepolicy.RePodDevicePolicy
import org.repod.app.playback.PreviewViewModel
import org.repod.app.ui.RePodApp
import org.repod.app.ui.theme.RePodTheme

class MainActivity : ComponentActivity() {
    private companion object { const val ADMIN_IDLE_MS = 180_000L }
    private val volume by lazy { VolumeControl.get(this) }
    private lateinit var authentication: DeviceAuthentication
    private lateinit var devicePolicy: RePodDevicePolicy
    private var exiting = false
    private var managedSleepReceiver: BroadcastReceiver? = null
    private var managedExitId = 0
    private var authenticating by mutableStateOf(false)
    private var adminAuthorized by mutableStateOf(false)
    private var protection by mutableStateOf(DeviceStatus(false, false))
    private val handler = Handler(Looper.getMainLooper())
    private val expireAdmin = Runnable { adminAuthorized = false }
    /** A running WLAN transfer or update keeps the options open even without touches. */
    private var adminBusy = false
    /** Switching the screen off ends the options: whoever wakes the device next sees the player, not the settings. */
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { if (!adminBusy) endAdministration() }
    }
    private val updateProtection = object : Runnable {
        override fun run() {
            // First unlock can complete after onResume; credential-encrypted data must be available.
            if (devicePolicy.isOwner && !exiting && !authenticating && !devicePolicy.isExitAuthenticationActive && !devicePolicy.isLocked &&
                devicePolicy.canResumeAfterBoot) activateProtection()
            protection = DeviceStatus.read(this@MainActivity)
            if (!exiting && !devicePolicy.isExitAuthenticationActive) updateProtectedWindow()
            handler.postDelayed(this, 1_000)
        }
    }
    private val playback: PreviewViewModel by viewModels()
    private var importAuthorizedAt = 0L
    private var exitTarget: String? = null
    private val spotifyConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val response = com.spotify.sdk.android.auth.AuthorizationClient.getResponse(result.resultCode, result.data)
        val token = response.accessToken?.takeIf { response.type == com.spotify.sdk.android.auth.AuthorizationResponse.Type.TOKEN }
        org.repod.app.spotify.Spotify.consentFinished(this, token, response.expiresIn, response.refreshToken,
            detail = "${response.type} ${response.error.orEmpty()}")
    }
    private val chooseAudio = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val authorizedAt = importAuthorizedAt
        importAuthorizedAt = 0
        if (uris.isNotEmpty() && authorizedAt > 0 && SystemClock.elapsedRealtime() - authorizedAt <= 300_000) playback.importFiles(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        authentication = DeviceAuthentication(this)
        devicePolicy = RePodDevicePolicy(this)
        devicePolicy.prepareLaunch(intent)
        updateProtectedWindow()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(0xFF17130F.toInt()),
        )
        window.decorView.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            // Sticky immersive mode permits full-height exclusion of non-mandatory side gestures.
            // Lock Task, not this exclusion, is what contains Home, Recents and the notification shade.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                view.systemGestureExclusionRects = listOf(android.graphics.Rect(0, 0, view.width, view.height))
            }
        }
        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        setContent {
            RePodTheme {
                RePodApp(protection = protection, adminAuthorized = adminAuthorized, authenticating = authenticating,
                    onAuthenticateAdmin = { authenticate { adminAuthorized = true; adminBusy = false; scheduleAdminExpiry() } },
                    onLeave = ::leaveFromOptions, onAdminDismiss = ::endAdministration,
                    onSpotifyAuthorize = ::authorizeSpotify, onOpenInSpotify = { requestExit(it) },
                    onImportAuthorized = ::importAudio, onMaximumChange = { if (adminAuthorized) volume.setMaximumPercent(it) },
                    onRemoveKiosk = ::removeKiosk, onSetupCredential = ::setupCredential, onTransferActive = ::transferActive, preview = playback)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        devicePolicy.prepareLaunch(intent)
        if (!exiting && !devicePolicy.isExitAuthenticationActive) activateProtection()
    }

    override fun onResume() {
        super.onResume()
        // Android requires the requesting activity to stay visible behind its credential prompt.
        // Other instances stay hidden during managed exit authentication.
        updateProtectedWindow()
        volume.hostVisible(true)
        handler.removeCallbacks(updateProtection)
        handler.post(updateProtection)
        if (!exiting && !devicePolicy.isExitAuthenticationActive) { activateProtection(); hideNavigation() }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !exiting && !devicePolicy.isExitAuthenticationActive) {
            updateProtectedWindow()
            hideNavigation()
            protection = DeviceStatus.read(this)
            handler.postDelayed({ if (!isDestroyed) protection = DeviceStatus.read(this) }, 300)
        }
    }

    override fun onStop() {
        volume.hostVisible(false)
        if (!authentication.isExternalPromptActive) {
            authentication.cancel()
            authenticating = false
        }
        handler.removeCallbacks(updateProtection)
        endAdministration()
        super.onStop()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOff) }
        managedExitId++
        authentication.cancel()
        clearManagedSleepReceiver()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    /** The options close after [ADMIN_IDLE_MS] without a touch, not while someone is still working in them. */
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
        if (adminAuthorized && !adminBusy && event.actionMasked == android.view.MotionEvent.ACTION_DOWN) scheduleAdminExpiry()
        return super.dispatchTouchEvent(event)
    }

    private fun scheduleAdminExpiry() {
        handler.removeCallbacks(expireAdmin)
        handler.postDelayed(expireAdmin, ADMIN_IDLE_MS)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!exiting && !authenticating && HardwareKeyPolicy.handle(event, volume::adjust)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!exiting && !authenticating && HardwareKeyPolicy.handle(event, volume::adjust)) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun hideNavigation() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun updateProtectedWindow() {
        // Only the managed kiosk may cover a later screen lock; never the first unlock after boot.
        showWhenLocked(exiting || (devicePolicy.canResumeAfterBoot && !devicePolicy.isExitAuthenticationActive && devicePolicy.isOwner))
    }

    private fun authenticate(onAccepted: () -> Unit) {
        if (authenticating || exiting || devicePolicy.isExitAuthenticationActive) return
        endAdministration()
        authenticating = true
        authentication.authenticate(onAccepted = onAccepted, onFinished = { error ->
            authenticating = false
            error?.let { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        })
    }

    private fun endAdministration() { adminAuthorized = false; adminBusy = false; handler.removeCallbacks(expireAdmin) }

    /** A running WLAN transfer keeps the authenticated session open; the screen has its own idle limit. */
    private fun transferActive(active: Boolean) {
        adminBusy = active
        handler.removeCallbacks(expireAdmin)
        if (adminAuthorized && !active) scheduleAdminExpiry()
    }

    /**
     * "Leave" inside the options: the device credential was just confirmed to open them, so asking for it a
     * second time adds nothing. Only a live, authenticated options session may do this; the idle limit and
     * screen-off end that session. Leaving from anywhere else still goes through [requestExit].
     */
    private fun leaveFromOptions() {
        if (!adminAuthorized || exiting || authenticating || devicePolicy.isExitAuthenticationActive) return
        endAdministration()
        exitTarget = null
        leaveRePod()
    }

    private fun activateProtection() {
        try {
            devicePolicy.enter(this, authentication.isAvailable)
            updateProtectedWindow()
            protection = DeviceStatus.read(this)
        }
        catch (_: Exception) { Toast.makeText(this, R.string.protection_error, Toast.LENGTH_LONG).show() }
    }

    private fun importAudio() {
        if (!adminAuthorized) return
        endAdministration()
        try {
            devicePolicy.allowDocumentPicker(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("audio/*").addCategory(Intent.CATEGORY_OPENABLE))
            importAuthorizedAt = SystemClock.elapsedRealtime()
            chooseAudio.launch(arrayOf("audio/*", "application/ogg"))
        } catch (_: Exception) {
            importAuthorizedAt = 0
            Toast.makeText(this, R.string.import_error, Toast.LENGTH_LONG).show()
        }
    }

    /** Spotify setup from the authenticated options: the Spotify app may show its authorization screen once. */
    /**
     * Spotify's consent screen must be started by rePod in the foreground: Android 15 blocks the App Remote
     * SDK's own auth view because Spotify would open it from the background. The consent covers playback
     * control and reading the user's own playlists and saved albums (Web API); Spotify's auth library
     * exchanges it via PKCE for tokens, of which only the refresh token is kept.
     */
    private fun authorizeSpotify() {
        if (!adminAuthorized) return
        val clientId = org.repod.app.spotify.SpotifySettings(this).clientId ?: return
        if (!org.repod.app.spotify.Spotify.backend.isInstalled(this)) { org.repod.app.spotify.Spotify.connect(this, authorize = true); return }
        runCatching { devicePolicy.allowSpotifyAuthorization() }
        val request = com.spotify.sdk.android.auth.AuthorizationRequest.Builder(clientId,
            com.spotify.sdk.android.auth.AuthorizationResponse.Type.TOKEN, org.repod.app.spotify.SpotifySettings.REDIRECT_URI)
            .setScopes(arrayOf("app-remote-control", "playlist-read-private", "playlist-read-collaborative", "user-library-read")).build()
        org.repod.app.spotify.Spotify.consentStarted()
        runCatching { spotifyConsent.launch(com.spotify.sdk.android.auth.AuthorizationClient.createLoginActivityIntent(this, request)) }
            .onFailure { org.repod.app.spotify.Spotify.consentFinished(this, null, 0, null, detail = it.javaClass.simpleName) }
    }

    /**
     * Leaving rePod always needs the device credential. With [openUri] (Spotify's required "open in Spotify"
     * link) the Spotify app opens instead of the home screen once the exit has been confirmed.
     */
    private fun requestExit(openUri: String? = null) {
        if (exiting || authenticating || devicePolicy.isExitAuthenticationActive) return
        exitTarget = openUri?.takeIf(org.repod.app.spotify.SpotifySettings::isValidUri)
        endAdministration()
        if (devicePolicy.isOwner && devicePolicy.isLocked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Confirm Android's actual lock screen while containment is still engaged: one PIN, not two.
            exiting = true
            // requestDismissKeyguard requires its caller to remain visible/occluding keyguard.
            showWhenLocked(true)
            try {
                awaitManagedScreenOff(SystemClock.elapsedRealtime() + 8_000, ++managedExitId)
                devicePolicy.requireDeviceUnlockForExit()
            } catch (_: Exception) { resumeRePod(); Toast.makeText(this, R.string.device_auth_error, Toast.LENGTH_LONG).show() }
        } else {
            // Android 9's repeated keyguard-dismissal protocol is unreliable. Its native
            // confirmation activity retains containment; a later OS unlock may still be needed.
            // Keep the existing locked session intact for the entire credential prompt.
            authenticate(::leaveRePod)
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeForExit() {
        // lockNow also sleeps the display. Wake it once for this explicit exit challenge, never during playback.
        service<android.os.PowerManager>()
            .newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "RePod:exit-auth")
            .acquire(1_000)
    }

    private fun clearManagedSleepReceiver() {
        managedSleepReceiver?.let { receiver ->
            managedSleepReceiver = null
            runCatching { unregisterReceiver(receiver) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun awaitManagedScreenOff(deadline: Long, attempt: Int) {
        clearManagedSleepReceiver()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != Intent.ACTION_SCREEN_OFF || managedSleepReceiver !== this) return
                clearManagedSleepReceiver()
                if (exiting && !isDestroyed && attempt == managedExitId) {
                    // The completed screen-off broadcast also works on devices that keep the
                    // occluding activity STARTED during doze instead of calling onStop.
                    wakeForExit()
                    awaitManagedKeyguard(deadline, attempt)
                }
            }
        }
        managedSleepReceiver = receiver
        ContextCompat.registerReceiver(this, receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        handler.postDelayed({
            if (managedSleepReceiver === receiver && exiting && !isDestroyed && attempt == managedExitId) {
                clearManagedSleepReceiver()
                resumeRePod()
                Toast.makeText(this, R.string.device_auth_error, Toast.LENGTH_LONG).show()
            }
        }, (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun awaitManagedKeyguard(deadline: Long, attempt: Int) {
        if (!exiting || isDestroyed || attempt != managedExitId) return
        val keyguard = service<KeyguardManager>()
        // Keyguard and activity visibility follow the completed screen-off/wake transition.
        // Legacy SystemUI can keep focus until dismissal is requested even while the
        // showWhenLocked caller is visible. Newer Android needs its resumed/focused handshake.
        val callerReady = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && hasWindowFocus()
        } else lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        val ready = keyguard.isKeyguardLocked &&
            service<android.os.PowerManager>().isInteractive && callerReady &&
            service<android.hardware.display.DisplayManager>()
                .getDisplay(android.view.Display.DEFAULT_DISPLAY)?.state == android.view.Display.STATE_ON
        if (ready) {
            keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() { if (!isDestroyed && exiting && attempt == managedExitId) leaveRePod() }
                override fun onDismissCancelled() { if (!isDestroyed && exiting && attempt == managedExitId) resumeRePod() }
                override fun onDismissError() { retryManagedKeyguard(deadline, attempt) }
            })
        } else retryManagedKeyguard(deadline, attempt)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun retryManagedKeyguard(deadline: Long, attempt: Int) {
        if (!exiting || isDestroyed || attempt != managedExitId) return
        if (SystemClock.elapsedRealtime() < deadline) handler.postDelayed({ awaitManagedKeyguard(deadline, attempt) }, 50)
        else { resumeRePod(); Toast.makeText(this, R.string.device_auth_error, Toast.LENGTH_LONG).show() }
    }

    /** Release containment only after fresh, successful Android credential authentication. */
    private fun leaveRePod() {
        managedExitId++ // Delayed keyguard callbacks cannot affect a later exit attempt.
        playback.pause()
        exiting = true
        showWhenLocked(true)
        try { devicePolicy.leave(this) }
        catch (_: Exception) { resumeRePod(); Toast.makeText(this, R.string.protection_error, Toast.LENGTH_LONG).show(); return }
        awaitContainmentReleased(SystemClock.elapsedRealtime() + 3_000)
    }

    private fun awaitContainmentReleased(deadline: Long) {
        if (!exiting || isDestroyed) return
        if (!devicePolicy.isLocked) {
            // Authentication has succeeded. Cancelling a later Android phone unlock must never
            // reopen an uncontained RePod task.
            openPhone()
        } else if (SystemClock.elapsedRealtime() < deadline) handler.postDelayed({ awaitContainmentReleased(deadline) }, 50)
        else { resumeRePod(); Toast.makeText(this, R.string.protection_error, Toast.LENGTH_LONG).show() }
    }

    private fun resumeRePod() {
        exitTarget = null
        managedExitId++
        clearManagedSleepReceiver()
        exiting = false
        devicePolicy.resumeSession()
        showWhenLocked(true)
        activateProtection()
    }

    /** Maintenance: within a fresh authenticated administration session, give up Device Owner without erasing data. */
    private fun removeKiosk() {
        if (!adminAuthorized || exiting || !devicePolicy.isOwner) return
        endAdministration()
        playback.pause()
        exiting = true
        showWhenLocked(true)
        try { devicePolicy.removeOwnership(this) }
        catch (_: Exception) { resumeRePod(); Toast.makeText(this, R.string.protection_error, Toast.LENGTH_LONG).show(); return }
        Toast.makeText(this, R.string.kiosk_removed, Toast.LENGTH_LONG).show()
        awaitContainmentReleased(SystemClock.elapsedRealtime() + 3_000)
    }

    /** First setup on a freshly provisioned device: Android's own screen-lock settings, before any kiosk session. */
    private fun setupCredential() {
        if (!devicePolicy.isOwner || authentication.isAvailable || devicePolicy.isLocked) return
        try { startActivity(devicePolicy.credentialSetupIntent()) }
        catch (_: Exception) { Toast.makeText(this, R.string.protection_error, Toast.LENGTH_LONG).show() }
    }

    private fun openPhone() {
        showWhenLocked(false)
        volume.endSession()
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        val target = exitTarget?.let { Intent(Intent.ACTION_VIEW, android.net.Uri.parse(it)).setPackage(org.repod.app.spotify.Spotify.PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        exitTarget = null
        try { startActivity(target ?: devicePolicy.homeIntent()) } catch (_: Exception) { startActivity(devicePolicy.homeIntent()) }
        finishAndRemoveTask()
    }
}
