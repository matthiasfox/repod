package org.repod.app.devicepolicy

import android.app.Activity
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import org.repod.app.compat.currentBootKey
import org.repod.app.compat.service

/**
 * RePod is kiosk-only: every protected session is real managed Lock Task of a Device Owner.
 * Ownership itself is granted only by Android's provisioning (QR code at first setup) or a
 * documented developer route; this class never provisions, resets or bypasses Android.
 */
class RePodDevicePolicy(private val context: Context) {
    companion object {
        private var exitAuthenticationActive = false
        const val ORGANIZATION = "rePod"
    }
    private val policy: DevicePolicyManager = context.service()
    private val activities: ActivityManager = context.service()
    private val preferences = context.getSharedPreferences("repod_device_session", Context.MODE_PRIVATE)
    private val bootState = context.getSharedPreferences("repod_boot_auth", Context.MODE_PRIVATE)
    private val admin = ComponentName(context, RePodAdminReceiver::class.java)
    val isOwner get() = policy.isDeviceOwnerApp(context.packageName)
    val isExitAuthenticationActive get() = exitAuthenticationActive
    val isLocked get() = activities.lockTaskModeState == ActivityManager.LOCK_TASK_MODE_LOCKED

    /** FDE-era devices can report unlocked user storage while the first boot PIN is still showing. */
    val canResumeAfterBoot: Boolean get() {
        if (!context.service<UserManager>().isUserUnlocked) return false
        val keyguard: KeyguardManager = context.service()
        if (!keyguard.isDeviceSecure) return true
        val boot = context.currentBootKey()
        if (!keyguard.isKeyguardLocked) {
            if (boot != null && bootState.getString("unlockedBootKey", null) != boot) {
                check(bootState.edit().putString("unlockedBootKey", boot).commit())
            }
            return true
        }
        return boot != null && bootState.getString("unlockedBootKey", null) == boot
    }

    /** Only an explicit start (launcher or completed provisioning) re-arms a session after authenticated exit. */
    fun prepareLaunch(intent: Intent) {
        val launcher = intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)
        if (launcher || intent.action == DevicePolicyManager.ACTION_PROVISIONING_SUCCESSFUL) {
            check(preferences.edit().remove("suspended").commit())
        }
    }

    /**
     * Android names the managing "organization" in its own notices (settings, quick settings,
     * lock screen). Naming it rePod avoids the impression of an employer or school.
     */
    fun applyBranding() {
        if (isOwner) runCatching { policy.setOrganizationName(admin, ORGANIZATION) }
    }

    fun resumeSession() { exitAuthenticationActive = false; check(preferences.edit().remove("suspended").commit()) }

    fun enter(activity: Activity, credentialConfigured: Boolean) {
        // Without Device Owner there is no kiosk; without a device credential nobody could administer or leave it.
        if (!isOwner || !credentialConfigured || preferences.getBoolean("suspended", false)) return
        applyBranding() // also brands kiosks provisioned or updated before the organization name existed
        if (exitAuthenticationActive) {
            if (isLocked) setFeatures(keyguard = true)
            return // Another activity instance must not obscure Android's exit credential screen.
        }
        if (isLocked) {
            if (!preferences.contains("screenCapture")) {
                check(preferences.edit().putBoolean("screenCapture", policy.getScreenCaptureDisabled(admin)).commit())
            }
            policy.setScreenCaptureDisabled(admin, true)
            policy.setLockTaskPackages(admin, arrayOf(context.packageName))
            setFeatures(keyguard = false)
            return
        }
        // The Owner may expose only its allowlisted task over a later screen lock.
        // First unlock after boot is different: credential-encrypted user data must stay locked.
        if (!canResumeAfterBoot) return
        if (!preferences.getBoolean("snapshot", false)) {
            check(preferences.edit().putBoolean("snapshot", true)
                .putBoolean("camera", policy.getCameraDisabled(admin))
                .putBoolean("screenCapture", policy.getScreenCaptureDisabled(admin))
                .putBoolean("windows", hasWindowRestriction())
                .commit())
        }
        policy.setLockTaskPackages(admin, arrayOf(context.packageName))
        setFeatures(keyguard = false)
        policy.setCameraDisabled(admin, true)
        policy.setScreenCaptureDisabled(admin, true)
        policy.addUserRestriction(admin, UserManager.DISALLOW_CREATE_WINDOWS)
        activity.startLockTask()
    }

    /** Keep Lock Task engaged while Android checks its own unlock credential for exit. */
    fun requireDeviceUnlockForExit() {
        check(isOwner && isLocked)
        exitAuthenticationActive = true
        setFeatures(keyguard = true)
        policy.lockNow()
    }

    fun allowDocumentPicker(intent: Intent) {
        check(isOwner) { "Import requires the managed kiosk" }
        val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY
        val picker = context.packageManager.resolveActivity(intent, flags)
            ?.activityInfo?.packageName ?: error("System document picker unavailable")
        check(picker != "android") { "Document picker is ambiguous" }
        policy.setLockTaskPackages(admin, arrayOf(context.packageName, picker))
    }

    /**
     * Lets the Spotify app show its one-time authorization screen inside the kiosk. Only from authenticated
     * options; the next resume of rePod ([enter]) restores the allowlist to rePod alone.
     */
    fun allowSpotifyAuthorization() {
        check(isOwner) { "Spotify setup requires the managed kiosk" }
        policy.setLockTaskPackages(admin, arrayOf(context.packageName, org.repod.app.spotify.Spotify.PACKAGE))
    }

    /** Opens Android's own screen-lock setup; only used before a kiosk session can exist. */
    fun credentialSetupIntent() = Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD)

    /** Call only from the successful, in-process device-authentication continuation. */
    fun leave(activity: Activity) {
        exitAuthenticationActive = false
        check(isOwner)
        // Persist before any system transition: a queued launch must not re-enter.
        check(preferences.edit().putBoolean("suspended", true).commit())
        restorePolicies()
        if (isLocked) activity.stopLockTask()
        policy.setLockTaskPackages(admin, emptyArray())
    }

    /**
     * Maintenance route after successful device authentication: restore the captured policies and
     * give up Device Owner, so RePod becomes an ordinary removable app. No data is erased.
     */
    @Suppress("DEPRECATION")
    fun removeOwnership(activity: Activity) {
        leave(activity)
        policy.clearDeviceOwnerApp(context.packageName)
        check(preferences.edit().clear().commit())
    }

    private fun restorePolicies() {
        if (preferences.contains("screenCapture")) policy.setScreenCaptureDisabled(admin, preferences.getBoolean("screenCapture", false))
        if (preferences.getBoolean("snapshot", false)) {
            policy.setCameraDisabled(admin, preferences.getBoolean("camera", false))
            if (!preferences.getBoolean("windows", false)) policy.clearUserRestriction(admin, UserManager.DISALLOW_CREATE_WINDOWS)
        }
        check(preferences.edit().clear().putBoolean("suspended", true).commit())
    }

    /**
     * Android 9+: omitting all features suspends keyguard, Home, Recents and the notification shade;
     * KEYGUARD is added only while Android checks the exit credential.
     * Android 7–8 have no feature control: locked Lock Task itself hides Home/Recents and disables
     * status-bar expansion, and the activity shows over the keyguard on wake.
     */
    private fun setFeatures(keyguard: Boolean) {
        if (Build.VERSION.SDK_INT < 28) return
        policy.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE or
            (if (keyguard) DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD else 0))
    }

    private fun hasWindowRestriction() = policy.getUserRestrictions(admin).getBoolean(UserManager.DISALLOW_CREATE_WINDOWS)

    fun homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
