package org.repod.app.admin

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.Build
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import org.repod.app.R
import org.repod.app.compat.service

/** Android checks its device credential or enrolled biometrics; RePod never receives either secret. */
class DeviceAuthentication(private val activity: ComponentActivity) {
    private class Request(val onAccepted: () -> Unit, val onFinished: (Int?) -> Unit) {
        val expiresAt = SystemClock.elapsedRealtime() + 120_000
    }
    private var request: Request? = null
    private var cancellation: CancellationSignal? = null
    private var legacyInFlight = false
    private val legacyCredential = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        legacyInFlight = false
        val pending = request ?: return@registerForActivityResult
        complete(pending, result.resultCode == Activity.RESULT_OK && isAvailable)
    }
    val isAvailable get() = activity.service<KeyguardManager>().isDeviceSecure
    // Android 9/10's system credential activity stops its caller. This expected transition
    // must not cancel the request; destruction still invalidates every continuation.
    val isExternalPromptActive get() = legacyInFlight && request != null

    fun authenticate(onAccepted: () -> Unit, onFinished: (Int?) -> Unit) {
        if (request != null || legacyInFlight) { onFinished(R.string.device_auth_error); return }
        if (!isAvailable) { onFinished(R.string.device_credential_required); return }
        val pending = Request(onAccepted, onFinished).also { request = it }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) authenticateModern(pending)
            else authenticateLegacy(pending)
        } catch (_: Exception) {
            complete(pending, false, R.string.device_auth_error)
        }
    }

    @Suppress("DEPRECATION")
    private fun authenticateLegacy(pending: Request) {
        val intent = activity.service<KeyguardManager>().createConfirmDeviceCredentialIntent(
            activity.getString(R.string.device_auth_title), activity.getString(R.string.device_auth_body))
        if (intent == null) { complete(pending, false, R.string.device_credential_required); return }
        legacyInFlight = true
        try { legacyCredential.launch(intent) }
        catch (failure: Exception) { legacyInFlight = false; throw failure }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun authenticateModern(pending: Request) {
        val signal = CancellationSignal().also { cancellation = it }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (result.authenticationType in setOf(BiometricPrompt.AUTHENTICATION_RESULT_TYPE_DEVICE_CREDENTIAL,
                        BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC)) {
                    complete(pending, true)
                } else complete(pending, false, R.string.device_auth_error)
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val cancelled = errorCode in setOf(BiometricPrompt.BIOMETRIC_ERROR_CANCELED, BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED)
                complete(pending, false, if (cancelled) null else R.string.device_auth_error)
            }
        }
        BiometricPrompt.Builder(activity)
            .setTitle(activity.getString(R.string.device_auth_title))
            .setDescription(activity.getString(R.string.device_auth_body))
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            .build().authenticate(signal, activity.mainExecutor, callback)
    }

    private fun complete(pending: Request, accepted: Boolean, error: Int? = null) {
        if (request !== pending || activity.isDestroyed || activity.isFinishing) return
        request = null
        val signal = cancellation.also { cancellation = null }
        signal?.cancel()
        val timedOut = SystemClock.elapsedRealtime() > pending.expiresAt
        pending.onFinished(if (timedOut) R.string.device_auth_error else error)
        if (accepted && !timedOut && error == null) pending.onAccepted()
    }

    fun cancel() {
        request = null // Late success from a cancelled/stale prompt cannot grant access.
        val pending = cancellation
        cancellation = null // Late success from a cancelled/stale prompt cannot grant access.
        pending?.cancel()
    }
}
